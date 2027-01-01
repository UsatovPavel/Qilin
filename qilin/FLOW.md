# Development flow

There is only one development version of the algorithm, `dev`.
Any other versions must be in `feature/` branches.
Use **Squash and merge** for pull requests.

The `main` branch contains changes approved by other people. For each change, specify who directly approved it. Only changes already in the corresponding fork's `main` branch may be submitted to the upstream [QilinPTA/Qilin](https://github.com/QilinPTA/Qilin) or [FormalLanguageConstrainedPathQuerying/UCFS](https://github.com/FormalLanguageConstrainedPathQuerying/UCFS) repository.

Record each major change in this file. Describe what changed and why. Include benchmark results in the last column. Measure peak memory and JVM wall time for each change. Prioritize speed and reject changes that increase execution time.

Bug fix also must be benched and changes of metrics RAM/time written in table. Criteria on -5% not spreads on it.

Apply optimizations 2–5 directly in full GLL for CFL-IDR. Preserve the SPPF and its supporting graph edges. Do not add a backward-compatibility switch or a legacy execution path.

For 2–5, the first link is the UCFS-typed change and the second is the full GLL change for CFL-IDR. The percentages for those rows measure UCFS-typed only.

| Change | What it does | Fitting | Commit hash | Why it was merged — wall time and RAM usage |
| --- | --- | --- | --- | --- |
| 1. Reachability only | Return reachable pairs without building an SPPF. | UCFS-typed | [15c96c4](https://github.com/UsatovPavel/UCFS/commit/15c96c4f3fd5ef0281a56ae4318aa12cdd4aff3c) | Time −88.01%<br>RAM −65.9% |
| 2. Terminal transition index | Look up the first matching grammar transition by state and edge label. | Both | [74e5498](https://github.com/UsatovPavel/UCFS/commit/74e5498235462a96f32ae52919fee8685108fdd7) / [042c17e](https://github.com/UsatovPavel/UCFS/commit/042c17ea307849c141de06aaccbbbd2dba018718) | Time −15.24%<br>RAM +15.1% |
| 3. Dead return pruning | Skip a return when the caller cannot continue from the current vertex. | Both | [176c441](https://github.com/UsatovPavel/UCFS/commit/176c441a174fbd8eeeb14d3539754df7ea5b8f0a) / [a31b547](https://github.com/UsatovPavel/UCFS/commit/a31b54779ad21a6695a30a0b6962a13e92390f78) | Time −20.03%<br>RAM −32.1% |
| 4. Return check cache | Reuse the return check for the same grammar state and vertex within one parse. | Both | [890826f](https://github.com/UsatovPavel/UCFS/commit/890826f331d11b0247adc063bb1c2457bb249bbe) / [5f290e3](https://github.com/UsatovPavel/UCFS/commit/5f290e39bb09ee4d69d8774613df1092ee084f4a) | Time −14.05%<br>RAM −7.1% |
| 5. Final position grouping | Group end vertices by call and final grammar state with no outgoing transitions. Full GLL also retains distinct SPPF prefixes. | Both | [0e669cf](https://github.com/UsatovPavel/UCFS/commit/0e669cf1cc070d229b29cdd6fdce3bb56b43bece) / [962d354](https://github.com/UsatovPavel/UCFS/commit/962d35400478458dcf4523a3f5b6b37ac639948f) | Time −34.35%<br>RAM −4.2% |
| 6. Descriptor deduplication | Skip queued duplicates after processing an equivalent descriptor. Check state and stack node identity with `===` to preserve distinct continuations. | CFL-IDR | [e095b22](https://github.com/UsatovPavel/UCFS/commit/e095b22f4842420cb2d7aa631a1c59d729b36e5d) | Time −24.75%<br>RAM −5.5% |
| 7. Loop bitmasks | Store call-site self-loop labels as bit sets per vertex. | CFL-IDR | [c154456](https://github.com/UsatovPavel/UCFS/commit/c154456a59a10ab2fd35780387262a726fb280c5) | Time −50.50%<br>RAM +47.4% |
| Partially balanced grammar | Replace START and END loops with a partially balanced grammar. | CFL-IDR | [eeb89f6](https://github.com/UsatovPavel/Qilin/commit/eeb89f6) | Time −16.52%<br>RAM −15.0% |
| START and END summaries | Summarize boundary loops and compute accepted ends directly for pair queries. | CFL-IDR graph, pairs only | [330f959](https://github.com/UsatovPavel/UCFS/commit/330f9592b049cb75acf9786c906b7fd09c5253b6) | Farmer 0.95 → 0.62 s<br>RAM −30.3% |
| Regular graph preprocessing | Filter edges with a finite automaton before GLL checks bracket matching. | CFL-IDR graph | [72bc881](https://github.com/UsatovPavel/UCFS/commit/72bc881f46eb3c8244740e40412cec4cd9059930) | Farmer 0.95 → 0.97 s<br>RAM +0.8% |
| `+s+nf` (dropped) | Dropped because CFL-IDR is the primary target. | UCFS-typed | [7f089ba](https://github.com/UsatovPavel/Qilin/commit/7f089bab9d5c3585e7c0ff63913efe7d0f609a15) | `v2` → `v2+s+nf`, JVM wall time and peak RSS (one run each)<br>pmd 68.64 → 63.08 s, 16.43 → 14.84 GiB |

“Both” covers UCFS-typed points-to analysis and context-sensitive CFL-IDR. Changes in JVM wall time and peak RSS compare geometric means across three programs against the previous version for each step. Farmer wall times and peak RSS are medians of five single JVM runs on the exported graph for two independent grammar queries. They exclude the full CFL-IDR refinement loop.

### Neuroreview
draft -> ai-review -> fixes/drop -> ready to review.

<details>
<summary>Details</summary>

CI-action: agent review.
When: feature/name-of-branch PR -> dev
What: agent with clear context writes comment to PR with P1/P0/P2 issues.
Each need to accept and fix or reject. Synthetic cases must be ignored.

Review pipeline:
Stage 1: must VPS agent review with some shell/bash local checks. P0/P1/P2. VPS agent delegating hypotheses to Codex Cloud agents.
Stage 2: Codex Cloud for delegating hardware-requirement hypotheses checks.

</details>

## Metrics dashboard

We usually benchmark each optimization on one program. To see the bigger picture, benchmark five DaCapo programs, Farmer and Agapi every day at 00:00 with a total time budget of two hours.

Run the DaCapo programs at different JRE call depths. For each program and depth, report the four metrics from the paper (Call Edges, Fail Casts, Alias Pairs and Avg PTS), peak RSS and JVM wall time.
