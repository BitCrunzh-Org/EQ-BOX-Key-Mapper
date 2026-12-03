# 002 — Plan

## Approach

Extend the existing spike CLI (`app.SpikeCli`) with a method choice. Each
method is a `BackgroundKeySender` implementation in `platform.windows`, so
the CLI flow stays testable with fakes. Selection and validation logic from
001 is reused unchanged.

## Modules and types

| Package | Type | Purpose | ACs |
| - | - | - | - |
| `core` | `DeliveryMethod` | Enum of the five method names; parsing rejects unknown input | AC-1 |
| `core` | `FocusHopPlan` | Pure step sequence and decision logic for focus hop (send only if target confirmed foreground; always try to restore) driven by a `ForegroundControl` interface | AC-5, AC-6 |
| `platform` | `ForegroundControl` | Interface: get foreground, request foreground, send key via system input | AC-5 |
| `platform.windows` | `PostActivateKeySender`, `DiEmWinKeySender`, `PostCharKeySender` | `PostMessage` only | AC-2, AC-3, AC-4 |
| `platform.windows` | `FocusHopKeySender` | Only class allowed to call `SetForegroundWindow` / `SendInput` | AC-5, AC-7 |
| `app` | `SpikeCli` | Ask for method per send, log result and timing | AC-1, AC-6, AC-8 |

## Test strategy

- Unit tests (any OS): `DeliveryMethod` parsing; `FocusHopPlan` with a fake
  `ForegroundControl` covering: target becomes foreground (key sent,
  focus restored), target refused (nothing sent, `UNSUPPORTED_INPUT_METHOD`),
  target invalid (nothing sent), restore fails (reported); CLI flow with
  fakes.
- Static safety test: forbidden APIs allowed only in `FocusHopKeySender`
  (AC-7). Architecture tests from 001 unchanged.
- Windows-tagged smoke tests: message senders post to a test window owned
  by the test process.
- In-game behaviour: manual only (AC-10).

## Windows notes

Windows restricts which process may change the foreground window. The
console running the tool normally holds the last user input, which usually
permits it; if Windows refuses, AC-5(f) applies and the result is recorded.
No workaround that needs elevation or hooks into other processes is allowed.
