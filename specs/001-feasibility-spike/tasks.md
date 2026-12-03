# 001 — Tasks

Each task is one PR. Order matters. For each task the test-writer writes
tests first, then the implementer makes them pass.

- [ ] **T-1 Project skeleton** — Gradle Kotlin DSL project with wrapper, JUnit 5,
      kotlin.test, SLF4J/Logback, JNA dependency, `windows` test tag excluded
      unless `-PincludeWindowsTests`, package layout from CLAUDE.md, one
      placeholder test. CI green. *(ACs: none — enables all)*
- [ ] **T-2 Domain model and results** — `EqInstance`, `WindowInfo`,
      `DeliveryResult`. *(AC-2, AC-6)*
- [ ] **T-3 Key message parameters** — `KeyMessageParams` for down/up `lParam`.
      *(AC-5)*
- [ ] **T-4 Target selection and validation** — `TargetSelection`,
      `TargetValidator`, `WindowSystem` interface. *(AC-3, AC-4)*
- [ ] **T-5 Windows instance discovery** — `JnaEqInstanceProvider`.
      *(AC-1, AC-2, AC-8)*
- [ ] **T-6 PostMessage sender** — `PostMessageKeySender` + static checks for
      forbidden APIs. *(AC-5, AC-7)*
- [ ] **T-7 CLI spike** — `SpikeMain` wiring, logging, run instructions in
      `README.md`. *(AC-1 … AC-8)*

After T-7: the owner runs the manual test and fills in `results.md`.
Phase 1 specs are only written after a positive result.
