"""Outages, revision races and billing, including reopen of a real SQLite database."""

import json
import tempfile
import unittest
from pathlib import Path
from unittest.mock import Mock, patch

import reviewer as r
from test_reviewer import ITEM, F, delivered, example


class QueueTest(unittest.TestCase):
    def setUp(self):
        stop = patch.object(r, 'log')
        stop.start()
        self.addCleanup(stop.stop)
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.path = Path(tmp.name) / 'queue.db'
        self.db = r.connect(self.path)
        self.addCleanup(lambda: self.db.close())
        self.pr = example()
        self.key = r.revision(self.pr)
        self.gh = Mock()
        self.gh.files.return_value = [F]
        self.gh.call.side_effect = delivered
        self.gh.current.return_value = True
        self.gh.reviews.return_value = []
        self.local = json.dumps(dict(head=self.key[2], findings=[], checks=[ITEM]))
        self.cloud = self.response('confirmed')
        self.agent = Mock(side_effect=[self.local, self.cloud])

    def response(self, status):
        result = dict(index=0, status=status, command='gradle test', evidence='verified by test')
        return json.dumps(dict(head=self.key[2], checks=[result]))

    def restart(self):
        self.db.close()
        self.db = r.connect(self.path)
        r.recover(self.db)

    def state(self):
        return self.db.execute(
            'SELECT state FROM jobs WHERE pr=? AND base=? AND head=?', self.key
        ).fetchone()[0]

    def poll(self, publish=False, ready=True, limit=8):
        r.process(self.db, self.gh, self.pr, ready=ready, publish=publish, limit=limit, runner=self.agent)

    def test_quota_between_local_and_cloud_keeps_both_parts(self):
        local = dict(head=self.key[2], findings=[dict(ITEM, title='local')], checks=[ITEM])
        self.agent.side_effect = [json.dumps(local), self.cloud]
        self.gh.current.side_effect = [r.RateLimited(1234), True, True]
        with self.assertRaises(r.RateLimited):
            self.poll()
        self.assertEqual(self.state(), 'cloud_pending')
        self.restart()
        self.poll(ready=False)
        self.assertEqual(self.agent.call_count, 1)
        self.poll(limit=1)
        self.assertEqual(self.state(), 'draft')
        self.assertEqual(self.db.execute('select count(*) from charges').fetchone()[0], 1)
        persisted = json.loads(self.db.execute('select answer from jobs').fetchone()[0])
        self.assertEqual(len(persisted), 2)
        self.assertEqual(persisted[0]['title'], 'local')
        self.assertEqual(persisted[1]['proof'], 'verified by test')
        self.gh.files.assert_called_once()
        self.assertEqual([x.kwargs['remote'] for x in self.agent.call_args_list], [False, True])

    def test_quota_after_cloud_then_new_head(self):
        self.gh.current.side_effect = [True, True, r.RateLimited(1234), False]
        with self.assertRaises(r.RateLimited):
            self.poll(publish=True)
        self.assertEqual(self.state(), 'verifying')
        self.restart()
        self.poll(publish=True, ready=False)
        self.assertEqual(self.state(), 'stale')
        self.assertEqual(self.agent.call_count, 2)
        self.gh.call.assert_called_once()
        self.assertEqual(self.gh.call.call_args.args[1]['comments'], [])

    def test_network_failure_before_cloud_is_safe_to_retry(self):
        self.gh.current.side_effect = [TimeoutError(), True, True]
        with self.assertRaises(TimeoutError):
            self.poll()
        self.restart()
        self.poll()
        self.assertEqual(self.state(), 'draft')
        self.assertEqual(self.agent.call_count, 2)

    def test_lost_publish_response_has_single_side_effect(self):
        self.gh.call.side_effect = TimeoutError()
        with self.assertRaises(TimeoutError):
            self.poll(publish=True)
        self.assertEqual(self.state(), 'first_posting')
        body = self.gh.call.call_args.args[1]
        self.gh.reviews.return_value = [delivered('/pulls/18/reviews', body)]
        self.restart()
        self.gh.call.side_effect = delivered
        self.poll(publish=True)
        self.assertEqual(self.state(), 'posted')
        self.assertEqual(self.gh.call.call_count, 2)
        self.assertEqual(self.agent.call_count, 2)
        self.assertIn('qilin-cloud:', self.gh.call.call_args.args[1]['body'])

    def test_ambiguous_post_does_not_repeat_when_comment_is_not_visible(self):
        self.gh.call.side_effect = TimeoutError()
        with self.assertRaises(TimeoutError):
            self.poll(publish=True)
        self.restart()
        self.poll(publish=True)
        self.poll(publish=True)
        self.assertEqual(self.state(), 'first_posting')
        self.gh.call.assert_called_once()
        self.assertEqual(r.retry(self.db, self.key[0]), 1)
        self.gh.call.side_effect = delivered
        self.poll(publish=True)
        self.assertEqual(self.state(), 'posted')
        self.assertEqual(self.agent.call_count, 2)

    def test_known_rate_limit_at_publish_is_safe_to_retry(self):
        self.gh.call.side_effect = r.RateLimited(1234)
        with self.assertRaises(r.RateLimited):
            self.poll(publish=True)
        self.restart()
        self.gh.call.side_effect = delivered
        self.poll(publish=True)
        self.assertEqual(self.state(), 'posted')
        self.assertEqual(self.agent.call_count, 2)

    def test_retry_cloud_only(self):
        self.agent.side_effect = [self.local, self.response('unavailable'), self.cloud]
        self.poll(publish=True)
        self.assertEqual(self.state(), 'incomplete')
        self.restart()
        self.assertEqual(r.retry(self.db, self.key[0]), 1)
        self.poll(publish=True)
        self.assertEqual(self.state(), 'posted')
        self.assertEqual([x.kwargs['remote'] for x in self.agent.call_args_list], [False, True, True])
        self.assertNotIn('    bug\n', self.gh.call.call_args.args[1]['comments'][0]['body'])
        self.assertIn('verified by test', self.gh.call.call_args.args[1]['comments'][0]['body'])

    def test_posted_revision_does_not_create_new_threads(self):
        self.poll(publish=True)
        self.restart()
        self.poll(publish=True)
        self.assertEqual(self.gh.call.call_count, 2)
        self.assertEqual(self.state(), 'posted')
        self.assertEqual([len(x.args[1]['comments']) for x in self.gh.call.call_args_list], [0, 1])

    def test_first_review_precedes_cloud(self):
        events = []

        def post(path, payload):
            events.append('review')
            return delivered(path, payload)

        def run(*args, remote, **kwargs):
            events.append('cloud' if remote else 'local')
            return self.response('unavailable') if remote else self.local

        self.gh.call.side_effect = post
        r.process(self.db, self.gh, self.pr, ready=True, publish=True, runner=run)
        self.assertEqual(events, ['local', 'review', 'cloud'])
        self.assertEqual(self.state(), 'incomplete')

    def test_empty_cloud_does_not_post_second_review(self):
        self.agent.side_effect = [self.local, self.response('refuted')]
        self.poll(publish=True)
        self.assertEqual(self.state(), 'posted')
        self.gh.call.assert_called_once()

    def test_local_and_cloud_findings_are_disjoint(self):
        local = dict(head=self.key[2], findings=[dict(ITEM, title='local')], checks=[ITEM])
        self.agent.side_effect = [json.dumps(local), self.cloud]
        self.poll(publish=True)
        first, last = [x.args[1] for x in self.gh.call.call_args_list]
        self.assertEqual(len(first['comments']), 1)
        self.assertEqual(len(last['comments']), 1)
        self.assertIn('local', first['comments'][0]['body'])
        self.assertIn('verified by test', last['comments'][0]['body'])
        self.assertNotIn('local', last['comments'][0]['body'])

    def test_no_review_when_first_response_invalid(self):
        self.agent.side_effect = ['invalid']
        self.poll(publish=True)
        self.gh.call.assert_not_called()
        self.assertEqual(self.state(), 'failed')

    def test_interrupt_never_rebills_automatically(self):
        for state in ('running', 'cloud_running'):
            r.put(self.db, self.key, state)
            self.restart()
            self.poll(publish=True)
            self.assertEqual(self.state(), 'failed')
            self.agent.assert_not_called()

    def test_bad_anchor_and_unowned_request(self):
        self.pr['user']['login'] = 'other'
        self.poll(publish=True)
        self.agent.assert_not_called()
        self.gh.files.assert_not_called()
        with self.assertRaises(r.Invalid):
            r.validate(
                json.dumps(dict(head=self.key[2], findings=[dict(ITEM, side='CONTEXT', line=6)])),
                self.pr,
                r.locations([F]),
            )

    def test_reject_oversized_comment(self):
        with self.assertRaises(r.Invalid):
            r.review_payload(self.key, [dict(ITEM, impact='а' * 70000)])

    def test_poll_while_busy_only_schedules_new_work(self):
        new = dict(self.pr, number=23)
        self.gh.pulls.return_value = [self.pr, new]
        r.put(self.db, self.key, 'running')
        queue = self.path.parent / 'pending.json'
        with (self.path.parent / 'daemon.lock').open('a') as lock:
            r.fcntl.flock(lock, r.fcntl.LOCK_EX)
            for _ in range(2):
                r.poll(self.db, self.gh, queue, publish=True)
        self.assertEqual(self.state(), 'running')
        self.assertEqual(r.job(self.db, r.revision(new))['state'], 'waiting')
        self.gh.files.assert_not_called()
        self.gh.call.side_effect = None
        self.gh.call.return_value = new
        self.assertEqual(list(r.take_pending(self.gh, queue)), [new])
        self.assertFalse(queue.exists())

    def test_poll_ignores_posted_and_withdrawn_work(self):
        queue = self.path.parent / 'pending.json'
        self.gh.pulls.return_value = [self.pr]
        r.poll(self.db, self.gh, queue, publish=True)
        self.assertTrue(queue.exists())
        self.gh.call.side_effect = None
        self.gh.call.return_value = dict(self.pr, state='closed')
        self.assertEqual(list(r.take_pending(self.gh, queue)), [])
        r.put(self.db, self.key, 'posted')
        r.poll(self.db, self.gh, queue, publish=True)
        self.assertFalse(queue.exists())
        self.gh.files.assert_not_called()

    def test_poll_replaces_obsolete_head_and_recovers_interrupt(self):
        queue = self.path.parent / 'pending.json'
        r.put(self.db, self.key, 'running')
        self.gh.pulls.return_value = [self.pr]
        r.poll(self.db, self.gh, queue, publish=True)
        self.assertFalse(queue.exists())
        self.assertEqual(self.state(), 'failed')
        other = dict(self.pr, head=dict(self.pr['head'], sha='c' * 40))
        self.gh.pulls.return_value = [other]
        r.poll(self.db, self.gh, queue, publish=True)
        self.gh.call.side_effect = None
        self.gh.call.return_value = self.pr
        self.assertEqual(list(r.take_pending(self.gh, queue)), [])

    def test_rate_limit_survives_timer_invocations(self):
        with patch.object(r.time, 'time', return_value=200):
            r.pause(self.db, 400)
            r.pause(self.db, 250)
            self.restart()
            self.assertTrue(r.paused(self.db))
        with patch.object(r.time, 'time', return_value=401):
            self.assertFalse(r.paused(self.db))

    def test_reopening_resumes_saved_result_without_rebilling(self):
        self.agent.side_effect = [json.dumps(dict(head=self.key[2], findings=[]))]
        self.gh.current.side_effect = [False, True, True]
        self.poll(publish=True)
        self.assertEqual(self.state(), 'stale')
        self.gh.pulls.return_value = [self.pr]
        queue = self.path.parent / 'pending.json'
        r.poll(self.db, self.gh, queue, publish=True)
        self.assertTrue(queue.exists())
        self.poll(publish=True)
        self.assertEqual(self.state(), 'posted')
        self.agent.assert_called_once()

    def test_preflight_withdrawal_can_resume(self):
        gh = r.Github()
        gh.call = Mock(side_effect=[[], dict(self.pr, state='closed')])
        r.process(self.db, gh, self.pr, ready=True, publish=True, runner=self.agent)
        self.assertEqual(self.state(), 'waiting')
        self.agent.assert_not_called()
        self.poll(publish=True)
        self.assertEqual(self.state(), 'posted')

    def test_publisher_timeout_before_model_or_during_readback(self):
        gh = r.PublisherClient()
        gh.files = Mock(side_effect=[TimeoutError(), [F]])
        gh.current = Mock(return_value=True)
        gh.reviews = Mock(return_value=[])
        gh.publish = Mock(side_effect=TimeoutError())
        self.gh = gh
        self.agent.side_effect = [json.dumps(dict(head=self.key[2], findings=[ITEM]))]
        with self.assertRaises(TimeoutError):
            self.poll(publish=True)
        self.assertEqual(self.state(), 'waiting')
        self.agent.assert_not_called()
        with self.assertRaises(TimeoutError):
            self.poll(publish=True)
        posted = delivered('/pulls/18/reviews', r.review_payload(self.key, [ITEM]))
        gh.reviews.return_value = [posted]
        gh.verify_review = Mock(side_effect=[TimeoutError(), posted])
        with self.assertRaises(TimeoutError):
            self.poll(publish=True)
        self.assertEqual(self.state(), 'posting')
        self.poll(publish=True)
        self.assertEqual(self.state(), 'posted')
        self.agent.assert_called_once()
        gh.publish.assert_called_once()

    def test_anonymous_poll_budget_does_not_delay_authenticated_polls(self):
        with patch.object(r.time, 'time', return_value=200):
            self.assertTrue(r.poll_due(self.db, authenticated=False))
            self.restart()
        with patch.object(r.time, 'time', return_value=230):
            self.assertFalse(r.poll_due(self.db, authenticated=False))
            self.assertTrue(r.poll_due(self.db, authenticated=True))
        with patch.object(r.time, 'time', return_value=320):
            self.assertTrue(r.poll_due(self.db, authenticated=False))

    def test_definitely_unsent_publication_retries_without_another_model_call(self):
        self.gh.call.side_effect = r.BeforePost()
        with self.assertRaises(r.BeforePost):
            self.poll(publish=True)
        self.assertEqual(self.state(), 'cloud_pending')
        self.gh.call.side_effect = delivered
        self.poll(publish=True)
        self.assertEqual(self.state(), 'posted')
        self.assertEqual(self.agent.call_count, 2)

    def test_partial_cloud_publishes_confirmations_only_once_across_retry(self):
        second = dict(ITEM, title='second bug')
        both = dict(head=self.key[2], findings=[], checks=[ITEM, second])
        mixed = json.loads(self.response('confirmed'))
        mixed['checks'].append(dict(index=1, status='unavailable', command='', evidence='offline'))
        self.agent.side_effect = [json.dumps(both), json.dumps(mixed), self.cloud]
        self.poll(publish=True)
        self.assertEqual(self.state(), 'incomplete')
        self.assertEqual(self.gh.call.call_count, 2)
        first = self.gh.call.call_args.args[1]
        self.assertEqual(len(first['comments']), 1)
        self.assertNotIn('second bug', first['comments'][0]['body'])
        self.gh.reviews.return_value = [delivered('/pulls/18/reviews', first)]
        self.restart()
        self.assertEqual(r.retry(self.db, self.key[0]), 1)
        self.poll(publish=True)
        self.assertEqual(self.state(), 'posted')
        last = self.gh.call.call_args.args[1]
        self.assertEqual(self.gh.call.call_count, 3)
        self.assertEqual(len(last['comments']), 1)
        self.assertIn('second bug', last['comments'][0]['body'])
        self.assertEqual(len(json.loads(r.job(self.db, self.key)['answer'])), 2)

    def test_publish_saved_local_result_after_unavailable_cloud(self):
        self.agent.side_effect = [
            json.dumps(dict(head=self.key[2], findings=[dict(ITEM, title='local')], checks=[ITEM])),
            self.response('unavailable'),
        ]
        self.poll()
        self.gh.pulls.return_value = [self.pr]
        queue = self.path.parent / 'pending.json'
        r.poll(self.db, self.gh, queue, publish=True)
        self.assertTrue(queue.exists())
        self.poll(publish=True)
        self.assertEqual(self.state(), 'incomplete')
        self.gh.call.assert_called_once()
        self.assertIn('local', self.gh.call.call_args.args[1]['comments'][0]['body'])
        self.assertEqual(self.agent.call_count, 2)

    def test_cached_waiters_do_not_get_scheduled_without_login(self):
        self.gh.pulls.return_value = [self.pr, dict(self.pr, number=23)]
        queue = self.path.parent / 'pending.json'
        for pr in self.gh.pulls.return_value:
            r.process(self.db, self.gh, pr, ready=False, publish=False)
        r.poll(self.db, self.gh, queue, publish=False, ready=False)
        self.assertFalse(queue.exists())
        r.poll(self.db, self.gh, queue, publish=False, ready=True)
        self.assertTrue(queue.exists())

    def test_preview_uses_saved_diff_path(self):
        self.gh.files.return_value = [dict(F, filename='B.kt', status='renamed')]
        left = dict(ITEM, side='LEFT', triggerPath='B.kt')
        self.agent.side_effect = [json.dumps(dict(head=self.key[2], findings=[left]))]
        self.poll()
        with patch.object(r, 'STATE', self.path.parent), patch.object(
            r, 'connect', return_value=self.db
        ), patch('sys.argv', ['reviewer.py', '--preview', '18']), patch('builtins.print') as output:
            r.main()
        self.poll(publish=True)
        posted = self.gh.call.call_args.args[1]
        self.assertEqual(posted['comments'][0]['path'], 'B.kt')
        self.assertEqual(output.call_args_list[0].args[0], posted['body'])
        self.assertEqual(output.call_args_list[1].args[0], 'B.kt')

    def test_drain_waits_for_foreground_lock(self):
        token = patch.object(r, 'TOKEN', self.path.parent / 'absent.token')
        token.start()
        self.addCleanup(token.stop)
        with patch.object(r, 'STATE', self.path.parent), patch.object(
            r, 'connect', return_value=self.db
        ), patch('sys.argv', ['reviewer.py', '--drain']), patch.object(r.fcntl, 'flock') as flock:
            r.main()
        self.assertEqual(flock.call_args.args[1], r.fcntl.LOCK_EX)

    def test_draft_review_survives_ready_transition_and_reruns_only_for_new_head(self):
        self.pr['draft'] = True
        self.agent.side_effect = [json.dumps(dict(head=self.key[2], findings=[ITEM]))]
        self.poll(publish=True)
        self.assertEqual(self.state(), 'posted')
        self.pr['draft'] = False
        self.restart()
        self.poll(publish=True)
        self.agent.assert_called_once()
        self.gh.call.assert_called_once()
        self.pr['head']['sha'] = 'c' * 40
        self.agent.side_effect = [json.dumps(dict(head='c' * 40, findings=[]))]
        self.poll(publish=True)
        self.assertEqual(self.agent.call_count, 2)
        self.assertEqual(self.gh.call.call_count, 2)
