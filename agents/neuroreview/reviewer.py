"""One trusted repository, one Cloud task at a time. Python 3.8+, no dependencies."""

import argparse
import base64
import datetime
import fcntl
import hashlib
import html
import http.client
import json
import os
import re
import signal
import socket
import sqlite3
import subprocess
import tempfile
import time
import urllib.error
import urllib.request
from pathlib import Path

import stages

ROOT = Path(__file__).resolve().parent
STATE = Path('/var/lib/qilin-review')
TOKEN = Path('/etc/qilin-review/github.token')
REPO = 'UsatovPavel/Qilin'
OWNER = REPO.split('/')[0]
PUBLISHER = 'UsatovAIbot'
MODEL = 'gpt-6.3-astra'
EFFORT = 'high'
URL = 'https://api.github.com/repos/' + REPO
MAX_INPUT = 190000
MAX_CONTEXT = 60000
MAX_BLOBS = 8
SHA = re.compile('[0-9a-f]{40}')
FIELDS = {'priority', 'path', 'side', 'line', 'title', 'scenario', 'impact', 'triggerPath', 'trigger'}


def log(*args):
    print(datetime.datetime.now(datetime.timezone.utc).isoformat(timespec='seconds'), *args, flush=True)


class Invalid(Exception):
    pass


def check(ok, reason):
    if not ok:
        raise Invalid(reason)


class StaleRevision(Invalid):
    pass


class BeforePost(OSError):
    """The publisher could not prepare the review. No write was attempted."""


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, *args):
        return None


class RateLimited(Exception):
    pass


def backoff(error):
    if error.code not in (403, 429):
        return 0
    headers = error.headers
    now = int(time.time())
    if headers.get('X-RateLimit-Remaining') == '0':
        return max(now + 60, int(headers.get('X-RateLimit-Reset', '0')) + 3)
    if error.code == 429 or headers.get('Retry-After', '').isdigit():
        delay = headers.get('Retry-After', '')
        return now + max(60, int(delay) if delay.isdigit() else 300)
    return 0


class Github:
    def __init__(self):
        self.http = urllib.request.build_opener(NoRedirect)

    def call(self, path, body=None):
        token = TOKEN.read_text().strip() if TOKEN.is_file() and os.access(TOKEN, os.R_OK) else None
        if body is not None:
            check(
                type(body) is dict
                and re.fullmatch(r'/pulls/[1-9][0-9]*/reviews', path)
                and body.get('event') == 'COMMENT',
                'unsupported write',
            )
            try:
                self.check_publisher(token)
            except (OSError, http.client.HTTPException) as exc:
                raise BeforePost() from exc
        return self.request(URL + path, token, body)

    def check_publisher(self, token):
        check(token, 'missing GitHub token')
        user = self.request('https://api.github.com/user', token)
        login = user.get('login', '')
        check(isinstance(login, str) and re.fullmatch('[a-zA-Z0-9-]{1,39}', login), 'invalid account name')
        check(login == PUBLISHER, 'GitHub account %s, expected %s' % (login, PUBLISHER))

    def request(self, url, token, body=None):
        headers = {'User-Agent': 'qilin-review/1.0', 'Accept': 'application/vnd.github+json'}
        if token is not None:
            check(token and token.isascii() and token.isprintable(), 'malformed HTTP credential')
            headers['Authorization'] = 'Bearer ' + token
        data = None
        if body is not None:
            headers['Content-Type'] = 'application/json'
            data = json.dumps(body).encode()
        req = urllib.request.Request(url, data=data, headers=headers)
        try:
            response = self.http.open(req, timeout=25)
        except urllib.error.HTTPError as error:
            reset = backoff(error)
            if reset:
                raise RateLimited(reset) from error
            raise
        with response:
            raw = response.read(4000001)
            check(len(raw) <= 4000000, 'response too large')
            return json.loads(raw)

    def pages(self, path):
        sep = '&' if '?' in path else '?'
        for page in range(1, 31):
            items = self.call(path + sep + 'per_page=100&page=' + str(page))
            check(isinstance(items, list), 'expected list')
            yield from items
            if len(items) < 100:
                return
        raise Invalid('pagination exceeded')

    def pulls(self):
        return [pr for pr in self.pages('/pulls?state=open&base=dev') if eligible(pr)]

    def current(self, pr):
        fresh = self.call('/pulls/%d' % pr['number'])
        return eligible(fresh) and revision(fresh) == revision(pr)

    def files(self, pr):
        patches = []
        size = 0
        for item in self.pages('/pulls/%d/files' % pr['number']):
            change = {k: item[k] for k in ('filename', 'status', 'additions', 'deletions', 'sha')}
            check(SHA.fullmatch(change['sha']), 'invalid file hash')
            change['previous_filename'] = item.get('previous_filename', item['filename'])
            change['patch'] = item.get('patch', '')
            size += len(json.dumps(change, ensure_ascii=False).encode())
            check(size <= MAX_INPUT, 'diff too large')
            patches.append(change)
        remaining = MAX_CONTEXT
        # The file list pins each Git blob. A moving branch name must never
        # silently substitute another revision for the one under review.
        modified = [f for f in patches if f['patch'] and f['status'] in ('modified', 'renamed', 'changed')]
        for item in modified[:MAX_BLOBS]:
            if remaining <= 0:
                break
            blob = self.call('/git/blobs/' + item['sha'])
            check(blob['sha'] == item['sha'] and blob['encoding'] == 'base64', 'wrong blob')
            if blob['size'] > remaining:
                continue
            raw = base64.b64decode(''.join(blob['content'].split()), validate=True)
            check(len(raw) == blob['size'] and stages.git_id(raw) == item['sha'], 'blob content mismatch')
            item['head_source'] = raw.decode('utf-8')
            remaining -= len(raw)
        detail = self.call('/pulls/%d' % pr['number'])
        if not eligible(detail) or revision(detail) != revision(pr):
            raise StaleRevision('stale revision')
        check(len(patches) == detail['changed_files'], 'incomplete file list')
        for metric in ('additions', 'deletions'):
            check(sum(f[metric] for f in patches) == detail[metric], 'partial diff')
        return patches

    def reviews(self, number):
        return self.pages('/pulls/%d/reviews' % number)

    def review_comments(self, number, review_id):
        # The review-specific endpoint omits line, side and original_line.
        return (
            c for c in self.pages('/pulls/%d/comments' % number) if c['pull_request_review_id'] == review_id
        )


