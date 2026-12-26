"""Trusted lightweight local checks, then conditional Cloud verification."""

import hashlib
import json
import subprocess
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent


def git_id(raw):
    return hashlib.sha1(b'blob %d\0' % len(raw) + raw).hexdigest()


def added_content(f):
    lines = f['patch'].split('\n')
    body = [line[1:] for line in lines if line.startswith('+')]
    if len(body) != f['additions'] or f['deletions']:
        raise ValueError('incomplete addition')
    suffix = '' if lines[-1].startswith('\\ No newline') else '\n'
    return ('\n'.join(body) + suffix).encode()


def local_checks(files):
    # No paths, executable bits, environment variables or commands from the PR.
    chunks = []
    reverse = []
    syntax = {}
    counts = {}
    with tempfile.TemporaryDirectory() as td:

        def run(args, data):
            return subprocess.run(
                ['/bin/bash', '--noprofile', '--norc'] + args,
                input=data,
                capture_output=True,
                timeout=15,
                cwd=td,
                env={'HOME': td, 'PATH': '/usr/bin:/bin', 'GIT_CONFIG_NOSYSTEM': '1'},
            )

        for i, f in enumerate(files):
            if not f['patch']:
                continue
            added = f['status'] == 'added'
            old = '/dev/null' if added else 'a/f%d' % i
            patch = '--- %s\n+++ b/f%d\n%s\n' % (old, i, f['patch'].rstrip('\n'))
            chunks.append(patch)
            if added:
                content = added_content(f)
            elif 'head_source' in f:
                content = f['head_source'].encode()
            else:
                continue
            if git_id(content) != f['sha']:
                raise ValueError('head hash mismatch')
            (Path(td) / ('f%d' % i)).write_bytes(content)
            reverse.append(patch)
            if len(syntax) < 8 and (
                f['filename'].endswith('.bash')
                or (f['filename'].endswith('.sh') and b'bash' in content.partition(b'\n')[0])
            ):
                parsed = run(['-n', '-s'], content)
                syntax[f['filename']] = 'ok' if parsed.returncode == 0 else 'error'
        stat = run([str(ROOT / 'checks.sh'), 'stat'], ''.join(chunks).encode())
        if stat.returncode:
            raise ValueError('git apply --numstat failed')
        if reverse and run([str(ROOT / 'checks.sh'), 'reverse'], ''.join(reverse).encode()).returncode:
            raise ValueError('reverse application failed')
    for line in stat.stdout.decode().splitlines():
        a, d, idx = line.split('\t')
        counts[int(idx[1:])] = (int(a), int(d))
    if counts != {i: (f['additions'], f['deletions']) for i, f in enumerate(files) if f['patch']}:
        raise ValueError('git numstat mismatch')
    return {
        'git apply --numstat': 'ok',
        'changed_files': len(files),
        'verified_head_files': len(reverse),
        'bash_syntax': syntax,
        'added': sum(a for a, _ in counts.values()),
        'removed': sum(d for _, d in counts.values()),
        'tests': [f['filename'] for f in files if 'test' in f['filename'].lower()],
    }


def local_command():
    args = [
        '--ephemeral',
        '--ignore-rules',
        '--no-read-memories',
        '--sandbox',
        'read-only',
        '--web-search',
        'disabled',
        '--no-subagents',
    ]
    for feature in (
        'shell_tool',
        'unified_exec',
        'apps',
        'plugins',
        'multi_agent',
        'multi_agent_v2',
        'goals',
        'default_mode_request_user_input',
        'image_generation',
        'view_image',
    ):
        args += ['--disable', feature]
    return args


def cloud_prompt(pr, proposals):
    return (
        (ROOT / 'cloud.md').read_text()
        + '\n'
        + json.dumps(
            dict(number=pr['number'], head=pr['head']['sha'], base=pr['base']['sha'], hypotheses=proposals),
            ensure_ascii=False,
        )
    )


def checked_results(raw, head, proposals):
    obj = json.loads(raw)
    if type(obj) is not dict or set(obj) != {'head', 'checks'} or obj['head'] != head:
        raise ValueError('unexpected cloud revision')
    checks = obj['checks']
    if type(checks) is not list or len(checks) != len(proposals):
        raise ValueError('missing results')
    for i, rec in enumerate(checks):
        if (
            type(rec) is not dict
            or set(rec) != {'index', 'status', 'command', 'evidence'}
            or type(rec['index']) is not int
            or rec['index'] != i
            or rec['status'] not in ('confirmed', 'refuted', 'unavailable')
        ):
            raise ValueError('invalid result')
        for field in ('command', 'evidence'):
            v = rec[field]
            if type(v) is not str or len(v) > 650 or not all(c.isprintable() for c in v):
                raise ValueError('invalid check text')
        if not rec['evidence'].strip() or (rec['status'] != 'unavailable' and not rec['command'].strip()):
            raise ValueError('missing evidence')
    return checks
