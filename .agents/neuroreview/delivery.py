"""VPS-only GitHub publisher. Only this process can read the publisher's token."""

import http.client
import json
import os
import pwd
import re
import socket
import struct
import urllib.error
from pathlib import Path

import reviewer as r

SOCKET = '/run/qilin-publisher.sock'
PAGES = r'per_page=100&page=(?:[1-9]|[12][0-9]|30)'
READ = re.compile(
    r'(?:/pulls\?state=open&base=dev&'
    + PAGES
    + r'|/pulls/[1-9][0-9]*(?:/files\?'
    + PAGES
    + r')?'
    + r'|/pulls/[1-9][0-9]*/reviews\?'
    + PAGES
    + r'|/git/blobs/[a-f0-9]{40})'
)


def handle(gh, request, enabled):
    try:
        result = prepare(gh, request, enabled)
    except (OSError, http.client.HTTPException) as exc:
        if request.get('op') == 'publish':
            raise r.BeforePost() from exc
        raise
    if not isinstance(result, tuple):
        return result
    key, payload = result
    posted = gh.call('/pulls/%d/reviews' % key[0], payload)
    url = r.receipt(key, payload['body'], posted)
    copy = gh.call('/pulls/%d/reviews/%d' % (key[0], posted['id']))
    r.check(r.receipt(key, payload['body'], copy) == url, 'readback differs')
    r.verify_threads(gh, key, copy['id'], payload['comments'])
    return copy


def prepare(gh, request, enabled):
    r.check(type(request) is dict, 'invalid message')
    if request.get('op') == 'get':
        r.check(set(request) == {'op', 'path'} and READ.fullmatch(request['path']), 'unsupported request')
        return gh.call(request['path'])
    phase = request.get('phase', 'main')
    r.check(
        enabled
        and set(request) in ({'op', 'key', 'items'}, {'op', 'key', 'items', 'phase'})
        and request['op'] in ('publish', 'verify')
        and phase in ('main', 'first', 'cloud'),
        'publish disabled',
    )
    key = tuple(request['key'])
    r.check(
        len(key) == 3
        and type(key[0]) is int
        and key[0] > 0
        and all(type(s) is str and r.SHA.fullmatch(s) for s in key[1:]),
        'invalid revision',
    )
    pr = gh.call('/pulls/%d' % key[0])
    if not r.eligible(pr) or r.revision(pr) != key:
        raise r.StaleRevision('unsupported PR or stale revision')
    items = request['items']
    r.check(type(items) is list and len(items) <= 15, 'bad report')
    clean = []
    for item in items:
        r.check(type(item) is dict, 'bad finding')
        obj = item.copy()
        if 'proof' in obj:
            proof = obj.pop('proof')
            r.check(type(proof) is str and 0 < len(proof) <= 650 and proof.isprintable(), 'bad proof')
        clean.append(obj)
    files = gh.files(pr) if items else []
    if items:
        r.validate(json.dumps(dict(head=key[2], findings=clean)), pr, r.locations(files))
    renames = {f['previous_filename']: f['filename'] for f in files if f['status'] == 'renamed'}
    payload = r.review_payload(key, items, renames, phase)
    marker, body = r.render(key, items, phase, renames)
    for existing in gh.reviews(key[0]):
        if (
            marker in (existing.get('body') or '')
            and (existing.get('user') or {}).get('login') == r.PUBLISHER
        ):
            r.receipt(key, body, existing)
            r.verify_threads(gh, key, existing['id'], payload['comments'])
            return existing
    r.check(request['op'] == 'publish', 'review not found during readback')
    if not gh.current(pr):
        raise r.StaleRevision('stale before writing')
    return key, payload


def accept_one(conn, gh, enabled):
    conn.settimeout(30)
    try:
        with conn.makefile('rb') as stream:
            raw = stream.readline(500001)
        r.check(len(raw) <= 500000 and raw.endswith(b'\n'), 'invalid frame')
        result = {'ok': handle(gh, json.loads(raw), enabled)}
    except r.RateLimited as exc:
        result = {'rate_limit': int(exc.args[0])}
    except (r.BeforePost, r.StaleRevision):
        result = {'before_post': True}
    except urllib.error.HTTPError as exc:
        result = {'http_status': exc.code}
    except (OSError, http.client.HTTPException):
        result = {'transient': True}
    except Exception as exc:
        # Never pass exception text, request headers, or the actor credential to the reviewer.
        result = {'error': type(exc).__name__}
    conn.sendall(json.dumps(result, ensure_ascii=False).encode() + b'\n')


def main():
    r.check(
        os.environ.get('LISTEN_PID') == str(os.getpid()) and os.environ.get('LISTEN_FDS') == '1',
        'systemd socket activation required',
    )
    actor = pwd.getpwnam('qilin-review').pw_uid
    server = socket.socket(fileno=3)
    gh = r.Github()
    while True:
        conn, _ = server.accept()
        with conn:
            peer = conn.getsockopt(socket.SOL_SOCKET, socket.SO_PEERCRED, struct.calcsize('3i'))
            if struct.unpack('3i', peer)[1] != actor:
                continue
            try:
                enabled = 'REVIEW_MODE=publish' in Path('/etc/qilin-review/settings').read_text().splitlines()
                accept_one(conn, gh, enabled)
            except OSError:
                continue


if __name__ == '__main__':
    main()
