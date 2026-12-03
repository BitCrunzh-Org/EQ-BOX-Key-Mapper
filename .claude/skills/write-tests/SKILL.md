---
name: write-tests
description: Test-writer procedure. Write failing tests for one task in specs/NNN-*/tasks.md, derived from its acceptance criteria, before implementation. Used by the test-writer agent.
---

# Write tests from acceptance criteria

1. Read `CLAUDE.md`, then the task in `tasks.md`, the ACs it lists in
   `spec.md`, and the types in `plan.md`. Do not read `src/main/` for
   behaviour; you may look at it only for existing type names and signatures.
2. For each AC, list the observable behaviours, including edge and failure
   cases (invalid input, stale target, missing target, repeats, shutdown).
3. Write tests under `src/test/kotlin/` mirroring the production package.
   - JUnit 5 + kotlin.test. One behaviour per test.
   - Name tests after the AC: `` `AC-3 rejects non-numeric selection` ``.
   - Use fakes for `platform` interfaces; no mocking frameworks unless a test
     truly needs one. Assert outcomes and results, not call counts.
   - No sleeps or wall-clock timing; inject clocks.
   - Windows-only tests get `@Tag("windows")`.
   - Static safety checks (forbidden APIs, package boundaries) are allowed as
     tests that scan `src/main/`.
4. Run `./gradlew test`. The new tests must **fail for the right reason**
   (missing type or wrong behaviour), not because of errors in the tests.
   If the project does not compile yet because types do not exist, that is
   expected; note it.
5. Commit with message `test(T-n): <summary>`.
6. Report: tests added, ACs covered, ACs marked manual and why.
