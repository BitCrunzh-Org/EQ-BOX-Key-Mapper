# EQ-BOX-Key-Mapper

Windows utility that forwards configured keys to background EverQuest
clients without changing focus. See
[`specs/000-product/technical-design.md`](specs/000-product/technical-design.md).

**Status:** Phase 0 — feasibility spike
([`specs/001-feasibility-spike`](specs/001-feasibility-spike/)).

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