class PublisherClient(Github):
    """Use a private Unix socket for authenticated requests. No credential in this UID."""

    def exchange(self, packet):
        with socket.socket(socket.AF_UNIX, socket.SOCK_STREAM) as conn:
            conn.settimeout(240)
            conn.connect('/run/qilin-publisher.sock')
            conn.sendall(json.dumps(packet, ensure_ascii=False).encode() + b'\n')
            with conn.makefile('rb') as stream:
                raw = stream.readline(8000001)
        return self.decode(raw)

    @staticmethod
    def decode(raw):
        if not raw.endswith(b'\n'):
            raise ConnectionError('publisher disconnected')
        check(len(raw) <= 8000000, 'oversized publisher response')
        message = json.loads(raw)
        if message.get('before_post'):
            raise BeforePost('publisher could not prepare the review')
        if message.get('transient'):
            raise OSError('publisher network failure')
        if 'rate_limit' in message:
            raise RateLimited(message['rate_limit'])
        if 'http_status' in message:
            raise urllib.error.HTTPError(
                'github', int(message['http_status']), 'GitHub request failed', {}, None
            )
        check('ok' in message, 'publisher error ' + str(message.get('error', 'unknown')))
        return message['ok']

    def call(self, path, body=None):
        check(body is None, 'use structured publication')
        return self.exchange(dict(op='get', path=path))

    def verify_review(self, key, items, phase='main'):
        return self.exchange(dict(op='verify', key=key, items=items, phase=phase))

    def publish(self, key, items, phase='main'):
        return self.exchange(dict(op='publish', key=key, items=items, phase=phase))


def eligible(pr):
    return (
        pr['state'] == 'open'
        and not pr.get('draft')
        and pr['user']['login'] == OWNER
        and pr['base']['ref'] == 'dev'
        and pr['head']['ref'].startswith('feature/')
        and all(
            (pr[k].get('repo') or {}).get('full_name') == REPO and SHA.fullmatch(pr[k]['sha'])
            for k in ('head', 'base')
        )
    )


def revision(pr):
    return (pr['number'], pr['base']['sha'], pr['head']['sha'])


def locations(files):
    """Build allowed review anchors on both sides. Don't pass missing binary/truncated diffs."""
    anchors = {}
    for f in files:
        for i, line in enumerate(f.get('head_source', '').splitlines(), 1):
            anchors[(f['filename'], i, 'SOURCE')] = line.strip()
        left = right = None
        added = removed = 0
        check(f['patch'] or f['status'] == 'renamed', 'missing text patch')
        for line in f['patch'].split('\n'):
            hunk = re.match(r'^@@ -(\d+)(?:,\d+)? \+(\d+)(?:,\d+)? @@', line)
            if hunk:
                left, right = map(int, hunk.groups())
            elif left is not None:
                if line.startswith('+'):
                    anchors[(f['filename'], right, 'RIGHT')] = line[1:].strip()
                    added += 1
                    right += 1
                elif line.startswith('-'):
                    anchors[(f['previous_filename'], left, 'LEFT')] = line[1:].strip()
                    removed += 1
                    left += 1
                elif line.startswith(' '):
                    anchors[(f['filename'], right, 'CONTEXT')] = line[1:].strip()
                    left += 1
                    right += 1
        check((added, removed) == (f['additions'], f['deletions']), 'truncated text patch')
    check(any(k[2] in ('LEFT', 'RIGHT') for k in anchors), 'no changed lines')
    return anchors


