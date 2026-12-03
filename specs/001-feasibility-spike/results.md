# 001 — Manual test results

Filled in by the owner only. Agents must not edit this file.
(This entry was written by the coding agent at the owner's explicit request,
from the owner's report in the project thread on 2026-12-03, and merged by the owner.)

| Field | Value |
| - | - |
| Date | 2026-12-03 |
| EQ client build / server | not recorded |
| Display mode (windowed / borderless / fullscreen) | not recorded |
| Background client activated hotkey `1`? | **No.** The hotbar action bound to `1` was never triggered. |
| Foreground client unaffected? | No switch of the foreground application was observed. |
| Repeated over N attempts | not recorded |
| Notes | Tool: `app.SpikeMain` (T-7), posting `WM_KEYDOWN`/`WM_KEYUP` for VK `0x31` with `MapVirtualKey` scan code via `PostMessage` to the selected background EQ window. The printed `DeliveryResult` was not recorded. |

**Verdict:** NEGATIVE — an unmodified EQ client does not act on
`PostMessage(WM_KEYDOWN/WM_KEYUP)` for `1` while in the background. The
foreground window was not changed (AC-7 behaviour held), but the Phase 0 exit
criterion (technical design §8) is **not met**.

**Consequence:** per technical design §8, do not proceed on the assumption that
`PostMessage` is viable. Phase 1 does not start. Next step is to investigate
the client's input path and permitted alternatives (design §3), within the
safety boundaries of §11.
