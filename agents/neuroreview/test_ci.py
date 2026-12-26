import unittest
from unittest.mock import Mock, patch

import ci
import reviewer as r
from test_reviewer import ITEM, delivered, example


class ActionsTest(unittest.TestCase):
    def setUp(self):
        self.gh = Mock()
        self.gh.review_comments.return_value = []
        self.pr = example()
        self.key = r.revision(self.pr)
        self.review = delivered('/pulls/18/reviews', r.review_payload(self.key, []))

    def test_model_reminder(self):
        ci.check_model(ci.dt.date(2027, 2, 8))
        for day in [ci.dt.date(2027, 2, 9), ci.dt.date(2027, 2, 10)]:
            with self.assertRaisesRegex(SystemExit, 'Review the Codex model'):
                ci.check_model(day)

    def test_exact_bot_review(self):
        self.assertEqual(ci.find_review(self.pr, [self.review], self.gh), self.review['html_url'])

    def test_reject_other_head_base_author_event_and_cloud(self):
        for other in (
            dict(user=dict(login=r.OWNER)),
            dict(state='PENDING'),
            dict(commit_id='c' * 40),
            dict(body='AI review · 0 issues'),
            dict(body=self.review['body'].replace('a' * 40, 'c' * 40)),
            dict(body=self.review['body'].replace('qilin-review', 'qilin-cloud')),
        ):
            self.assertIsNone(ci.find_review(self.pr, [dict(self.review, **other)], self.gh))

    def test_wait_uses_current_revision(self):
        gh = Mock()
        gh.review_comments.return_value = []
        gh.call.return_value = self.pr
        gh.current.return_value = True
        gh.reviews.side_effect = [[], [self.review]]
        with patch.object(ci.time, 'sleep') as sleep, patch('builtins.print'):
            self.assertEqual(ci.wait(gh, self.pr), self.review['html_url'])
            sleep.assert_called_once()
        gh.call.return_value = dict(self.pr, head=dict(self.pr['head'], sha='e' * 40))
        with self.assertRaises(SystemExit):
            ci.wait(gh, self.pr)
        with self.assertRaises(SystemExit):
            ci.wait(gh, self.pr, 0)

    def test_ci_write_forbidden(self):
        with self.assertRaises(r.Invalid):
            ci.ActionsReader().call('/pulls/18/reviews', dict(event='COMMENT'))

    def test_summary_cannot_be_edited_while_retaining_marker(self):
        changed = dict(self.review, body=self.review['body'] + 'x')
        self.assertIsNone(ci.find_review(self.pr, [changed], self.gh))

    def test_all_inline_comments_must_match_the_review(self):
        payload = r.review_payload(self.key, [dict(ITEM, side='LEFT')], {'A.kt': 'B.kt'}, phase='first')
        submitted = delivered('/pulls/18/reviews', payload)
        root = dict(
            payload['comments'][0],
            id=99,
            pull_request_review_id=101,
            original_commit_id=self.key[2],
            user=dict(login=r.PUBLISHER),
            html_url='https://github.com/UsatovPavel/Qilin/pull/18#discussion_r99',
        )
        gh = Mock()
        for rows in [
            [],
            [dict(root, body='changed')],
            [dict(root, line=2)],
            [dict(root, path='A.kt')],
            [dict(root, side='RIGHT')],
            [dict(root, user=dict(login=r.OWNER))],
        ]:
            gh.review_comments.return_value = rows
            self.assertIsNone(ci.find_review(self.pr, [submitted], gh))
        gh.review_comments.return_value = [root, dict(root, id=102, in_reply_to_id=99)]
        self.assertEqual(ci.find_review(self.pr, [submitted], gh), submitted['html_url'])

    def test_follow_dev_while_head_stays_fixed(self):
        fresh = dict(self.pr, base=dict(self.pr['base'], sha='d' * 40))
        next_review = delivered('/pulls/18/reviews', r.review_payload(r.revision(fresh), []))
        gh = self.gh
        gh.current.return_value = True
        gh.call.side_effect = [self.pr, fresh, fresh]
        gh.reviews.side_effect = [[], [self.review, next_review]]
        with patch.object(ci.time, 'sleep') as sleep, patch('builtins.print'):
            self.assertEqual(ci.wait(gh, self.pr), next_review['html_url'])
            sleep.assert_called_once()

    def test_stage_one_can_finish_on_a_draft(self):
        draft = dict(self.pr, draft=True)
        self.gh.call.return_value = draft
        self.gh.current.return_value = True
        self.gh.reviews.return_value = [self.review]
        with patch('builtins.print'):
            self.assertEqual(ci.wait(self.gh, draft), self.review['html_url'])