def prompt(pr, files, rules, summary=None):
    number, base, head = revision(pr)
    return (
        rules
        + '\n'
        + json.dumps(
            dict(
                repository=REPO,
                number=number,
                base=base,
                head=head,
                local=summary or stages.local_checks(files),
                files=files,
            ),
            ensure_ascii=False,
        )
    )


def validate(raw, pr, anchors):
    obj = json.loads(raw)
    check(
        isinstance(obj, dict) and set(obj) == {'head', 'findings'} and obj['head'] == revision(pr)[2],
        'wrong revision',
    )
    items = obj['findings']
    check(type(items) is list and len(items) <= 15, 'invalid findings count')
    seen = set()
    triggers = {
        (path, line)
        for (path, _, side), line in anchors.items()
        if side != 'LEFT' and len(line) >= 3 and not line.startswith(('//', '/*', '*', '#'))
    }
    for item in items:
        check(isinstance(item, dict) and set(item) == FIELDS, 'missing or unknown field')
        check(item['priority'] in ('P0', 'P1', 'P2'), 'bad priority')
        for k in FIELDS - {'line'}:
            v = item[k]
            check(
                type(v) is str
                and v.strip()
                and len(v) <= (140 if k == 'title' else 650)
                and all(c.isprintable() for c in v),
                'bad text',
            )
        check(
            item['side'] in ('LEFT', 'RIGHT')
            and type(item['line']) is int
            and (item['path'], item['line'], item['side']) in anchors,
            'outside diff',
        )
        check((item['triggerPath'], item['trigger']) in triggers, 'unverified trigger')
        check(
            not re.search(
                r'(?i)\b(добавьте|добавим|дописать|допишите|вставьте|если добавить|если ввести|если изменить|измените|if you (?:add|insert|modify)|add a (?:new )?(?:call|method|fixture))\b',
                item['scenario'],
            ),
            'synthetic input',
        )
        key = (item['path'], item['line'], item['side'], item['title'])
        check(key not in seen, 'duplicate')
        seen.add(key)
    return items


def invoke(task, env_id, directory, *, remote):
    # No inherited publisher credentials or local project, hooks, user configuration or resume.
    env = {k: os.environ[k] for k in ('HOME', 'CODEX_HOME', 'PATH', 'LANG') if k in os.environ}
    with tempfile.TemporaryDirectory(dir=str(directory)) as tmp:
        result = Path(tmp) / 'answer'
        cmd = [str(ROOT / 'codex'), 'exec', '--ignore-user-config', '--skip-git-repo-check']
        cmd.extend(['--model', MODEL, '--effort', EFFORT])
        cmd.extend(['--cloud'] if remote else stages.local_command())
        log('codex', 'cloud' if remote else 'local', MODEL, EFFORT)
        if remote and env_id:
            cmd.extend(['--env', env_id])
        cmd.extend(['-o', str(result), '-'])
        proc = subprocess.Popen(
            cmd,
            cwd=tmp,
            env=env,
            stdin=subprocess.PIPE,
            stdout=subprocess.DEVNULL,
            stderr=subprocess.DEVNULL,
            start_new_session=True,
        )
        try:
            proc.communicate(task.encode(), timeout=900 if remote else 420)
        except subprocess.TimeoutExpired:
            os.killpg(proc.pid, signal.SIGKILL)
            proc.wait()
            raise Invalid('agent timeout') from None
        check(proc.returncode == 0, 'agent exit %s' % proc.returncode)
        check(result.is_file() and result.stat().st_size <= 100000, 'missing or oversized response')
        return result.read_text()


def quote(text):
    # Escape model text before mixing it with trusted GitHub markup.
    safe = html.escape(text.replace('@', '＠'), quote=False)
    return re.sub(r'([\\`*_{}\[\]<>#!|~])', r'\\\1', safe)


def with_checksum(summary, comments):
    # CI can verify the exact submitted text and anchors without access to the VPS.
    threads = sorted(json.dumps(c, sort_keys=True) for c in comments)
    digest = hashlib.sha256(json.dumps([summary, threads]).encode()).hexdigest()
    return summary.replace('\n</details>', f'\n<!-- delivery:{digest} -->\n\n</details>')


