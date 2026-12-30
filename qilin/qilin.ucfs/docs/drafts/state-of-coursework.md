## Code state

```mermaid
flowchart TD
    nonCS("(1) correct non-CS analysis")
    incorrect("(2) incorrect big<br/>CS-analysis")
    duration{">30 minutes => limit depth,<br/>after <30 increase depth"}
    bounded("bounded depth JVM<br/>big CS-analysis")
    limited("(3) OOM/ time limit<br/>big CS-analysis")
    completed("completed big CS-analysis")
    compare{"reconciliation of<br/>answer with s-2c"}
    metrics["Compare with Qilin s-2c<br/>May-fail casts<br/>Average points-to set size<br/>Call graph edges<br/>Polymorphic call sites"]
    higher{"Is any value higher<br/>than in Qilin s-2c?"}
    proof{"Is there a mathematical proof<br/>that every increase follows<br/>from the problem formulation<br/>in the CFL-IDR paper?"}
    accepted("Pass the correctness check<br/>for dev")
    rejected("Do not merge into dev")
    precise("More precise than Qilin<br/>big CS-analysis")

    nonCS -->|"CFL-IDR integration -<br/>analog of UCFS integration"| incorrect
    incorrect -->|bug fixing| duration
    duration -->|more than 30| bounded
    bounded -->|optimizations| duration
    duration -->|full depth| limited
    limited -->|optimizations| limited
    limited -->|optimizations| completed
    completed --> compare
    compare -->|"wrongly lost pairs exists (bug)"| incorrect
    compare -.->|"none wrongly lost pairs"| metrics
    metrics --> higher
    higher -->|No| accepted
    higher -->|Yes| proof
    proof -->|Yes| accepted
    proof -->|No| rejected
    accepted -.->|"more hard analysis than<br/>PAR: PARUnl, COMD"| precise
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
