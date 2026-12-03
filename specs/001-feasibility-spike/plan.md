# 001 — Plan

## Approach

A Gradle Kotlin/JVM project with a single CLI entry point
(`app.SpikeMain`). Windows calls go through JNA behind the interfaces from the
technical design §6, so the selection and validation logic can be unit-tested
on any OS with fakes.

## Modules and types

| Package | Type | Purpose | ACs |
| - | - | - | - |
| `core` | `EqInstance`, `WindowInfo` | Domain data: PID, start time, HWND, title, visible, foreground | AC-2 |
| `core` | `DeliveryResult` | `API_CALL_SUCCEEDED`, `TARGET_NOT_FOUND`, `TARGET_NO_LONGER_VALID`, `UNSUPPORTED_INPUT_METHOD`, `ERROR` | AC-6 |
| `core` | `KeyMessageParams` | Builds `lParam` for key-down/key-up from scan code | AC-5 |
| `core` | `TargetSelection` | Parses user choice, rejects invalid input | AC-3 |
| `core` | `TargetValidator` | Revalidates PID + start time + HWND before sending | AC-4 |
| `platform` | `EqInstanceProvider`, `BackgroundKeySender`, `WindowSystem` | Interfaces | — |
| `platform.windows` | `JnaEqInstanceProvider` | Toolhelp/`EnumWindows`/`GetWindowThreadProcessId`/`GetForegroundWindow` | AC-1, AC-2 |
| `platform.windows` | `PostMessageKeySender` | `PostMessage` only; no `SendInput`, no focus calls | AC-5, AC-7 |
| `app` | `SpikeMain` | CLI loop: list, choose, validate, send, log | all |

## Test strategy

- Unit tests (any OS): `KeyMessageParams`, `TargetSelection`,
  `TargetValidator`, CLI flow with fake provider/sender.
- Architecture test: no class in `core` imports `com.sun.jna` (AC-8 support).
- Static check test: source does not reference `SendInput` or
  `SetForegroundWindow` (AC-7).
- Windows-tagged smoke test: provider enumerates windows of the current
  process without throwing.
- In-game behaviour is verified manually only (see `spec.md`).
