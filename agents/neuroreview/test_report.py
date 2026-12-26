import unittest

import reviewer as r
from test_reviewer import ITEM, example


class ReportTest(unittest.TestCase):
    def setUp(self):
        self.key = r.revision(example())

    def test_summary_counts_issues_without_revision(self):
        for count, label in [(0, '0 issues'), (1, '1 issue'), (2, '2 issues')]:
            marker, body = r.render(self.key, [ITEM] * count)
            self.assertEqual(body.splitlines()[1], f'<summary>AI review · {label}</summary>')
            self.assertIn(self.key[2], marker)
            self.assertIn(marker, body)
            self.assertNotIn('/qreview', body)

    def test_separate_native_threads(self):
        left = dict(ITEM, path='Old.kt', side='LEFT', line=9, proof='verified on deleted line')
        payload = r.review_payload(self.key, [ITEM, left])
        self.assertEqual(payload['event'], 'COMMENT')
        self.assertEqual(payload['commit_id'], self.key[2])
        first, second = payload['comments']
        self.assertEqual((first['path'], first['side'], first['line']), ('A.kt', 'RIGHT', 7))
        self.assertEqual((second['path'], second['side'], second['line']), ('Old.kt', 'LEFT', 9))
        self.assertNotIn('verified on deleted line', first['body'])
        self.assertIn('verified on deleted line', second['body'])
        self.assertNotIn('/qreview', str(payload))
        self.assertNotIn('verified on deleted line', payload['body'])

    def test_empty_review(self):
        self.assertEqual(r.review_payload(self.key, [])['comments'], [])

    def test_report_and_inline_are_single_cuts(self):
        item = dict(ITEM, title='@test </details> [click](http://example.org)', trigger='<img src="url">')
        payload = r.review_payload(self.key, [item])
        for rendered in [payload['body'], payload['comments'][0]['body']]:
            self.assertTrue(rendered.startswith('<details>\n<summary>'))
            self.assertTrue(rendered.endswith('\n\n</details>\n'))
            self.assertEqual(rendered.count('</details>'), 1)
            self.assertNotIn('@test', rendered)
            self.assertNotIn('<img ', rendered)
            self.assertNotIn('[click](', rendered)

    def test_exact_delivery_including_parent(self):
        _, body = r.render(self.key, [ITEM])
        post = dict(
            id=19,
            user=dict(login=r.PUBLISHER),
            body=body,
            commit_id=self.key[2],
            state='COMMENTED',
            html_url='https://github.com/UsatovPavel/Qilin/pull/18#pullrequestreview-19',
        )
        self.assertEqual(r.receipt(self.key, body, post), post['html_url'])
        for bad in [
            dict(post, body=body + 'x'),
            dict(post, user=dict(login='other')),
            dict(post, user=dict(login=r.OWNER)),
            dict(post, id=72),
            dict(post, html_url=post['html_url'].replace('/18#', '/30#')),
            dict(post, commit_id='0' * 40),
            dict(post, state='PENDING'),
        ]:
            with self.assertRaises(r.Invalid):
                r.receipt(self.key, body, bad)

    def test_both_stages_and_summaries_use_english(self):
        for name in ('rules.md', 'cloud.md'):
            self.assertIn('English', (r.ROOT / name).read_text())
        for phase, phrase in [('first', 'Stage 1'), ('main', 'No P0'), ('cloud', 'Confirmed')]:
            self.assertIn(phrase, r.render(self.key, [], phase)[1])
