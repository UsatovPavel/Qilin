"""Checks on the exact Git objects, without checkout or execution of PR code."""

import base64
import hashlib
import tempfile
import unittest
from pathlib import Path
from unittest.mock import Mock

import reviewer as r
from test_reviewer import F, example


def object_id(data):
    return hashlib.sha1(b'blob %d\0' % len(data) + data).hexdigest()


def new_file(text, filename='hello.sh'):
    patch = '@@ -0,0 +1,%d @@\n' % len(text.splitlines())
    patch += '\n'.join('+' + s for s in text.splitlines())
    if not text.endswith('\n'):
        patch += '\n\\ No newline at end of file'
    return dict(
        filename=filename,
        previous_filename=filename,
        status='added',
        patch=patch,
        additions=len(text.splitlines()),
        deletions=0,
        sha=object_id(text.encode()),
    )


class SourceTest(unittest.TestCase):
    def test_hash_and_bash_parse_do_not_execute_added_code(self):
        with tempfile.TemporaryDirectory() as td:
            outside = Path(td) / 'forbidden'
            files = [
                new_file('#!/bin/bash\n: "$(touch %s)"\n' % outside, '$(touch INJECTED).sh'),
                new_file('fun main() {}', 'a.kt'),
            ]
            s = r.stages.local_checks(files)
            self.assertEqual(s['verified_head_files'], 2)
            self.assertEqual(s['bash_syntax'], {'$(touch INJECTED).sh': 'ok'})
            self.assertFalse(outside.exists())

    def test_bad_bash_is_data(self):
        s = r.stages.local_checks([new_file('#!/bin/bash\nif then; fi\n')])
        self.assertEqual(s['bash_syntax'], {'hello.sh': 'error'})

    def test_changed_content_with_same_numstat_fails(self):
        f = new_file('echo hello\n')
        f['patch'] = f['patch'].replace('hello', 'world')
        with self.assertRaises(ValueError):
            r.stages.local_checks([f])

    def test_reverse_patch_must_match_modified_file(self):
        src = '\n'.join(['line ' + str(i) for i in range(5)] + ['before', 'new', 'after', ''])
        obj = dict(F, head_source=src, sha=object_id(src.encode()))
        self.assertEqual(r.stages.local_checks([obj])['verified_head_files'], 1)
        with self.assertRaises(ValueError):
            r.stages.local_checks([dict(obj, patch=F['patch'].replace('new', 'bad'))])

    def test_retrieval_uses_exact_sha_and_verifies_content(self):
        pr = example()
        src = b'public class A {}\n'
        sha = object_id(src)
        gh = r.Github()
        gh.pages = Mock(return_value=[dict(F, sha=sha)])
        detail = dict(pr, changed_files=1, additions=1, deletions=1)

        def fake(path):
            if path == '/git/blobs/' + sha:
                return dict(sha=sha, size=len(src), encoding='base64', content=base64.b64encode(src).decode())
            if path == '/pulls/18':
                return detail
            raise AssertionError(path)

        gh.call = fake
        files = gh.files(pr)
        self.assertEqual(files[0]['head_source'], src.decode())
        src = b'different'
        with self.assertRaises(r.Invalid):
            gh.files(pr)

    def test_context_is_not_a_valid_anchor(self):
        src = 'val cli = true\n'
        obj = dict(F, head_source=src)
        anchors = r.locations([obj])
        self.assertEqual(anchors[('A.kt', 1, 'SOURCE')], src.strip())
        self.assertNotIn(('A.kt', 1, 'RIGHT'), anchors)

    def test_file_name_not_used_as_shell_path(self):
        f = new_file('printf hello\n', '../../outside.sh')
        self.assertEqual(r.stages.local_checks([f])['verified_head_files'], 1)
