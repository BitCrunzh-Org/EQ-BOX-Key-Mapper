# EQ-BOX-Key-Mapper

Windows utility that forwards configured keys to background EverQuest
clients without changing focus. See
[`specs/000-product/technical-design.md`](specs/000-product/technical-design.md).

**Status:** Phase 0 — feasibility spike
([`specs/001-feasibility-spike`](specs/001-feasibility-spike/)).

## Running the Phase 0 spike

The spike (`app.SpikeMain`) answers one question: does a background EQ client
act on a `1` key posted to its window? It lists EQ windows, you pick one, and
it posts `WM_KEYDOWN`/`WM_KEYUP` for `1` to that window. It never changes the
foreground window, needs no administrator rights and does not touch EQ process
memory.

**Prerequisites (Windows):** JDK 21 on `PATH` or in `JAVA_HOME`. The Gradle
wrapper downloads Gradle and all dependencies on first run.

**Steps:**

1. Check Daybreak's current rules on multiboxing and input tools first. Whether
   to run this test is the owner's call.
2. Start two EQ clients, logged in, in the same display mode you normally play
   in (windowed / borderless / fullscreen). Put an obvious ability or
   `/say` macro on hotbar slot 1 of the character that will be in the
   background.
3. In a terminal in the repository root run:

   ```
   gradlew.bat run
   ```

   The tool looks for `eqgame.exe` by default. For a different executable name
   pass it as the first argument: `gradlew.bat run --args="eqgame.exe"`.
   (`./gradlew run` from Git Bash works the same way.)
4. Read the list. Each row shows `[index] pid=… start=… hwnd=0x… visible=…
   foreground=… title="…"`. A client can have several windows; pick the
   visible game window of the client that will be in the **background**, and
   type its index followed by Enter.
5. During the 5-second countdown, click into the **other** client so the
   selected one is in the background.
6. Observe: does the background client fire hotbar 1? Is the foreground client
   unaffected (no `1` typed, no ability fired)?
7. Repeat a few times, also with the roles of the two clients swapped.
8. Record the outcome in
   [`specs/001-feasibility-spike/results.md`](specs/001-feasibility-spike/results.md).
   Only the owner fills in that file.

The tool prints a `DeliveryResult`. `API_CALL_SUCCEEDED` only means Windows
accepted the posted messages; it does not prove that the game acted on the
key. Only what you see in the client counts. `TARGET_NO_LONGER_VALID` means
the window closed or its process changed before sending; nothing was sent.

Alternative without Gradle at run time: `gradlew.bat installDist` creates
`build\install\eq-box-key-mapper\bin\eq-box-key-mapper.bat`, which can be
started directly (optionally with the executable name as argument).

## How this repo is built

Spec-driven, by three agents with separate roles (see [`CLAUDE.md`](CLAUDE.md)):

| Agent | Runs where | Does |
| - | - | - |
| test-writer | Coding session (subagent) | Writes failing tests from acceptance criteria |
| implementer | Coding session (subagent) + `claude-address-review.yml` | Makes tests pass; answers review feedback |
| reviewer | `claude-review.yml` (GitHub Actions) | Reviews against spec + [`REVIEW.md`](REVIEW.md), approves or requests changes |

Flow for each task:

1. The coding agent runs `/deliver-task`: test-writer, then implementer, then
   opens a PR. `auto-merge.yml` turns on auto-merge.
2. `claude-review.yml` reviews the PR. Its `review-gate` check passes only on
   approval.
3. On "changes requested", `claude-address-review.yml` lets the coding agent
   fix or rebut each comment and push, which triggers a new review.
   After 3 rounds the PR is labelled `needs-human` and stops.
4. When `build` and `review-gate` are green, GitHub merges automatically.

Skills: `.claude/skills/` (`spec-slice`, `deliver-task`, `write-tests`,
`implement-task`, `review-pr`, `address-review`).
