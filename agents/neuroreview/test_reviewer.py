import copy
import json
import unittest
from unittest.mock import Mock, patch

import reviewer as r


def example():
    return dict(
        number=18,
        user={'login': r.OWNER},
        draft=False,
        state='open',
        base=dict(ref='dev', sha='a' * 40, repo=dict(full_name=r.REPO)),
        head=dict(ref='feature/test', sha='b' * 40, repo=dict(full_name=r.REPO)),
    )


F = dict(
    filename='A.kt',
    previous_filename='A.kt',
    status='modified',
    additions=1,
    deletions=1,
    patch='@@ -6,3 +6,3 @@\n before\n-old\n+new\n after',
)
ITEM = dict(
    priority='P2',
    path='A.kt',
    line=7,
    side='RIGHT',
    title='bug',
    scenario='real',
    impact='fails',
    triggerPath='A.kt',
    trigger='new',
)


def delivered(path, body):
    assert path == '/pulls/18/reviews'
    return dict(
        id=101,
        user=dict(login=r.PUBLISHER),
        body=body['body'],
        commit_id=body['commit_id'],
        state='COMMENTED',
        html_url='https://github.com/UsatovPavel/Qilin/pull/18#pullrequestreview-101',
    )


class Tests(unittest.TestCase):
    def setUp(self):
        logger = patch.object(r, 'log')
        logger.start()
        self.addCleanup(logger.stop)
        self.pr = example()
        self.db = r.connect(':memory:')
        self.addCleanup(self.db.close)
        self.gh = Mock()
        self.gh.files.return_value = [F]
        self.gh.call.side_effect = delivered
        self.gh.reviews.return_value = []
        self.gh.current.return_value = True
        self.raw = json.dumps(dict(head='b' * 40, findings=[ITEM]))
        self.model = Mock(return_value=self.raw)

    def check(self, ready=True, publish=False, **kw):
        r.process(self.db, self.gh, self.pr, ready=ready, publish=publish, runner=self.model, **kw)
        return self.db.execute('SELECT state FROM jobs WHERE head=?', (self.pr['head']['sha'],)).fetchone()[0]

    def test_owner_only(self):
        self.assertTrue(r.eligible(self.pr))
        for key, value in [('state', 'closed'), ('user', {'login': 'someone'})]:
            self.assertFalse(r.eligible(dict(self.pr, **{key: value})))
        for key, field, value in [
            ('head', 'repo', None),
            ('head', 'repo', {'full_name': 'other/Fork'}),
            ('head', 'ref', 'bugfix/a'),
            ('base', 'ref', 'main'),
        ]:
            pr = copy.deepcopy(self.pr)
            pr[key][field] = value
            self.assertFalse(r.eligible(pr))

    def test_diff(self):
        self.assertEqual(
            {k for k in r.locations([F]) if k[2] != 'CONTEXT'}, {('A.kt', 7, 'LEFT'), ('A.kt', 7, 'RIGHT')}
        )
        self.assertRaises(r.Invalid, r.locations, [dict(F, patch='')])
        self.assertRaises(r.Invalid, r.locations, [dict(F, additions=2)])

    def test_invalid_finding(self):
        for item in [
            dict(ITEM, priority='P3'),
            dict(ITEM, line=8),
            dict(ITEM, side='left'),
            dict(ITEM, path='B.kt'),
            dict(ITEM, title='a\nb'),
            dict(ITEM, scenario=''),
        ]:
            self.assertRaises(
                r.Invalid,
                r.validate,
                json.dumps(dict(head='b' * 40, findings=[item])),
                self.pr,
                r.locations([F]),
            )

    def test_stale(self):
        self.gh.current.return_value = False
        self.assertEqual(self.check(publish=True), 'stale')
        self.gh.call.assert_not_called()

    def test_failed_never_published(self):
        self.model.return_value = 'oops'
        self.assertEqual(self.check(publish=True), 'failed')
        self.check(publish=True)
        self.model.assert_called_once()
        self.gh.call.assert_not_called()

    def test_wait_and_draft(self):
        self.assertEqual(self.check(False), 'waiting')
        self.model.assert_not_called()
        self.assertEqual(self.check(), 'draft')
        self.assertEqual(self.check(), 'draft')
        self.model.assert_called_once()
        self.gh.call.assert_not_called()

    def test_once(self):
        self.check()
        self.assertEqual(self.check(publish=True), 'posted')
        self.check(publish=True)
        self.model.assert_called_once()
        self.gh.call.assert_called_once()

    def test_crash_recovery(self):
        body = r.review_payload(r.revision(self.pr), [ITEM])
        self.gh.reviews.return_value = [delivered('/pulls/18/reviews', body)]
        self.check(publish=True)
        self.gh.call.assert_not_called()

    def test_more_than_eight_revisions_without_rebilling(self):
        for i in range(10):
            head = '%040x' % i
            self.pr['head']['sha'] = head
            self.model.return_value = json.dumps(dict(head=head, findings=[]))
            self.assertEqual(self.check(publish=True), 'posted')
            self.assertEqual(self.check(publish=True), 'posted')
        self.assertEqual(self.model.call_count, 10)
        self.assertEqual(self.gh.call.call_count, 10)

    def test_toss_synthetic_triggers(self):
        for item in [
            dict(ITEM, trigger='old'),
            dict(ITEM, trigger='nonexistent()'),
            dict(ITEM, scenario='Добавьте вызов get()'),
            dict(ITEM, scenario='If you add a call to get()'),
            dict(ITEM, triggerPath='other.kt'),
        ]:
            self.assertRaises(
                r.Invalid,
                r.validate,
                json.dumps(dict(head='b' * 40, findings=[item])),
                self.pr,
                r.locations([F]),
            )

    def test_bad_head(self):
        self.model.return_value = self.raw.replace('b' * 40, 'c' * 40)
        self.assertEqual(self.check(publish=True), 'failed')
        self.gh.call.assert_not_called()

    def delegate(self, status):
        proposal = dict(head=self.pr['head']['sha'], findings=[], checks=[ITEM])
        check = dict(
            index=0,
            status=status,
            command='gradle test' if status != 'unavailable' else '',
            evidence='test result',
        )
        report = dict(head=proposal['head'], checks=[check])
        self.model.side_effect = [json.dumps(proposal), json.dumps(report)]
        return self.check(publish=True)

    def test_confirmed_cloud(self):
        self.assertEqual(self.delegate('confirmed'), 'posted')
        self.assertEqual([x.kwargs['remote'] for x in self.model.call_args_list], [False, True])
        self.assertIn('test result', self.gh.call.call_args.args[1]['comments'][0]['body'])
        self.assertIn('P2', self.gh.call.call_args.args[1]['comments'][0]['body'])

    def test_unavailable_cloud(self):
        self.assertEqual(self.delegate('unavailable'), 'incomplete')
        self.gh.call.assert_called_once()
        self.assertEqual(self.gh.call.call_args.args[1]['comments'], [])

    def test_refuted_cloud(self):
        self.assertEqual(self.delegate('refuted'), 'posted')
        self.assertEqual(self.gh.call.call_args.args[1]['comments'], [])

    def test_stale_before_cloud(self):
        self.gh.current.return_value = False
        self.model.return_value = json.dumps(dict(head=self.pr['head']['sha'], findings=[], checks=[ITEM]))
        self.assertEqual(self.check(publish=True), 'stale')
        self.model.assert_called_once()
        self.gh.call.assert_not_called()

    def test_changed_line_scope(self):
        self.assertEqual(r.stages.local_checks([dict(F, filename='$(false).kt')])['added'], 1)
        with self.assertRaises(ValueError):
            r.stages.local_checks([dict(F, deletions=3)])

    def test_preflight_once_without_credentials(self):
        self.check(ready=False)
        self.check(ready=False)
        self.gh.files.assert_called_once()
        self.assertIn('numstat', self.db.execute('select summary from preflight').fetchone()[0])
        self.model.assert_not_called()

    def test_empty_success_is_different_from_incomplete(self):
        self.model.return_value = json.dumps(dict(head=self.pr['head']['sha'], findings=[], checks=[]))
        self.assertEqual(self.check(), 'draft')
        self.assertEqual(self.model.call_count, 1)
        self.gh.call.assert_not_called()

    def test_api_reset(self):
        with patch.object(r.time, 'time', return_value=100):
            err = Mock(code=403, headers={'X-RateLimit-Remaining': '0', 'X-RateLimit-Reset': '600'})
            self.assertEqual(r.backoff(err), 603)
            self.assertEqual(r.backoff(Mock(code=429, headers={'Retry-After': '70'})), 170)
            self.assertEqual(r.backoff(Mock(code=403, headers={})), 0)
