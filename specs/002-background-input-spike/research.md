# 002 — Research: how EverQuest reads keyboard input

Written 2026-12-03 after the negative Phase 0 result
(`specs/001-feasibility-spike/results.md`). This is an agent's research
summary, not a test result. Claims marked *inferred* are reasoning, not
measurements.

## 1. Are both clients EverQuest 1?

Yes, very likely. The Phase 0 tool only lists processes named `eqgame.exe`
(001 AC-1), and both rows were `eqgame.exe`. EverQuest 2's client is
`EverQuest2.exe`, so an "EverQuest2" *folder* in the path is just where that
copy was installed. The tool prints `path=` for every process; the owner can
confirm by checking that both paths end in `eqgame.exe`.

## 2. Why PostMessage did not work

- Each client owns a hidden `DIEmWin` window. That window belongs to
  Microsoft DirectInput 8 (`dinput8.dll`), which creates it to collect
  keyboard and mouse data on modern Windows. *Inferred:* EQ reads gameplay
  keys through DirectInput, not from `WM_KEYDOWN` messages on its
  `EverQuest` window.
- DirectInput takes its keyboard data from the system input stream
  (real keyboard or `SendInput`), not from messages posted to a window. A
  posted `WM_KEYDOWN` is therefore accepted by Windows (`API_CALL_SUCCEEDED`)
  and never seen by the game. This matches our result exactly.
- Others report the same: AutoIt `ControlSend` to EQ "always returns 1" but
  EQ ignores it; the IonBC developer writes that "DirectInput/EQ blanket
  ignores virtual keycodes, so sending to a window handle via ... Send or
  PostMessage just won't work"; a RedGuides developer says a key press only
  works "if it is the foreground window"; a 2012 dual-boxing thread says
  "Everquest requires a window to be in the foreground to receive actions."
- *Inferred:* EQ opens the keyboard with DirectInput's *foreground*
  cooperative level, so a client only acts on keys while its window is the
  active (foreground) window. If it used *background* level, both clients
  would react to every physical key press, which the owner would have
  noticed.

**Conclusion:** on one PC, without touching the EQ process, there is very
likely no way to make a *background* EQ client act on a key. Only the
foreground client reads keys.

## 3. Options and the §11 safety boundaries

| # | Option | How it works | Within §11? | Fits product goals (§2, §9)? | Verdict |
| - | - | - | - | - | - |
| 1 | More `PostMessage` variants (to `DIEmWin`, fake `WM_ACTIVATE`, `WM_CHAR`) | Same as Phase 0 with other messages | Yes | Yes | Very likely to fail (see §2). Cheap to try once to close the question. |
| 2 | **Focus hop**: briefly make the target client the foreground window, send the key with `SendInput`, switch back | Uses the normal input path EQ already accepts | Yes: no injection, no memory access, no driver, no admin | **No**: §2 says "avoid changing the foreground window", §4.4 "never change the foreground window", §9 AC-5 "does not change window focus" | Only single-PC option likely to work. Needs an owner decision to relax the focus rule. Risks: visible flicker, a few ms to ~100 ms delay, Windows may refuse the focus change, key could reach the wrong client if timing is off. |
| 3 | One PC per client + network key forwarder (like HotkeyNet, Input Director, IonBC) | Each client is foreground on its own PC; the forwarder types the key there | Yes | Changes the product (§1 "standalone utility", one machine) | Works for others, but needs extra PCs. |
| 4 | Virtual machines, one client per VM | As option 3 inside VMs | Yes | Changes the product | Daybreak's help article lists "Playing on virtual machines" among things not allowed. Not recommended. |
| 5 | Inject into EQ (ISBoxer/Inner Space, WinEQ2, MacroQuest style) | Hooks DirectInput inside the client | **No**: DLL injection / process memory | — | Out of scope by §11. |
| 6 | Virtual keyboard driver (Interception, vJoy style) | Kernel driver | **No**: driver | — | Out of scope by §11, and still only reaches the foreground window. |

## 4. Game rules (owner's call)

Not decided here; flagged for the owner.

- Daybreak's help article on special-ruleset servers lists limits such as
  "Boxing any more than 2 characters" (Aradune, TrueBox), "Absolutely No
  Automated/Unintended Game-play" (Rizlona), and for any server "Unattended
  Gameplay" and "Playing on virtual machines". It says nothing explicit
  about multiboxing or key broadcasting on regular live servers. Silence is
  not a permission.
- Option 2 sends one real key press per physical key press, while the
  player is at the keyboard. Whether that is allowed on the owner's server
  is the owner's decision. TrueBox servers allow only one client per PC, so
  options 1 and 2 are irrelevant there.

## Sources

- AutoIt forum, ControlSend and EverQuest: https://www.autoitscript.com/forum/topic/32630-controlsend-and-everquest/
- RedGuides, IonBC overview: https://www.redguides.com/community/threads/ionbc-legacy-read-overview.81758/
- RedGuides, EQ window management (non-MQ2): https://www.redguides.com/community/threads/eq-window-management-development-discussion-non-macro-mq2.90138/post-600825
- RedGuides, TrueBox: https://www.redguides.com/community/threads/truebox.79599/
- Dual-Boxing.com, Everquest (2012): https://www.dual-boxing.com/archive/index.php/t-48456.html
- Daybreak help, special server rules: https://help.daybreakgames.com/hc/en-us/articles/230630767
- DirectInput cooperative levels: https://documentation.help/directx8_c/idirectinputdevice8_setcooperativelevel.htm
