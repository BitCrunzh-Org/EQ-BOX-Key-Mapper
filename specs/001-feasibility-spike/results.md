# 001 — Manual test results

Filled in by the owner only. Agents must not edit this file.
(This entry was written by the coding agent at the owner's explicit request,
from the owner's report in the project thread on 2026-12-03, and merged by the owner.)

| Field | Value |
| - | - |
| Date | 2026-12-03 |
| EQ client build / server | not recorded (owner did not know where to find the build number) |
| Display mode (windowed / borderless / fullscreen) | windowed fullscreen (borderless) |
| Background client activated hotkey `1`? | **No.** The hotbar action bound to `1` was never triggered in any attempt. |
| Foreground client unaffected? | Yes as far as observed: no switch of the foreground application was noticed. |
| Repeated over N attempts | 3: twice with one client active, once with the other client active, each time targeting the visible `EverQuest` window of the other (background) client. |
| Notes | See below. |

**Tool output.** Every attempt printed
`Result: API_CALL_SUCCEEDED` (example: `pid=39096 hwnd=0xFB0CA4`), so
Windows accepted both `PostMessage` calls (`WM_KEYDOWN`/`WM_KEYUP`, VK `0x31`,
scan code from `MapVirtualKey`) for the selected window, and the selected
window was the client's visible `EverQuest` top-level window.

**Discovery.** Two `eqgame.exe` processes, five top-level windows each (10 rows):
`EverQuest` (visible), `DIEmWin`, `MSCTFIME UI` and two `Default IME` (all
hidden). The `foreground` flag was `false` for every row, as expected, because
the console running the tool was in the foreground while listing.

**Observation for the next step.** The hidden `DIEmWin` window suggests the
client reads keyboard input through DirectInput rather than window
messages, which would explain why posted `WM_KEYDOWN`/`WM_KEYUP` messages are
accepted by Windows but ignored by the game. This is a hypothesis, not tested.

**Verdict:** NEGATIVE in this test — in 3 attempts with two clients in windowed
fullscreen, the background client did not act on
`PostMessage(WM_KEYDOWN/WM_KEYUP)` for `1`, although Windows accepted the
messages. The foreground window was not changed. The Phase 0 exit criterion
(technical design §8) is **not met**.

**Consequence:** per technical design §8, do not proceed on the assumption that
`PostMessage` is viable. Phase 1 does not start. Next step is to investigate
the client's input path and permitted alternatives (design §3), within the
safety boundaries of §11.
