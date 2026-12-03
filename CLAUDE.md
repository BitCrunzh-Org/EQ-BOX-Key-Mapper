# EQ-BOX-Key-Mapper — agent instructions

Windows utility that forwards configured keys to background EverQuest clients.
The source of truth is the technical design in `specs/000-product/technical-design.md`.

## Spec-driven development

All work follows this chain. Nothing is built that does not trace back to the spec.

```
specs/000-product/technical-design.md   (product spec, owned by the human)
  -> specs/NNN-feature/spec.md          (feature slice: scope + acceptance criteria AC-n)
  -> specs/NNN-feature/plan.md          (technical approach, modules, interfaces)
  -> specs/NNN-feature/tasks.md         (small tasks T-n, each mapped to AC-n)
  -> tests (test-writer)  -> code (implementer)  -> PR -> review (reviewer) -> auto-merge
```

- One task (or a tightly related group) per pull request.
- Every PR description lists the task IDs and acceptance criteria it covers.
- If the spec is wrong, ambiguous or missing something, do not guess. Open a
  GitHub issue labelled `spec-question` and stop work on that task.
- Spec changes are made by the human only. Agents may propose them in a PR
  labelled `spec-change`, which is never auto-merged.

## Roles

| Role | Definition | May change | Must not change |
| - | - | - | - |
| test-writer | `.claude/agents/test-writer.md` | `src/test/**`, test fixtures | `src/main/**`, specs |
| implementer | `.claude/agents/implementer.md` | `src/main/**`, build files, `tasks.md` checkboxes | tests (except compile fixes the test-writer agreed to), specs |
| reviewer | `.claude/agents/reviewer.md` + `REVIEW.md` | nothing (comments and review verdict only) | any file |

The test-writer always runs before the implementer for a task, in a separate
context, so tests are derived from the spec and not from the implementation.

## Hard gates

- **Phase gate:** Phase 0 (feasibility spike) must be manually verified by the
  human with real EQ clients before any Phase 1+ task starts. The result is
  recorded in `specs/001-feasibility-spike/results.md`. Agents never mark that
  file as passed.
- **Safety boundaries (spec §11):** no DLL injection, no process-memory access,
  no drivers, no admin elevation, no anti-cheat bypass, no logging of keys
  outside configured mappings. A PR that crosses one of these is rejected.
- **No silent fallback to `SendInput`** for background delivery (spec §4.4).

## Tech stack

- Kotlin/JVM, Gradle (Kotlin DSL) with the Gradle wrapper committed.
- JNA for user32/kernel32. No native code unless a task explicitly allows it.
- Tests: JUnit 5 + kotlin.test. Windows-only tests are tagged `@Tag("windows")`
  and skipped on non-Windows runners.
- Logging: SLF4J + Logback.

## Architecture rules

- Package layout:
  - `core` — domain model, mapping engine, target resolution. Pure Kotlin, no JNA.
  - `platform` — interfaces (`EqInstanceProvider`, `GlobalKeyCapture`, `BackgroundKeySender`).
  - `platform.windows` — JNA implementations. Only package allowed to import `com.sun.jna`.
  - `app` — wiring, configuration, UI, tray.
- `core` must not depend on `platform.windows` or `app`.
- Hook callbacks only enqueue events and return (spec §4.2).
- Instance identity is PID + process start time, never HWND alone (spec §4.1).
- `DeliveryResult` uses `API_CALL_SUCCEEDED`, never `SUCCESS` (spec §6).

## Commands

- Build and test: `./gradlew build`
- Unit tests only: `./gradlew test`
- Windows tests: `./gradlew test -PincludeWindowsTests` (Windows only)

## Pull requests

- Branch name: `task/NNN-T<n>-short-name`.
- Use the PR template. Keep PRs small (aim for under ~400 changed lines).
- Do not merge manually. Auto-merge happens when CI and the review gate pass.
