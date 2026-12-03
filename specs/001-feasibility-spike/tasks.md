# 001 — Tasks

Each task is one PR. Order matters. For each task the test-writer writes
tests first, then the implementer makes them pass.

- [x] **T-1 Project skeleton** — Gradle Kotlin DSL project with wrapper, JUnit 5,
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

### Follow-ups from the T-1 review

- [ ] **T-8 Build and test hygiene** — *(ACs: none — supports AC-7, AC-8 and
      the CLAUDE.md architecture rules)*
      1. `-PincludeWindowsTests` is honoured by value: `=false` (or absent)
         excludes the `windows` tag; present or `=true` includes it.
      2. Architecture tests also catch fully qualified references in code
         (e.g. `com.sun.jna.Native.load(...)`, `platform.windows.Foo()`),
         not only `import` lines, and treat `app.` and `platform.windows.`
         consistently. Comments must not cause false positives.
      3. `gradle-wrapper.properties` pins `distributionSha256Sum` to the
         published checksum of `gradle-8.14.3-bin.zip`. The value must come
         from services.gradle.org, not be guessed; if it cannot be fetched,
         open a `spec-question` issue instead.
- [ ] **T-9 CI exercises the non-Windows path** — add a Linux job to
      `ci.yml` that runs `./gradlew build` without `-PincludeWindowsTests`,
      so the tag exclusion is tested. Touches a workflow: label the PR
      `spec-change`; the owner merges it. *(ACs: none)*

After T-7: the owner runs the manual test and fills in `results.md`.
Phase 1 specs are only written after a positive result.
