# Monorepo

- Each PR changes only one subproject.
- Use `[Qilin]`, `[UCFS]` or `[cfl-idr]` followed by `: ` and a short description as the PR title.
- Keep skills at the root of the monorepo.

## Human specifications

Use the human-specs-as-source rule. Follow the relevant human-written specification below. Repository skills in [`.agents/skills/`](.agents/skills/) describe when to use a document and link to its sections. Keep the rules in the documents.

- [Development flow](qilin/FLOW.md)
- [Benchmark protocol and results](qilin/qilin.ucfs/BENCHMARK.md)
- [Integration diagrams and domain language](qilin/qilin.ucfs/INTEGRATIONS.md)
- [UCFS module, analyses and build instructions](qilin/qilin.ucfs/README.md)
- [Progress report](qilin/qilin.ucfs/REPORT_PROGRESS.md)

Before editing a specification, follow the manual review policy in [qilin/AGENTS.md](qilin/AGENTS.md) or [UCFS/AGENTS.md](UCFS/AGENTS.md) for the corresponding subproject.
