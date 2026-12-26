"""Write boundaries. Fixtures never open a network connection."""

import io
import json
import tempfile
import unittest
from pathlib import Path
from unittest.mock import Mock, patch

import reviewer as r


class AuthTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        token = Path(temp.name) / 'test.token'
        stub = patch.object(r, 'TOKEN', token)
        stub.start()
        self.addCleanup(stub.stop)
        self.api = r.Github()
        self.api.http = Mock()

    @staticmethod
    def identity(login, scopes='public_repo'):
        response = io.BytesIO(json.dumps(dict(login=login)).encode())
        response.headers = {'X-OAuth-Scopes': scopes}
        return response

    def test_denies_non_comment_writes(self):
        r.TOKEN.write_text('ghp_fixture')
        with self.assertRaises(r.Invalid):
            self.api.call('/pulls/2', 'change PR')
        with self.assertRaises(r.Invalid):
            self.api.call('/issues/1/comments?any', 'bad URL')
        for action in ('APPROVE', 'REQUEST_CHANGES'):
            with self.assertRaises(r.Invalid):
                self.api.call('/pulls/18/reviews', dict(body='test', event=action))
        self.api.http.open.assert_not_called()

    def test_anonymous_cannot_publish(self):
        with self.assertRaises(r.Invalid):
            self.api.call('/pulls/14/reviews', dict(body='test', event='COMMENT'))
        self.api.http.open.assert_not_called()

    def test_requires_matching_publisher(self):
        r.TOKEN.write_text('ghp_fixture')
        self.api.http.open.return_value = self.identity('UsatovPavel')
        with self.assertRaisesRegex(r.Invalid, 'UsatovPavel.*UsatovAIbot'):
            self.api.call('/pulls/18/reviews', dict(body='text', event='COMMENT'))
        self.assertEqual(self.api.http.open.call_count, 1)
        self.assertEqual(self.api.http.open.call_args.args[0].get_method(), 'GET')

    def test_single_bot_write_and_only_to_repo(self):
        r.TOKEN.write_text('ghp_fixture')
        self.api.http.open.side_effect = [
            self.identity('UsatovAIbot'),
            io.BytesIO(b'{}'),
        ]
        self.api.call('/pulls/18/reviews', dict(body='review', event='COMMENT'))
        reqs = [x.args[0] for x in self.api.http.open.call_args_list]
        self.assertEqual([x.get_method() for x in reqs], ['GET', 'POST'])
        self.assertEqual(
            [x.full_url for x in reqs], ['https://api.github.com/user', r.URL + '/pulls/18/reviews']
        )
        self.assertEqual(json.loads(reqs[1].data), dict(body='review', event='COMMENT'))

    def test_allow_github_to_determine_write_permissions(self):
        for token, scopes in [
            ('github_pat_fixture', ''),
            ('ghp_fixture', 'repo'),
            ('gho_fixture', 'public_repo, workflow'),
        ]:
            r.TOKEN.write_text(token)
            self.api.http.open.reset_mock()
            self.api.http.open.side_effect = [self.identity('UsatovAIbot', scopes), io.BytesIO(b'{}')]
            self.api.call('/pulls/18/reviews', dict(body='text', event='COMMENT'))
            self.assertEqual(self.api.http.open.call_count, 2)

    def test_distinct_actors(self):
        self.assertEqual(r.OWNER, 'UsatovPavel')
        self.assertEqual(r.PUBLISHER, 'UsatovAIbot')

    def test_rejects_invalid_http_headers_before_request(self):
        for token in ['', 'ghp_abc\nheader: injected']:
            r.TOKEN.write_text(token)
            with self.assertRaises(r.Invalid):
                self.api.call('/pulls/18/reviews', dict(body='text', event='COMMENT'))
        self.api.http.open.assert_not_called()

    def test_identity_read_timeout_is_before_post(self):
        r.TOKEN.write_text('fixture')
        self.api.http.open.side_effect = TimeoutError()
        with self.assertRaises(r.BeforePost):
            self.api.call('/pulls/14/reviews', dict(event='COMMENT'))
        self.assertEqual(self.api.http.open.call_count, 1)
        self.assertEqual(self.api.http.open.call_args.args[0].get_method(), 'GET')
