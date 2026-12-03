# EQ Multibox Hotkey Redirector

## Technical Design Specification

**Status:** Draft\
**Version:** 0.1\
**Date:** 2026-12-02\
**Target platform:** Windows 10/11, x64\
**Initial implementation:** Kotlin/JVM with JNA; native code only if a
demonstrated requirement cannot be met through supported Windows APIs.

------------------------------------------------------------------------

## 1. Purpose

Build a small, standalone Windows utility that lets a player send
selected keyboard keys to one or more already-running EverQuest (EQ)
client instances without bringing those client windows to the
foreground.

The first proof of concept (PoC) is deliberately narrow:

1.  Detect two or more running EQ client processes.
2.  Let the user select one background client.
3.  Globally capture **F1** while another EQ client is active.
4.  Send the equivalent of the **1** key to the selected background
    client.
5.  Verify that the background client receives the key and the
    foreground client does not.

The utility does **not** launch EQ, manage game accounts, or attempt to
interpret EverQuest commands. It forwards key events so that the
receiving client can activate its existing in-game hotkey.

## 2. Goals and non-goals

### Goals

-   Discover running EQ instances automatically.
-   Distinguish instances reliably enough for the user to select a
    target.
-   Support global hotkey mappings such as
    `F1 -> key 1 on Shadow Knight`.
-   Send a key-down followed by a key-up event.
-   Avoid changing the foreground window.
-   Allow mappings to target:
    -   one specific EQ instance;
    -   all EQ instances other than the foreground instance;
    -   all detected EQ instances.
-   Provide a small configuration UI and a system-tray presence.
-   Fail safely: if the target is unavailable or the input method is
    unsupported, report that rather than silently claiming success.

### Non-goals for the MVP

-   Starting or stopping EQ.
-   Managing EQ accounts, launchers, profiles, or game configuration.
-   Reading game memory, modifying the client, injecting code, or
    bypassing game protections.
-   Translating chat commands such as `/cast` or `/target`.
-   Supporting arbitrary games or applications.
-   Guaranteeing compatibility with every EQ rendering mode or client
    build.

## 3. Important technical uncertainty

Windows has several input paths, and they are not interchangeable:

-   `SendInput` injects input into the system input stream. It is
    normally delivered to the foreground input target; it is **not** a
    way to address an arbitrary background window.
-   `PostMessage(WM_KEYDOWN/WM_KEYUP)` posts window messages to a
    particular HWND, but many games do not use these messages as their
    gameplay input path. A successful API return does not prove that EQ
    acted on the key.
-   Games may use DirectInput, Raw Input, or other input handling.
    Posting legacy window messages may therefore have no effect.
-   A global hotkey registration (`RegisterHotKey`) notifies the utility
    but is not a reliable way to suppress the same key from reaching the
    foreground application.
-   A low-level keyboard hook (`WH_KEYBOARD_LL`) can observe and
    selectively suppress a key before it reaches the foreground
    application, but it has system-wide implications and must be
    implemented carefully.

**The central feasibility question is whether an unmodified EQ client
accepts a supported, non-invasive form of input while it is in the
background.** This must be tested before building the full application.
Do not assume that `PostMessage` works simply because the message was
posted.

## 4. Proposed architecture

``` text
+------------------------------------------------------+
|                 Kotlin/JVM application               |
|                                                      |
|  Configuration UI      Instance list     Mapping UI |
|          |                   |                |      |
|          +-------------------+----------------+      |
|                              |                       |
|                     Application service             |
|                              |                       |
|  +---------------------------+-------------------+  |
|  |                                               |  |
|  | Process/Window Discovery     Mapping Engine    |  |
|  |                                               |  |
|  +---------------------------+-------------------+  |
|                              |                       |
|                       Input Adapter                  |
|                              |                       |
+------------------------------|-----------------------+
                               |
                 Windows APIs via JNA initially
                               |
       +-----------------------+----------------------+
       |                       |                      |
 Global key capture     Target window lookup    Key delivery
 (hook / hotkey)        (PID, HWND)             (experimental)
       |                       |                      |
       +-----------------------+----------------------+
                               |
                      Running EQ clients
```