def render(key, rows, phase='main', renames=None):
    marker = '<!-- qilin-review:%d:%s:%s -->' % key
    if phase == 'cloud':
        # A retry may confirm another subset on the same revision.
        batch = hashlib.sha256(json.dumps(rows, sort_keys=True).encode()).hexdigest()
        marker = '<!-- qilin-cloud:%d:%s:%s:%s -->' % (*key, batch)
    count = len(rows)
    title = f'AI review · {count} issue' + ('' if count == 1 else 's')
    body = ['<details>', '<summary>' + title + '</summary>', '', marker, '']
    if phase == 'first':
        body.extend(['Stage 1 complete. Any findings confirmed by Codex Cloud will appear separately.', ''])
    elif phase == 'cloud':
        body.extend(['Confirmed by Codex Cloud.', ''])
    elif not rows:
        body.append('No P0–P2 issues found on the changed lines.')
    for f in rows:
        loc = quote('%s:%s' % (f['path'].rsplit('/', 1)[-1], f['line']))
        body.append('- **%s** · %s' % (f['priority'], loc))
    content = '\n'.join(body + ['', '</details>', ''])
    content = with_checksum(content, inline_comments(rows, renames))
    check(len(content.encode()) <= 65536, 'oversized summary')
    return marker, content


def thread_body(f):
    title = quote(f['title'])
    lines = ['<details>', '<summary>%s · %s</summary>' % (f['priority'], title), '']
    if f.get('proof'):
        lines.append(quote(f['proof']))
    else:
        lines.extend([quote(f['scenario']), '', quote(f['impact'])])
    if f['triggerPath'] != f['path']:
        lines.extend(
            [
                '',
                quote(f['triggerPath']),
                '',
                '<pre><code>' + html.escape(f['trigger'].replace('@', '＠'), quote=False) + '</code></pre>',
            ]
        )
    content = '\n'.join(lines + ['', '</details>', ''])
    check(len(content.encode()) <= 65536, 'oversized thread')
    return content


def inline_comments(rows, renames):
    # A deleted line on a renamed file uses its original line number, but GitHub's diff path.
    renames = renames or {}
    comments = []
    for f in rows:
        path = renames.get(f['path'], f['path']) if f['side'] == 'LEFT' else f['path']
        comments.append(dict(path=path, line=f['line'], side=f['side'], body=thread_body(f)))
    return comments


def review_payload(key, rows, renames=None, phase='main'):
    return dict(
        commit_id=key[2],
        event='COMMENT',
        body=render(key, rows, phase, renames)[1],
        comments=inline_comments(rows, renames),
    )


def receipt(key, body, post):
    check(isinstance(post, dict) and type(post.get('id')) is int and post['id'] > 0, 'no review id')
    url = 'https://github.com/%s/pull/%d#pullrequestreview-%d' % (REPO, key[0], post['id'])
    check(
        post.get('body') == body
        and post.get('html_url') == url
        and post.get('commit_id') == key[2]
        and post.get('state') == 'COMMENTED'
        and (post.get('user') or {}).get('login') == PUBLISHER,
        'unexpected review response',
    )
    return url


def read_threads(gh, key, review_id):
    roots = set()
    for c in gh.review_comments(key[0], review_id):
        if c.get('in_reply_to_id'):
            continue
        cid = c.get('id')
        check(type(cid) is int and cid > 0 and cid not in roots, 'invalid thread id')
        check(
            c.get('pull_request_review_id') == review_id
            and (c.get('user') or {}).get('login') == PUBLISHER
            and (c.get('original_commit_id') or c.get('commit_id')) == key[2]
            and c.get('html_url') == 'https://github.com/%s/pull/%d#discussion_r%d' % (REPO, key[0], cid),
            'unexpected thread response',
        )
        observed = dict(
            path=c.get('path'),
            line=c.get('original_line') or c.get('line'),
            side=c.get('side'),
            body=c.get('body'),
        )
        roots.add(cid)
        yield observed


def verify_threads(gh, key, review_id, expected):
    pending = list(expected)
    for observed in read_threads(gh, key, review_id):
        check(observed in pending, 'thread outside expected diff or altered text')
        pending.remove(observed)
    check(not pending, 'missing inline comments')


def connect(path):
    db = sqlite3.connect(path)
    db.row_factory = sqlite3.Row
    db.executescript("""
    CREATE TABLE IF NOT EXISTS jobs(
      pr INTEGER, base TEXT, head TEXT, state TEXT NOT NULL, updated INTEGER,
      answer TEXT, note TEXT, PRIMARY KEY(pr,base,head));
    CREATE TABLE IF NOT EXISTS checks(
      pr INTEGER, base TEXT, head TEXT, proposals TEXT, results TEXT, PRIMARY KEY(pr,base,head));
    CREATE TABLE IF NOT EXISTS preflight(
      pr INTEGER, base TEXT, head TEXT, summary TEXT, PRIMARY KEY(pr,base,head));
    CREATE TABLE IF NOT EXISTS first_reviews(
      pr INTEGER, base TEXT, head TEXT, url TEXT, PRIMARY KEY(pr,base,head));
    CREATE TABLE IF NOT EXISTS charges(started INTEGER);
    CREATE TABLE IF NOT EXISTS quota(id INTEGER PRIMARY KEY, resume INTEGER);
    INSERT OR IGNORE INTO quota VALUES(1,0),(2,0);
    """)
    return db


