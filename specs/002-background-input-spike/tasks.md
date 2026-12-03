# 002 — Tasks

Each task is one PR. Test-writer first, then implementer.

- [x] **T-1 Delivery method choice** — `DeliveryMethod` enum and parsing;
      CLI asks for a method per send; `post` keeps the Phase 0 behaviour.
      *(AC-1, AC-8)*
- [ ] **T-2 Message variants** — `PostActivateKeySender`, `DiEmWinKeySender`,
      `PostCharKeySender`, and the safety-test exemption for
      `PostActivateKeySender`. Touches a safety test: label the PR
      `spec-change`; the owner merges it. *(AC-2, AC-3, AC-4, AC-7, AC-8, AC-9)*
- [ ] **T-3 Focus-hop logic** — `ForegroundControl` interface and
      `FocusHopPlan` in `core`, fully unit-tested with fakes. *(AC-5, AC-6)*
- [ ] **T-4 Focus-hop sender and safety test** — `FocusHopKeySender` (JNA)
      and its safety-test exemption. Touches a safety test: label the PR
      `spec-change`; the owner merges it. *(AC-5, AC-7, AC-9)*
- [ ] **T-5 CLI wiring and run instructions** — timing log, README section
      for the manual test, empty `results.md` template. *(AC-1 … AC-9)*

After T-5: the owner runs the manual test (AC-10) and fills in
`results.md`. Phase 1 stays blocked until a method passes.
