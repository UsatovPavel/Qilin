import unittest
from unittest.mock import Mock, patch

import ci
import reviewer as r
from test_reviewer import delivered, example


class ActionsTest(unittest.TestCase):
    def setUp(self):
        self.pr = example()
        self.key = r.revision(self.pr)
        self.review = delivered('/pulls/18/reviews', r.review_payload(self.key, []))

    def test_model_reminder(self):
        ci.check_model(ci.dt.date(2027, 2, 8))
        for day in [ci.dt.date(2027, 2, 9), ci.dt.date(2027, 2, 10)]:
            with self.assertRaisesRegex(SystemExit, 'Review the Codex model'):
                ci.check_model(day)

    def test_exact_bot_review(self):
        self.assertEqual(ci.find_review(self.pr, [self.review]), self.review['html_url'])

    def test_reject_other_head_base_author_event_and_cloud(self):
        for other in (
            dict(user=dict(login=r.OWNER)),
            dict(state='PENDING'),
            dict(commit_id='c' * 40),
            dict(body='AI review · 0 issues'),
            dict(body=self.review['body'].replace('a' * 40, 'c' * 40)),
            dict(body=self.review['body'].replace('qilin-review', 'qilin-cloud')),
        ):
            self.assertIsNone(ci.find_review(self.pr, [dict(self.review, **other)]))

    def test_wait_uses_current_revision(self):
        gh = Mock()
        gh.current.return_value = True
        gh.reviews.side_effect = [[], [self.review]]
        with patch.object(ci.time, 'sleep') as sleep, patch('builtins.print'):
            self.assertEqual(ci.wait(gh, self.pr), self.review['html_url'])
            sleep.assert_called_once()
        gh.current.return_value = False
        with self.assertRaises(SystemExit):
            ci.wait(gh, self.pr)
        with self.assertRaises(SystemExit):
            ci.wait(gh, self.pr, 0)

    def test_ci_write_forbidden(self):
        with self.assertRaises(r.Invalid):
            ci.ActionsReader().call('/pulls/18/reviews', dict(event='COMMENT'))