def put(db, key, state, answer=None, note=None):
    with db:
        db.execute(
            'INSERT OR REPLACE INTO jobs VALUES(?,?,?,?,?,?,?)', (*key, state, int(time.time()), answer, note)
        )
    log('#%d' % key[0], key[2][:12], state, note or '')


def local_result(raw, pr, anchors):
    obj = json.loads(raw)
    check(type(obj) is dict, 'invalid report')
    proposals = obj.pop('checks', [])
    items = validate(json.dumps(obj), pr, anchors)
    check(type(proposals) is list and len(proposals) <= 3, 'bad hypotheses')
    validate(json.dumps(dict(head=revision(pr)[2], findings=items + proposals)), pr, anchors)
    return items, proposals


def job(db, key):
    return db.execute('SELECT * FROM jobs WHERE pr=? AND base=? AND head=?', key).fetchone()


def cloud_job(db, key):
    return db.execute('SELECT * FROM checks WHERE pr=? AND base=? AND head=?', key).fetchone()


def recover(db):
    # A model may already have consumed credit. Never guess whether it ran.
    with db:
        db.execute("""UPDATE jobs SET state='failed',note='interrupted'
                      WHERE state IN ('running','cloud_running')""")


def retry(db, number):
    # A known response can be rechecked or published without another paid run.
    with db:
        return db.execute(
            """
            UPDATE jobs SET state=CASE
              WHEN state='first_posting' THEN 'cloud_pending'
              WHEN state='posting' THEN 'draft'
              WHEN EXISTS (SELECT 1 FROM checks c WHERE c.pr=jobs.pr
                 AND c.head=jobs.head AND c.base=jobs.base) THEN 'cloud_retry'
              ELSE 'waiting' END, note=NULL
            WHERE pr=? AND state IN ('failed','incomplete','posting','first_posting')
        """,
            (number,),
        ).rowcount


def budget(db, limit):
    now = int(time.time())
    with db:
        db.execute('DELETE FROM charges WHERE started<=?', (now - 86400,))
    return db.execute('SELECT count(*) FROM charges').fetchone()[0] < limit


def model_error(exc):
    return str(exc) if isinstance(exc, Invalid) else type(exc).__name__


def preflight(db, key):
    pf = db.execute('SELECT summary FROM preflight WHERE pr=? AND base=? AND head=?', key).fetchone()
    return json.loads(pf['summary']) if pf else {}


def local_stage(db, gh, pr, ready, limit, runner, env_id, directory):
    key = revision(pr)
    if not ready and 'verified_head_files' in preflight(db, key):
        return
    if not budget(db, limit):
        return
    try:
        files = gh.files(pr)
        anchors = locations(files)
        summary = stages.local_checks(files)
        summary['renames'] = {
            f['previous_filename']: f['filename'] for f in files if f['status'] == 'renamed'
        }
    except StaleRevision:
        # Keep waiting until this exact revision is eligible again.
        return
    except (Invalid, ValueError, subprocess.TimeoutExpired) as exc:
        put(db, key, 'failed', note=model_error(exc))
        return
    with db:
        db.execute(
            'INSERT OR REPLACE INTO preflight VALUES(?,?,?,?)',
            (*key, json.dumps(summary, ensure_ascii=False)),
        )
    log(
        '#%d' % key[0],
        'numstat OK',
        summary['changed_files'],
        'files',
        summary['added'],
        'added',
        summary['removed'],
        'removed',
    )
    if not ready:
        return
    task = prompt(pr, files, (ROOT / 'rules.md').read_text(), summary)
    with db:
        db.execute('DELETE FROM checks WHERE pr=? AND base=? AND head=?', key)
        db.execute('INSERT INTO charges VALUES(?)', (int(time.time()),))
        put(db, key, 'running')
    try:
        items, proposals = local_result(runner(task, env_id, directory, remote=False), pr, anchors)
    except Exception as exc:
        put(db, key, 'failed', note=model_error(exc))
        return
    with db:
        if proposals:
            db.execute(
                'INSERT INTO checks VALUES(?,?,?,?,NULL)', (*key, json.dumps(proposals, ensure_ascii=False))
            )
        put(db, key, 'cloud_pending' if proposals else 'verifying', json.dumps(items, ensure_ascii=False))


