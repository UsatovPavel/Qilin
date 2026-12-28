## Code state

```mermaid
flowchart TD
    nonCS("(1) correct non-CS analysis")
    incorrect("(2) incorrect big<br/>CS-analysis")
    limited("(3) OOM/ time limit<br/>big CS-analysis")
    correct("Correct big CS-analysis")
    precise("More precise than Qilin<br/>big CS-analysis")

    nonCS -->|"CFL-IDR integration -<br/>analog of UCFS integration"| incorrect
    incorrect -. optimizations .-> correct
    incorrect -->|bug fixing| limited
    limited -->|optimizations| limited
    limited -. optimizations .-> correct
    correct -.->|"more hard analysis than<br/>PAR: PARUnl, COMD"| precise
```

State (3) better than (2)

## Documentation state

```mermaid
flowchart LR
    reports("Reports human-written")
    split(( ))
    preprint("Science article pre-print.<br/>On russian")
    article("Science article.<br/>On russian")
    conference("Conference pre-print.<br/>On russian")

    reports -->|each week report| reports
    reports --> split
    split --> preprint
    preprint --> article
    split --> conference
```
