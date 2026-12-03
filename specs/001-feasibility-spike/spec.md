# 001 — Feasibility spike (Phase 0)

Source: technical design §8 Phase 0 and §13.

## Goal

Find out whether an unmodified EQ client acts on key input posted to its
window while it is in the background. The answer decides the input
architecture. Nothing beyond this spike is built until a human has verified
the result.

## Scope

In scope: a standalone command-line diagnostic program that
1. lists candidate EQ processes and their top-level windows,
2. lets the user choose one window,
3. posts a `1` key-down/key-up pair to it,
4. logs the API-level result.

Out of scope: hotkey capture, mapping UI, tray, configuration, multi-target.

## Acceptance criteria

- **AC-1** The tool lists every running process whose executable name matches
  the configured EQ executable name (default `eqgame.exe`, case-insensitive).
- **AC-2** For each process it lists all top-level windows with PID, process
  start time, HWND, window title, visible flag and whether it is the
  foreground window. It does not assume the first HWND is the game window.
- **AC-3** The user selects a target by list index; invalid input is rejected
  without sending anything.
- **AC-4** Before sending, the tool revalidates that the HWND still exists and
  still belongs to the same PID + start time. If not, it reports
  `TARGET_NO_LONGER_VALID` and sends nothing.
- **AC-5** The tool posts `WM_KEYDOWN` then `WM_KEYUP` for virtual key `0x31`
  (`1`) with a correctly constructed `lParam` (repeat count 1, scan code from
  `MapVirtualKey`, transition bits set for key-up).
- **AC-6** The result is reported as a `DeliveryResult` value; a successful
  `PostMessage` is reported as `API_CALL_SUCCEEDED`, never as success of the
  in-game action.
- **AC-7** The tool never changes the foreground window and never calls
  `SendInput`.
- **AC-8** The tool runs without administrator rights and does not touch EQ
  process memory.

## Human verification (exit criterion)

Done manually by the owner with two real EQ clients and recorded in
`results.md`: does the background client activate its hotkey for `1`, and does
the foreground client stay unaffected? Test in the display mode actually used.