def cloud_stage(db, gh, pr, row, limit, runner, env_id, directory):
    key = revision(pr)
    retrying = row['state'] == 'cloud_retry'
    if retrying and not budget(db, limit):
        return
    if not gh.current(pr):
        put(db, key, 'stale', row['answer'], row['state'])
        return
    stored = cloud_job(db, key)
    proposals = json.loads(stored['proposals'])
    previous = json.loads(stored['results']) if stored['results'] else [None] * len(proposals)
    pending = [i for i, rec in enumerate(previous) if not rec or rec['status'] == 'unavailable']
    batch = [proposals[i] for i in pending]
    task = stages.cloud_prompt(pr, batch)
    with db:
        if retrying:
            db.execute('INSERT INTO charges VALUES(?)', (int(time.time()),))
        put(db, key, 'cloud_running', row['answer'])
    log('#%d' % key[0], 'cloud checks', len(batch))
    try:
        raw = runner(task, env_id, directory, remote=True)
        results = stages.checked_results(raw, key[2], batch)
    except Exception as exc:
        put(db, key, 'failed', row['answer'], model_error(exc))
        return
    for i, record in zip(pending, results):
        previous[i] = dict(record, index=i)
    # Earlier confirmed cases survive a retry of the unavailable subset.
    items = [item for item in json.loads(row['answer']) if 'proof' not in item]
    for proposal, record in zip(proposals, previous):
        if record['status'] == 'confirmed':
            items.append(dict(proposal, proof=record['evidence']))
    with db:
        db.execute(
            'UPDATE checks SET results=? WHERE pr=? AND base=? AND head=?',
            (json.dumps(previous, ensure_ascii=False), *key),
        )
        put(db, key, 'verifying', json.dumps(items, ensure_ascii=False))


def publish_review(db, gh, pr, row, phase='main'):
    key = revision(pr)
    answer = row['answer']
    items = json.loads(answer)
    stored = cloud_job(db, key)
    results = json.loads(stored['results']) if stored and stored['results'] else []
    partial = any(rec['status'] == 'unavailable' for rec in results)
    if phase == 'cloud':
        items = [
            dict(proposal, proof=rec['evidence'])
            for proposal, rec in zip(json.loads(stored['proposals']), results)
            if rec['status'] == 'confirmed' and not rec.get('published')
        ]
        if not items:
            first = db.execute(
                'SELECT url FROM first_reviews WHERE pr=? AND base=? AND head=?', key
            ).fetchone()
            put(db, key, 'incomplete' if partial else 'posted', answer, first['url'])
            return
    posting = 'first_posting' if phase == 'first' else 'posting'
    try:
        renames = preflight(db, key).get('renames')
        marker, body = render(key, items, phase, renames)
    except Invalid as exc:
        put(db, key, 'held', answer, str(exc))
        return
    for c in gh.reviews(key[0]):
        if marker in (c.get('body') or '') and (c.get('user') or {}).get('login') == PUBLISHER:
            try:
                url = receipt(key, body, c)
                if isinstance(gh, PublisherClient):
                    copy = gh.verify_review(key, items, phase)
                    check(receipt(key, body, copy) == url, 'different posted review')
            except Invalid:
                put(db, key, 'held', answer, 'existing review differs, check manually')
                return
            break
    else:
        # A timeout can follow a successful POST. Check for the marker before any manual retry.
        if row['state'] == posting:
            return
        if not gh.current(pr):
            put(db, key, 'stale', answer, row['state'])
            return
        put(db, key, posting, answer, 'awaiting GitHub confirmation')
        try:
            if isinstance(gh, PublisherClient):
                result = gh.publish(key, items, phase)
            else:
                result = gh.call('/pulls/%d/reviews' % key[0], review_payload(key, items, renames, phase))
        except (RateLimited, BeforePost):
            put(db, key, row['state'], answer, 'retrying publication')
            raise
        url = receipt(key, body, result)
    if phase == 'first':
        with db:
            db.execute('INSERT OR REPLACE INTO first_reviews VALUES(?,?,?,?)', (*key, url))
            put(db, key, 'cloud_pending', answer, url)
    elif partial:
        # Keep the confirmed threads visible while unavailable checks await manual retry.
        for rec in results:
            if rec['status'] == 'confirmed':
                rec['published'] = True
        with db:
            db.execute('INSERT OR IGNORE INTO first_reviews VALUES(?,?,?,?)', (*key, url))
            db.execute(
                'UPDATE checks SET results=? WHERE pr=? AND base=? AND head=?', (json.dumps(results), *key)
            )
            put(db, key, 'incomplete', answer, url)
    else:
        put(db, key, 'posted', answer, url)


