# Review standard

Used by the reviewer agent (`.claude/skills/review-pr`) and by humans.
The reviewer approves only when there are no **blocking** findings.

## Blocking (request changes)

1. **Spec conformance** — the change does something the linked spec/task does
   not ask for, or misses an acceptance criterion it claims to cover.
2. **Traceability** — the PR does not list task IDs and acceptance criteria,
   or tests do not reference the AC they verify.
3. **Safety boundaries** (spec §11) — injection, memory access, drivers,
   elevation, anti-cheat bypass, logging unrelated keystrokes.
4. **Input correctness** (spec §3, §4.4) — `SendInput` used for background
   delivery, posting messages reported as verified success, focus changes as a
   side effect, redirecting to another instance when the target disappears.
5. **Architecture** — `core` importing JNA/Windows code, JNA outside
   `platform.windows`, work done inside a hook callback, HWND used as identity.
6. **Tests** — new behaviour without tests, tests weakened or deleted to make
   the build pass, tests that only assert mocks were called, flaky timing.
7. **Resource safety** — hooks or threads not released on shutdown, no
   emergency-disable path where the task requires one.
8. **Correctness bugs** — logic errors, race conditions, unhandled failures.

## Non-blocking (comment as `nit:`)

Naming, small readability improvements, documentation wording, optional
refactors. Nits never block approval.

## Format

- One inline comment per finding, on the relevant line.
- Start each comment with `blocking:` or `nit:`.
- Blocking comments state what is wrong, why (cite spec section / rule), and
  what a fix looks like.
- End with a summary review: verdict, list of blocking findings, and which
  acceptance criteria are verified by tests.