### Components

#### 4.1 Process and window discovery

Responsibilities:

-   Enumerate processes and identify likely EQ clients.
-   Find top-level windows belonging to each candidate process.
-   Record process ID, process name, executable path where accessible,
    HWND, window title, and whether the window is visible.
-   Refresh the list periodically and when a process exits or starts.
-   Handle multiple windows belonging to one process without assuming
    that the first HWND is the correct game window.

Implementation candidates:

-   Windows process enumeration through JNA or a small JVM library.
-   `EnumWindows`, `GetWindowThreadProcessId`, `IsWindow`,
    `IsWindowVisible`, and `GetWindowText` for window discovery.
-   Process identity should be based primarily on PID plus process start
    time, not HWND alone. HWND values can be reused after a window
    closes.

The application should initially display process/window information and
let the user select the correct game window manually. Automatic
character-name detection is out of scope unless a reliable, permitted
source is identified.

#### 4.2 Global hotkey capture

Responsibilities:

-   Capture configured combinations while EQ is in the foreground.
-   Distinguish key-down from key-up and avoid repeated dispatch caused
    by keyboard auto-repeat.
-   Optionally suppress the original key so it does not also activate a
    hotkey in the foreground EQ client.
-   Ignore injected events generated by the utility itself to prevent
    feedback loops.

Design:

-   Evaluate `WH_KEYBOARD_LL` for capture and suppression.
-   Keep the hook callback extremely short. It should enqueue an event
    and return; it must not perform window enumeration or input delivery
    inside the hook callback.
-   Run hook installation and its message loop on a dedicated thread.
-   Provide a clear emergency-disable mechanism, such as a configurable
    panic hotkey and tray-menu command.
-   Always remove the hook cleanly on shutdown.

`RegisterHotKey` may be evaluated for combinations where the original
key does not need to be suppressed. It should not be treated as
equivalent to a suppressing keyboard hook.

#### 4.3 Mapping engine

A mapping connects an input chord to a target selector and an output
key.

Example:

  Input   Target              Output
  ------- ------------------- --------
  F1      Shadow Knight       1
  F2      Shadow Knight       2
  F3      Monk                1
  F4      All other clients   1

Target selector types:

-   `INSTANCE`: one explicitly selected process/window instance.
-   `ALL_EXCEPT_FOREGROUND`: all detected EQ instances except the
    foreground EQ instance.
-   `ALL`: all detected EQ instances.

Rules:

-   A mapping must define whether the original key is suppressed.
-   A mapping must define whether key repeats are forwarded.
-   The default should suppress the trigger key only when the mapping is
    active and valid.
-   If the target disappears, do not redirect to another instance
    automatically.
-   If the target is ambiguous, do not send input.

#### 4.4 Input delivery adapter

Responsibilities:

-   Accept a target instance and an output key.
-   Send a key-down and key-up pair using the selected delivery
    strategy.
-   Report the attempted method and API-level result.
-   Never change the foreground window as a side effect.

Initial experiment:

1.  Obtain the selected target's HWND.
2.  Post `WM_KEYDOWN` and `WM_KEYUP` with an appropriate virtual-key
    code and scan-code/repeat information.
3.  Test whether EQ actually activates the configured in-game hotkey
    while the target window is in the background.
4.  Test both windowed and fullscreen/borderless modes if relevant.

A basic `PostMessage` test is only a diagnostic. Correct `lParam`
construction may be necessary, but correct message construction still
does not guarantee that EQ consumes the messages.

If this approach fails, stop and reassess. Do not silently fall back to
`SendInput`, because that would send to the foreground application
rather than the selected background instance. Any alternative input
mechanism must be separately evaluated for technical feasibility,
security implications, Windows compatibility, and compliance with the
game's rules.

### 4.5 User interface

MVP UI:

-   A small window or system-tray application.
-   A list of detected EQ instances with PID, window title, and
    foreground/background state.
-   A target selector.
-   A simple mapping editor: trigger key, target, output key.
-   Enable/disable toggle.
-   Visible status for hook state and input-delivery test results.

