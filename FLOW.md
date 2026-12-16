# Development flow

There is only one development version of the algorithm, `dev`.
Any other versions must be in `feature/` branches.

The `main` branch contains changes approved by other people. For each change, specify who directly approved it. Only changes already in the corresponding fork's `main` branch may be submitted to the upstream [QilinPTA/Qilin](https://github.com/QilinPTA/Qilin) or [FormalLanguageConstrainedPathQuerying/UCFS](https://github.com/FormalLanguageConstrainedPathQuerying/UCFS) repository.

Record each major change in this file. Describe what changed and why it was merged. Include benchmark results in the last column. Measure peak memory and JVM wall time for each change. Prioritize speed and reject changes that increase execution time.

| Change | What is it | Why it was merged |
| --- | --- | --- |
.