def process(db, gh, pr, *, ready, publish, env_id='', limit=8, runner=invoke, directory=STATE):
    if not eligible(pr):
        return
    key = revision(pr)
    row = job(db, key)
    if not row:
        put(db, key, 'waiting')
        row = job(db, key)
    # A reopened PR can have exactly the same base and head. Keep the paid result.
    if row['state'] == 'stale' and row['note'] in ('cloud_pending', 'cloud_retry', 'verifying', 'draft'):
        put(db, key, row['note'], row['answer'])
        row = job(db, key)
    if row['state'] == 'waiting':
        local_stage(db, gh, pr, ready, limit, runner, env_id, directory)
        row = job(db, key)
    first = db.execute('SELECT url FROM first_reviews WHERE pr=? AND base=? AND head=?', key).fetchone()
    if publish and row['state'] in ('cloud_pending', 'first_posting') and not first:
        publish_review(db, gh, pr, row, 'first')
        row = job(db, key)
        first = db.execute('SELECT url FROM first_reviews WHERE pr=? AND base=? AND head=?', key).fetchone()
    if row['state'] in ('cloud_pending', 'cloud_retry') and ready:
        cloud_stage(db, gh, pr, row, limit, runner, env_id, directory)
        row = job(db, key)
    if row['state'] == 'verifying':
        if not gh.current(pr):
            put(db, key, 'stale', row['answer'], row['state'])
            return
        stored = cloud_job(db, key)
        results = json.loads(stored['results']) if stored else []
        partial = any(rec['status'] == 'unavailable' for rec in results)
        fresh = any(rec['status'] == 'confirmed' and not rec.get('published') for rec in results)
        # A saved local review must still be delivered when switching to publish mode.
        put(db, key, 'incomplete' if first and partial and not fresh else 'draft', row['answer'])
        row = job(db, key)
    if publish and row['state'] in ('draft', 'posting'):
        publish_review(db, gh, pr, row, 'cloud' if first else 'main')


def status(db):
    print('Codex login file:', 'present' if (STATE / '.codex/auth.json').is_file() else 'missing')
    print('GitHub publisher:', PUBLISHER)
    print('Publisher credential:', 'present' if TOKEN.is_file() else 'missing')
    for row in db.execute('SELECT * FROM jobs ORDER BY updated DESC LIMIT 25'):
        print('#%d' % row['pr'], row['base'][:12], row['head'][:12], row['state'], row['note'] or '')
        for pf in db.execute(
            'SELECT summary FROM preflight WHERE pr=? AND base=? AND head=?',
            (row['pr'], row['base'], row['head']),
        ):
            summary = json.loads(pf['summary'])
            print(
                'git numstat OK',
                summary['changed_files'],
                'files',
                summary['added'],
                'added',
                summary['removed'],
                'removed',
            )
            if 'verified_head_files' in summary:
                print(
                    'Git objects checked',
                    summary['verified_head_files'],
                    'Bash syntax',
                    summary['bash_syntax'],
                )
        for result in db.execute(
            'SELECT results FROM checks WHERE pr=? AND base=? AND head=?',
            (row['pr'], row['base'], row['head']),
        ):
            print('Cloud', result['results'] or 'not completed')
        if row['answer']:
            for f in json.loads(row['answer']):
                print(f['priority'], f['path'], f['side'], f['line'])
                print(f.get('proof') or (f['title'] + ' ' + f['scenario']), f['impact'])


def pause(db, until):
    with db:
        db.execute('UPDATE quota SET resume=max(resume,?) WHERE id=1', (until,))
    log('GitHub rate limit until', datetime.datetime.fromtimestamp(until, datetime.timezone.utc).isoformat())


def paused(db):
    return db.execute('SELECT resume FROM quota WHERE id=1').fetchone()[0] > time.time()


def poll_due(db, *, authenticated):
    if paused(db):
        return False
    if authenticated:
        return True
    # Reserve anonymous requests for reading diffs and checking revisions.
    now = int(time.time())
    with db:
        return bool(
            db.execute('UPDATE quota SET resume=? WHERE id=2 AND resume<=?', (now + 120, now)).rowcount
        )


def poll(db, gh, queue, *, publish, ready=True):
    """Timer only. Never fetch diffs, invoke a model or submit reviews here."""
    with (queue.parent / 'daemon.lock').open('a') as lock:
        try:
            fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
        except BlockingIOError:
            pass  # The worker owns its running jobs.
        else:
            recover(db)
    pulls = gh.pulls()
    pending = []
    for pr in pulls:
        key = revision(pr)
        with db:
            added = db.execute(
                "INSERT OR IGNORE INTO jobs(pr,base,head,state,updated) VALUES(?,?,?,'waiting',?)",
                (*key, int(time.time())),
            ).rowcount
        if added:
            log('#%d' % key[0], key[2][:12], 'waiting')
        row = job(db, key)
        state = row['note'] if row['state'] == 'stale' else row['state']
        if state == 'waiting' and not ready and 'verified_head_files' in preflight(db, key):
            continue
        if state in ('waiting', 'cloud_pending', 'cloud_retry', 'verifying') or (
            publish and state in ('first_posting', 'draft', 'posting')
        ):
            pending.append(key)
    log('eligible', len(pulls), 'pending', len(pending))
    if pending:
        # Keep only the most recent snapshot while the previous review is running.
        tmp = queue.with_suffix('.tmp')
        tmp.write_text(json.dumps(pending))
        tmp.replace(queue)
    else:
        queue.unlink(missing_ok=True)