No launcher, account profiles, game startup orchestration, or elaborate
profile system is required.

## 5. Suggested technology

  -----------------------------------------------------------------------
  Area                    Initial choice          Reason
  ----------------------- ----------------------- -----------------------
  Main application        Kotlin/JVM              Keeps the application
                                                  aligned with the
                                                  intended Java/Kotlin
                                                  development stack

  Windows API             JNA                     Access to
                                                  user32/kernel32 APIs
                                                  without immediately
                                                  maintaining native code

  UI                      Compose for Desktop or  Choose based on
                          a minimal Java UI       preference; UI is not a
                                                  PoC dependency

  Configuration           JSON or TOML file       Human-readable and easy
                                                  to version

  Logging                 SLF4J + Logback         Useful diagnostics for
                                                  input experiments

  Native code             None initially          Add C/C++ only if JNA
                                                  proves insufficient
  -----------------------------------------------------------------------

Keep Windows-specific code behind interfaces so the mapping engine and
configuration logic remain testable independently.

## 6. Core interfaces (illustrative)

``` kotlin
data class EqInstance(
    val processId: Int,
    val processStartTime: Long,
    val windowHandle: Long,
    val windowTitle: String,
    val executablePath: String?
)

data class KeyMapping(
    val trigger: KeyChord,
    val target: TargetSelector,
    val outputKey: Key,
    val suppressTrigger: Boolean = true,
    val forwardRepeat: Boolean = false
)

sealed interface TargetSelector {
    data class Instance(val processId: Int, val processStartTime: Long) : TargetSelector
    data object AllExceptForeground : TargetSelector
    data object All : TargetSelector
}

interface EqInstanceProvider {
    fun findInstances(): List<EqInstance>
}

interface GlobalKeyCapture : AutoCloseable {
    fun start(onKey: (CapturedKey) -> Unit)
}

interface BackgroundKeySender {
    fun sendKey(instance: EqInstance, key: Key): DeliveryResult
}
```

`DeliveryResult` should distinguish at least:

-   `API_CALL_SUCCEEDED`: Windows accepted the API call; this does
    **not** prove the game processed the key.
-   `TARGET_NOT_FOUND`
-   `TARGET_NO_LONGER_VALID`
-   `UNSUPPORTED_INPUT_METHOD`
-   `ERROR`

Avoid naming the first state simply `SUCCESS`, because that would
overstate what has been verified.

## 7. Event flow

For the initial mapping `F1 -> key 1 on Shadow Knight`:

1.  The user starts EQ clients normally.
2.  The utility discovers the clients and the user selects the Shadow
    Knight instance.
3.  The user enables the mapping.
4.  The user presses F1 while the Shaman client is in the foreground.
5.  The global capture component detects F1.
6.  The mapping engine resolves the selected Shadow Knight instance.
7.  The capture component suppresses F1 if configured to do so.
8.  The input adapter attempts to send key 1 down and then key 1 up to
    the Shadow Knight window.
9.  Diagnostics record the target, method, and API-level result.
10. The user verifies in EQ whether the Shadow Knight's hotkey activated
    and whether the Shaman remained unaffected.

## 8. MVP implementation plan

### Phase 0 --- Feasibility spike

Build a tiny diagnostic program, not the full application.

-   Enumerate two running EQ processes and their top-level windows.
-   Print PID, HWND, title, and foreground status.
-   Allow the user to choose a target HWND.
-   Post a key-down/key-up pair for the `1` key to that HWND.
-   Test with one EQ client foreground and the other in the background.
-   Verify in-game behavior manually.

**Exit criterion:** A background EQ client reliably activates its
existing hotkey without the foreground client receiving the trigger or
output key.

If this criterion is not met, do not proceed on the assumption that
`PostMessage` is viable. Investigate the client's input path and
permitted alternatives first.

### Phase 1 --- Input capture

-   Add a dedicated global keyboard capture thread.
-   Capture F1 and suppress it when the test mapping is enabled.
-   Ensure key-up handling and auto-repeat behavior are correct.
-   Add an emergency disable action.
-   Confirm that the hook is removed on normal exit.

