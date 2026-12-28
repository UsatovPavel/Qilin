# Monorepo

- Each PR changes only one subproject.
- Use `[project] [type]` followed by `: ` and a short description as the PR title. For example, `[Qilin] [fix]: nameOfPR`.
  - Project must be `[Qilin]`, `[UCFS]` or `[cfl-idr]`.
  - Type must be `[docs]`, `[infra]`, `[fix]` or `[optimization]`.
- Keep skills at the root of the monorepo.

## Human specifications

Use the human-specs-as-source rule.

List of human files: [this](AGENTS.md), [FLOW.md](qilin/FLOW.md), [BENCHMARK.md](qilin/qilin.ucfs/docs/BENCHMARK.md), [INTEGRATIONS.md](qilin/qilin.ucfs/docs/INTEGRATIONS.md), [README.md](qilin/qilin.ucfs/README.md), [REPORT_PROGRESS.md](qilin/qilin.ucfs/docs/REPORT_PROGRESS.md), [qilin/AGENTS.md](qilin/AGENTS.md), [UCFS/AGENTS.md](UCFS/AGENTS.md).