def take_pending(gh, queue):
    # Claim the file atomically. A poll during a review can wake the path unit again.
    claimed = queue.with_suffix('.claimed')
    try:
        queue.replace(claimed)
    except FileNotFoundError:
        return
    keys = json.loads(claimed.read_text())
    claimed.unlink()
    for number, base, head in keys:
        pr = gh.call('/pulls/%d' % number)
        if eligible(pr) and revision(pr) == (number, base, head):
            yield pr


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--status', action='store_true')
    parser.add_argument('--preview', type=int, help='print the latest PR review without posting')
    parser.add_argument(
        '--check-github', action='store_true', help='check owner of token from stdin, no write'
    )
    parser.add_argument(
        '--inspect', action='store_true', help='check matching PR diffs without Codex or write access'
    )
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument('--once', action='store_true', help='run one foreground pass')
    mode.add_argument('--poll', action='store_true', help='discover revisions without invoking a model')
    mode.add_argument('--drain', action='store_true', help='process a pending snapshot')
    parser.add_argument('--retry', type=int, help='return a failed revision to the queue')
    args = parser.parse_args()
    gh = Github()
    if args.check_github:
        import sys

        token = sys.stdin.read().strip()
        try:
            gh.check_publisher(token)
            gh.request(URL + '/pulls?state=open&base=dev&per_page=1', token)
        except Invalid as exc:
            raise SystemExit('GitHub credential check failed: ' + str(exc)) from None
        except urllib.error.HTTPError as exc:
            raise SystemExit('GitHub credential check failed, HTTP %d' % exc.code) from None
        except Exception as exc:
            raise SystemExit('GitHub credential check failed: ' + type(exc).__name__) from None
        print('GitHub login %s verified, Qilin PR read verified' % PUBLISHER)
        return
    if args.inspect:
        for pr in gh.pulls():
            files = gh.files(pr)
            print(
                revision(pr),
                len(files),
                'files',
                sum(k[2] in ('LEFT', 'RIGHT') for k in locations(files)),
                'changed lines',
                len(prompt(pr, files, (ROOT / 'rules.md').read_text()).encode()),
                'bytes',
            )
        return
    if args.retry:
        db = connect(STATE / 'queue.db')
        print('Requeued', retry(db, args.retry))
        return
    if args.preview:
        db = connect(STATE / 'queue.db')
        row = db.execute(
            'SELECT * FROM jobs WHERE pr=? ORDER BY updated DESC, rowid DESC LIMIT 1', (args.preview,)
        ).fetchone()
        if not row or row['state'] not in ('draft', 'posted'):
            raise SystemExit('No publishable draft: ' + (row['state'] if row else 'unknown PR'))
        key = (row['pr'], row['base'], row['head'])
        payload = review_payload(key, json.loads(row['answer']), preflight(db, key).get('renames'))
        print(payload['body'], end='')
        for thread in payload['comments']:
            print(thread['path'], thread['side'], thread['line'])
            print(thread['body'], end='')
        return
    if args.status:
        status(connect(STATE / 'queue.db'))
        return
    if not (args.poll or args.drain or args.once):
        parser.error('choose --poll, --drain or --once')
    db = connect(STATE / 'queue.db')
    queue = STATE / 'pending.json'
    publish = os.getenv('REVIEW_MODE', 'draft') == 'publish' and TOKEN.is_file()
    gh = PublisherClient() if TOKEN.is_file() else Github()
    ready = (STATE / '.codex/auth.json').is_file()
    try:
        if args.poll:
            if poll_due(db, authenticated=isinstance(gh, PublisherClient)):
                poll(db, gh, queue, publish=publish, ready=ready)
            return
        with open(STATE / 'daemon.lock', 'a') as lock:
            # A path-triggered worker must not leave the trigger in place on lock contention.
            fcntl.flock(lock, fcntl.LOCK_EX if args.drain else fcntl.LOCK_EX | fcntl.LOCK_NB)
            recover(db)
            if paused(db):
                if args.drain:
                    queue.unlink(missing_ok=True)
                return
            limit = int(os.getenv('REVIEW_DAILY_LIMIT', '8'))
            env_id = os.getenv('REVIEW_ENV', '')
            for pr in take_pending(gh, queue) if args.drain else gh.pulls():
                try:
                    process(db, gh, pr, ready=ready, publish=publish, env_id=env_id, limit=limit)
                except (OSError, Invalid, ValueError) as err:
                    log('PR', pr['number'], 'failed', type(err).__name__, getattr(err, 'code', ''))
                    if args.once:
                        raise
    except RateLimited as exc:
        pause(db, exc.args[0])
        if args.once:
            raise


if __name__ == '__main__':
    main()
