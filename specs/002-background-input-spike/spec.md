# 002 — Background input spike (Phase 0, second attempt)

Source: technical design §3, §4.4, §8 Phase 0 ("investigate the client's
input path and permitted alternatives first"), §11. Background and options:
`research.md`.

Phase 1 stays blocked. This slice only extends the Phase 0 diagnostic tool.

## Goal

Answer two questions with real EQ clients:

1. **Experiment A:** does any other window-message variant reach a
   background EQ client? (Expected: no. This closes the question.)
2. **Experiment B — focus hop:** does EQ act on a key if the tool briefly
   makes the target client the foreground window, sends the key through the
   normal input path, and then gives focus back? How fast and how reliable
   is that?

## Owner decision recorded by merging this spec

Experiment B changes the foreground window on purpose, for a short time.
That conflicts with technical design §2 ("avoid changing the foreground
window"), §4.4 ("never change the foreground window") and §9 AC-5. Merging
this spec means the owner allows that conflict **for this diagnostic tool
only**. The product design is not changed now; if B succeeds, a separate
`spec-change` PR to the technical design will propose it.

This is an explicit, separately evaluated method (§4.4), never a silent
fallback: the user picks the method by name and the tool reports which
method ran.

## Scope

In scope: new selectable delivery methods in the existing spike CLI.
Out of scope: hotkey capture, mapping, UI, tray, configuration, multiple
targets, anything in Phase 1+.

## Acceptance criteria

- **AC-1** The CLI lets the user choose a delivery method by name for each
  send: `post` (the Phase 0 method, unchanged), `post-activate`,
  `post-diemwin`, `post-char`, `focus-hop`. Invalid input sends nothing.
  (§4.4)
- **AC-2** `post-activate` posts `WM_ACTIVATEAPP(TRUE)`, `WM_ACTIVATE(WA_ACTIVE)`
  and `WM_SETFOCUS` to the target window, then the Phase 0 key-down/key-up
  pair, then the matching deactivate messages. It never changes the real
  foreground window. (§3)
- **AC-3** `post-diemwin` posts the Phase 0 key pair to the same process's
  `DIEmWin` window instead of its `EverQuest` window. If the process has no
  `DIEmWin` window, it reports `TARGET_NOT_FOUND` and sends nothing. (§3)
- **AC-4** `post-char` posts `WM_KEYDOWN`, `WM_CHAR('1')`, `WM_KEYUP` to the
  target window. (§3)
- **AC-5** `focus-hop`: (a) remembers the current foreground window;
  (b) revalidates the target (PID + start time + HWND, as 001 AC-4);
  (c) asks Windows to make the target the foreground window; (d) only if
  Windows confirms the target is now foreground, sends key-down/key-up for
  `1` with `SendInput`; (e) restores the remembered window as foreground;
  (f) if (c) fails, sends nothing and reports `UNSUPPORTED_INPUT_METHOD`.
  It never sends a key while a window other than the target is foreground.
  (§4.4, §10 "HWND becomes stale")
- **AC-6** `focus-hop` logs the method, each step's API result, whether the
  original foreground window was restored, and the elapsed time from step
  (c) to step (e) in milliseconds.
- **AC-7** The 001 safety test is narrowed with two named exemptions, and
  every other class stays under the old rule. (§4.4)
  - `FocusHopKeySender` may use `SendInput`, `SetForegroundWindow` and the
    other focus-changing calls needed for AC-5.
  - `PostActivateKeySender` may name only the faked activation messages it
    posts for AC-2 (`WM_ACTIVATEAPP`, `WM_ACTIVATE`, `WM_SETFOCUS`,
    `WM_KILLFOCUS`). It may not call any focus-changing API.
- **AC-8** Every method returns a `DeliveryResult`; success of the API calls
  is `API_CALL_SUCCEEDED`, never proof the game acted. (§6)
- **AC-9** No DLL injection, no process-memory access, no driver, no
  administrator rights, no logging of keys other than the forwarded `1`.
  (§11)
- **AC-10** *(manual)* The owner runs each method against a background
  client, at least 5 times for `focus-hop` and 3 times for the others, in
  the display mode they play in, and records in `results.md`: did the
  target's hotbar 1 fire, did the original client's hotbar 1 fire, was
  focus back on the original client afterwards, any visible flicker, and
  the logged `focus-hop` times.

## Open questions

1. Is a focus hop acceptable as the product's delivery method if it works?
   (Owner; decided after the test, via a technical-design `spec-change`.)
2. Is forwarding keys this way allowed on the owner's server under
   Daybreak's rules? (Owner; see `research.md` §4.)
