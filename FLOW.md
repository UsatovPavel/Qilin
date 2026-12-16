# Development flow

There is only one development version of the algorithm, `dev`.
Any other versions must be in `feature/` branches.

The `main` branch contains changes approved by other people. For each change, specify who directly approved it. Only changes already in the corresponding fork's `main` branch may be submitted to the upstream [QilinPTA/Qilin](https://github.com/QilinPTA/Qilin) or [FormalLanguageConstrainedPathQuerying/UCFS](https://github.com/FormalLanguageConstrainedPathQuerying/UCFS) repository.

Record each major change in this file. Describe what changed and its merge status. Include benchmark results in the last column. Measure peak memory and JVM wall time for each change. Prioritize speed and reject changes that increase execution time.

Apply optimizations 2–5 directly in full GLL for CFL-IDR. Preserve the SPPF and its supporting graph edges. Do not add a backward-compatibility switch or a legacy execution path.

The fitting column identifies the intended clients. The commit links for 2–5 point to the UCFS-typed implementations in `dev-1`. Their timings do not apply to full GLL. The full GLL ports are being benchmarked separately.

| Change | What it does | Fitting | Commit hash | Status and JVM wall time |
| --- | --- | --- | --- | --- |
| 1. Reachability only | Return reachable pairs without building an SPPF. | UCFS-typed | [15c96c4](https://github.com/UsatovPavel/UCFS/commit/15c96c4f3fd5ef0281a56ae4318aa12cdd4aff3c) | `dev-1`, −88.01% |
| 2. Terminal transition index | Look up the first matching grammar transition by state and edge label. | Both | [74e5498](https://github.com/UsatovPavel/UCFS/commit/74e5498235462a96f32ae52919fee8685108fdd7) | `dev-1`, −15.24% |
| 3. Dead return pruning | Skip a return when the caller cannot continue from the current vertex. | Both | [176c441](https://github.com/UsatovPavel/UCFS/commit/176c441a174fbd8eeeb14d3539754df7ea5b8f0a) | `dev-1`, −20.03% |
| 4. Return check cache | Reuse the return check for the same grammar state and vertex within one parse. | Both | [890826f](https://github.com/UsatovPavel/UCFS/commit/890826f331d11b0247adc063bb1c2457bb249bbe) | `dev-1`, −14.05% |
| 5. Final position grouping | Group end vertices by call and final grammar state with no outgoing transitions. Full GLL also retains distinct SPPF prefixes. | Both | [0e669cf](https://github.com/UsatovPavel/UCFS/commit/0e669cf1cc070d229b29cdd6fdce3bb56b43bece) | `dev-1`, −34.35% |
| 6. Descriptor deduplication | Skip queued duplicates after processing an equivalent descriptor. Check state and stack node identity with `===` to preserve distinct continuations. | CFL-IDR | [e095b22](https://github.com/UsatovPavel/UCFS/commit/e095b22f4842420cb2d7aa631a1c59d729b36e5d) | `dev-1`, −24.75% |
| 7. Loop bitmasks | Store call-site self-loop labels as bit sets per vertex. | CFL-IDR | [c154456](https://github.com/UsatovPavel/UCFS/commit/c154456a59a10ab2fd35780387262a726fb280c5) | `dev-1`, −50.50% |
| START and END summaries | Summarize boundary loops and compute accepted ends directly for pair queries. | CFL-IDR graph, pairs only | [330f959](https://github.com/UsatovPavel/UCFS/commit/330f9592b049cb75acf9786c906b7fd09c5253b6) | PR #7, Farmer 0.95 → 0.62 s |
| Regular graph preprocessing | Filter edges with a finite automaton before GLL checks bracket matching. | CFL-IDR graph | [72bc881](https://github.com/UsatovPavel/UCFS/commit/72bc881f46eb3c8244740e40412cec4cd9059930) | PR #8, Farmer 0.95 → 0.97 s |

“Both” covers UCFS-typed points-to analysis and context-sensitive CFL-IDR. Percentages compare geometric means across three programs against the previous version for each step. Farmer times are medians of five single JVM runs on the exported graph for two independent grammar queries. They exclude the full CFL-IDR refinement loop.
