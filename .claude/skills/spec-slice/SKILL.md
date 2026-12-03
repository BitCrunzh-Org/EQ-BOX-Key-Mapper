---
name: spec-slice
description: Turn a phase or feature of the product spec into specs/NNN-name/spec.md, plan.md and tasks.md with numbered acceptance criteria and tasks. Use when starting a new phase or feature, never for a single task.
---

# Spec slice

Input: a phase/feature name from `specs/000-product/technical-design.md`.

1. **Check the gate.** If the feature is Phase 1 or later, read
   `specs/001-feasibility-spike/results.md`. If the verdict is not a positive
   result written by the owner, stop and say so.
2. **Pick the number.** Next free `NNN` under `specs/`.
3. **Write `spec.md`** — goal, in/out of scope, and acceptance criteria
   `AC-1..n`. Each AC is observable and testable (or explicitly marked
   *manual*), cites the design section it comes from, and states behaviour,
   not implementation. Copy constraints from design §3, §4 and §11 that apply.
4. **Write `plan.md`** — packages/types per CLAUDE.md layout, which AC each
   type serves, and the test strategy (unit vs Windows-tagged vs manual).
5. **Write `tasks.md`** — ordered tasks `T-1..n`, each small enough for one
   PR, each listing the ACs it covers. Every AC is covered by at least one task.
6. **Open questions.** Anything the design leaves open (see design §12) goes
   into a `## Open questions` section and a GitHub issue labelled
   `spec-question`. Do not invent answers.
7. Open the result as a PR labelled `spec-change`. It is reviewed by the owner
   and is never auto-merged.
