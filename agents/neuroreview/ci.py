"""GitHub Actions waits for the VPS's submitted review of the exact PR revision."""

import datetime as dt
import json
import os
import re
import time
from pathlib import Path

import reviewer as r

MOSCOW = dt.timezone(dt.timedelta(hours=3))
REVIEW_MODEL_ON = dt.date(2027, 2, 9)


def check_model(today):
    if today >= REVIEW_MODEL_ON:
        raise SystemExit(
            f'::error title=Review the Codex model::Check whether {r.MODEL} ({r.EFFORT}) is still appropriate '
            'for both review stages. Verify the model in reviewer.py and set the next review date in ci.py.'
        )


class ActionsReader(r.Github):
    def call(self, path, body=None):
        r.check(body is None, 'CI is read-only')
        return self.request(r.URL + path, os.environ['GH_TOKEN'])


def find_review(pr, reviews, gh):
    key = r.revision(pr)
    marker = r.render(key, [])[0]
    for review in reviews:
        if (
            (review.get('user') or {}).get('login') == r.PUBLISHER
            and review.get('state') == 'COMMENTED'
            and review.get('commit_id') == key[2]
            and marker in (review.get('body') or '')
        ):
            # A matching marker alone does not establish that GitHub has all threads.
            summary = re.sub(r'\n<!-- delivery:[0-9a-f]{64} -->\n', '', review['body'], count=1)
            if summary == review['body']:
                continue
            try:
                threads = r.read_threads(gh, key, review['id'])
                return r.receipt(key, r.with_checksum(summary, threads), review)
            except r.Invalid:
                continue
    return None


def wait(gh, pr, timeout=2700):
    r.check(r.eligible(pr), 'unsupported PR')
    deadline = time.monotonic() + timeout
    start = time.monotonic()
    while time.monotonic() < deadline:
        # A dev push can advance the base without starting a replacement PR workflow.
        current = gh.call('/pulls/%d' % pr['number'])
        if not r.eligible(current) or current['head']['sha'] != pr['head']['sha']:
            raise SystemExit('Revision changed. This run no longer represents the open PR.')
        url = find_review(current, gh.reviews(pr['number']), gh)
        if url and gh.current(current):
            print('Stage 1 confirmed after %.1f s' % (time.monotonic() - start), url)
            return url
        print('Waiting for Stage 1 on', pr['head']['sha'][:12], flush=True)
        time.sleep(15)
    raise SystemExit('No matching Stage 1 review received within the time limit.')


if __name__ == '__main__':
    check_model(dt.datetime.now(MOSCOW).date())
    print('Reviewer model', r.MODEL, 'reasoning effort', r.EFFORT, flush=True)
    data = json.loads(Path(os.environ['GITHUB_EVENT_PATH']).read_text())
    url = wait(ActionsReader(), data['pull_request'])
    with open(os.environ['GITHUB_STEP_SUMMARY'], 'a') as summary:
        print('[Stage 1 review](%s)' % url, file=summary)