### Phase 2 --- Minimal usable application

-   Add instance list and manual target selection.
-   Add configurable trigger/output mappings.
-   Add enable/disable and tray controls.
-   Persist configuration.
-   Add structured diagnostic logging.

### Phase 3 --- Multi-target support

-   Implement `ALL_EXCEPT_FOREGROUND` and `ALL`.
-   Handle clients closing or restarting.
-   Prevent duplicate dispatch and input loops.
-   Add configurable key-down duration only if testing shows EQ requires
    it.

## 9. Acceptance criteria

The MVP is accepted only when all of the following are demonstrated:

1.  Two independently started EQ clients are detected.
2.  The user can select the intended background client unambiguously.
3.  Pressing F1 while the other client is foreground triggers the
    configured output hotkey in the selected client.
4.  The foreground client does not receive F1 or the forwarded output
    key when suppression is enabled.
5.  The utility does not change window focus.
6.  Holding F1 does not generate unintended repeated actions unless
    repeat forwarding is enabled.
7.  Closing or restarting a client does not cause input to be sent to a
    different or stale window.
8.  Disabling or exiting the utility restores normal keyboard behavior.

Test at minimum in the actual EQ display mode used by the player.
Results from a normal desktop test window are not sufficient evidence of
EQ compatibility.

## 10. Risks and mitigations

  -----------------------------------------------------------------------
  Risk                    Impact                  Mitigation
  ----------------------- ----------------------- -----------------------
  EQ ignores posted       Core feature does not   Make background
  window messages         work                    delivery the first
                                                  feasibility test

  EQ input differs by     Inconsistent behavior   Test windowed and
  display mode                                    borderless/fullscreen
                                                  modes separately

  Global hook suppresses  User loses normal       Provide panic disable,
  a key unintentionally   keyboard input          clear status, and safe
                                                  shutdown

  HWND becomes stale or   Input could reach the   Revalidate PID, process
  is reused               wrong window            start time, and HWND
                                                  before dispatch

  Key repeat causes       Unintended in-game      Track key state and
  multiple actions        actions                 default repeat
                                                  forwarding off

  Elevated privilege      Windows may block some  Run at the same
  mismatch                interactions            integrity level as EQ;
                                                  do not elevate by
                                                  default

  Game rules or security  Account or system risk  Review applicable
  software restrict input                         Daybreak rules and
  tools                                           security software
                                                  policies before using
                                                  any advanced input
                                                  mechanism
  -----------------------------------------------------------------------

## 11. Security, stability, and compliance boundaries

-   Do not inject DLLs into EQ or modify its process memory.
-   Do not install a kernel driver for the MVP.
-   Do not attempt to bypass anti-cheat or other game protections.
-   Do not request administrator privileges unless a specific,
    documented requirement is established.
-   Keep the global keyboard hook limited to configured keys and make it
    easy to disable.
-   Do not log unrelated keystrokes or collect keyboard input beyond the
    configured mappings.
-   Check Daybreak's current rules and any applicable server-specific
    rules before using automated input forwarding. This design does not
    assume that every input-forwarding method is permitted.

## 12. Open decisions

1.  Which EverQuest client executable/build and display mode will be the
    initial test target?
2.  Should F1 be suppressed from the foreground client whenever the
    redirector is enabled, or only when the selected target is
    available?
3.  Should mappings be limited to function keys initially, or support
    arbitrary key combinations?
4.  Should `ALL_EXCEPT_FOREGROUND` exclude only the foreground EQ
    client, or always target a manually selected set?
5.  Is a tray application sufficient, or is a small always-on-top
    control window desired?

## 13. Recommended first task

Create a standalone Kotlin/JNA feasibility spike that only:

-   lists candidate EQ processes and windows;
-   lets the user select one HWND;
-   posts the `1` key down/up messages to that window;
-   logs the API-level result.

Test with two EQ clients and record whether the background client
actually activates its hotkey. This result determines the input
architecture. Do not build the mapping UI or full hotkey redirector
until this experiment succeeds.
