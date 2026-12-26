"""The publisher accepts only the owner's Qilin PRs and never sends its token to Codex."""

import json
import socket
import threading
import unittest
from unittest.mock import Mock

import delivery as d
import reviewer as r
from test_reviewer import ITEM, F, delivered, example


class DeliveryTest(unittest.TestCase):
    def setUp(self):
        self.pr = example()
        self.key = r.revision(self.pr)
        self.items = [ITEM]
        self.req = dict(op='publish', key=list(self.key), items=self.items)
        self.gh = Mock()
        self.gh.current.return_value = True
        self.gh.files.return_value = [F]
        self.gh.reviews.return_value = []
        self.body = r.review_payload(self.key, self.items)
        self.thread = dict(
            self.body['comments'][0],
            id=99,
            pull_request_review_id=101,
            original_commit_id=self.key[2],
            user=dict(login=r.PUBLISHER),
            html_url='https://github.com/UsatovPavel/Qilin/pull/18#discussion_r99',
        )
        self.gh.review_comments.return_value = [self.thread]
        self.comment = delivered('/pulls/18/reviews', self.body)
        self.actions = []

        def api(path, body=None):
            if path == '/pulls/18' and body is None:
                return self.pr
            if path == '/pulls/18/reviews/101' and body is None:
                return self.comment
            self.actions.append((path, body))
            return delivered(path, body)

        self.gh.call.side_effect = api

    def test_owner_once(self):
        self.assertEqual(d.handle(self.gh, self.req, True), self.comment)
        self.gh.reviews.return_value = [self.comment]
        self.assertEqual(d.handle(self.gh, self.req, True), self.comment)
        self.assertEqual(self.actions, [('/pulls/18/reviews', self.body)])

    def test_refuse_arbitrary_output_and_wrong_subject(self):
        for packet in [
            dict(self.req, body='attacker'),
            dict(self.req, key=[18, 'c' * 40, 'b' * 40]),
            dict(op='run', key=list(self.key), argv=['echo', 'x']),
            dict(self.req, items=[dict(ITEM, priority='P3')]),
            dict(self.req, items=[dict(ITEM, proof='a\nb')]),
        ]:
            with self.assertRaises(r.Invalid):
                d.handle(self.gh, packet, True)
        self.assertFalse(self.actions)

    def test_disabled_means_no_write(self):
        with self.assertRaises(r.Invalid):
            d.handle(self.gh, self.req, False)
        self.gh.call.assert_not_called()

    def test_not_eligible_even_when_body_looks_right(self):
        self.pr['head']['ref'] = 'docs/ignored'
        with self.assertRaises(r.Invalid):
            d.handle(self.gh, self.req, True)
        self.assertFalse(self.actions)

    def test_stale_after_blob_read(self):
        self.gh.current.return_value = False
        with self.assertRaises(r.Invalid):
            d.handle(self.gh, self.req, True)
        self.assertFalse(self.actions)

    def test_only_fixed_read_routes(self):
        for path in [
            '/../secret',
            '/pulls/18?query=test',
            '/pulls/18/reviews',
            '/users',
            '/pulls/18/reviews?per_page=100&page=1&extra=1',
            'https://foreign.test/',
        ]:
            with self.assertRaises(r.Invalid):
                d.handle(self.gh, dict(op='get', path=path), True)
        self.gh.call.assert_not_called()
        for path in [
            '/pulls/18',
            '/pulls?state=open&base=dev&per_page=100&page=2',
            '/pulls/16/reviews?per_page=100&page=1',
            '/pulls/18/files?per_page=100&page=1',
            '/git/blobs/' + 'a' * 40,
        ]:
            self.gh.call.side_effect = None
            self.gh.call.return_value = []
            self.assertEqual(d.handle(self.gh, dict(op='get', path=path), True), [])

    def test_readback_required(self):
        self.comment['user']['login'] = 'somebody'
        with self.assertRaises(r.Invalid):
            d.handle(self.gh, self.req, True)
        self.assertEqual(len(self.actions), 1)

    def test_missing_or_moved_thread_rejected(self):
        for rows in [
            [],
            [dict(self.thread, line=8)],
            [dict(self.thread, side='LEFT')],
            [dict(self.thread, body='changed')],
        ]:
            self.gh.review_comments.return_value = rows
            self.gh.reviews.return_value = [self.comment]
            with self.assertRaises(r.Invalid):
                d.handle(self.gh, self.req, True)
        self.assertFalse(self.actions)

    def test_resolved_thread_reply_ignored(self):
        self.gh.review_comments.return_value = [self.thread, dict(self.thread, in_reply_to_id=99, id=100)]
        self.gh.reviews.return_value = [self.comment]
        self.assertEqual(d.handle(self.gh, self.req, True), self.comment)
        self.assertFalse(self.actions)

    def test_stage_pinned_to_pr_without_arbitrary_status(self):
        req = dict(op='stage', key=list(self.key), state='success')
        for change in (dict(state='approved'), dict(context='CI'), dict(key=[18, self.key[1], 'c' * 40])):
            with self.assertRaises(r.Invalid):
                d.handle(self.gh, dict(req, **change), True)
        with self.assertRaises(r.Invalid):
            d.handle(self.gh, req, False)
        self.assertFalse(self.actions)

    def test_verification_never_posts(self):
        with self.assertRaises(r.Invalid):
            d.handle(self.gh, dict(self.req, op='verify'), True)
        self.assertFalse(self.actions)

    def test_socket_and_errors(self):
        for request in [self.req, dict(op='invalid')]:
            client, server = socket.socketpair()
            with client, server:
                worker = threading.Thread(target=d.accept_one, args=(server, self.gh, True))
                worker.start()
                client.sendall(json.dumps(request).encode() + b'\n')
                answer = json.loads(client.makefile('rb').readline())
                worker.join(3)
                self.assertFalse(worker.is_alive())
                if request == self.req:
                    self.assertEqual(answer, {'ok': self.comment})
                else:
                    self.assertEqual(answer, {'error': 'Invalid'})

    def test_publisher_reports_network_errors_as_retryable(self):
        for op in ['get', 'verify', 'publish']:
            with self.subTest(op=op):
                req = dict(op='get', path='/pulls/18') if op == 'get' else dict(self.req, op=op)
                self.gh.call.side_effect = TimeoutError('secret')
                client, server = socket.socketpair()
                with client, server:
                    client.sendall(json.dumps(req).encode() + b'\n')
                    d.accept_one(server, self.gh, True)
                    with client.makefile('rb') as stream:
                        raw = stream.readline()
                    self.assertNotIn(b'secret', raw)
                    with self.assertRaises(OSError):
                        r.PublisherClient.decode(raw)

    def test_owner_draft_is_publishable(self):
        self.pr['draft'] = True
        self.assertEqual(d.handle(self.gh, self.req, True), self.comment)
        self.assertEqual(len(self.actions), 1)
