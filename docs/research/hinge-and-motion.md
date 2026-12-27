# How the Fold 8 reports its hinge, and how Foldate can animate around the delays

Research notes, December 9, 2026. Sources are open-source projects built and tested on Galaxy Z Fold 8 hardware (mostly SM-F971U / SM-F971U1 on One UI 9), plus Android docs. Nothing here has been checked on our own phone yet; Phase 0 and the in-app Hinge probe do that.

## 1. Why unfolding feels slow: it's One UI policy, not hardware

Measured on an SM-F971U1 by the Duos launcher project:

| Situation | When content appears on the inner screen |
|---|---|
| Opening while the cover screen is awake | One UI notices the opening at **3–13°** (it commits the `TENT` device state), but waits until about **92°** to switch panels. Content first shows at a median **122°**. |
| Opening from sleep | The same inner panel shows content at about **25°**. |

So the hardware can light the inner screen much earlier. One UI chooses not to while the cover screen is in use. Other measurements from the same projects:
- Once the system decides to switch, the new panel lights **0.14–0.36 s** later (Blurp). A request to switch lands about **125 ms** later (Duos).
- Screen recordings show about **0.6 s of black** during One UI's fold animation, even though the real screen looks better. Judge effects on the phone, not from a recording.

## 2. Ways to read the hinge angle, best to worst

| Source | Access needed | What you get | Notes |
|---|---|---|---|
| Samsung's private "Folding Angle" sensor (vendor type ≥ 65536, e.g. 65686) | `com.samsung.permission.SSENSOR` (signature/privileged) | The real angle | **Closed to apps and to the shell (Shizuku).** Every project hit this wall. |
| `FoldInteractive` wallpaper log | Shizuku (shell) **and** Samsung's stock Folding wallpaper on the Home screen | Angle with three decimals, about **40 Hz** | Shell calls Samsung's `IWallpaperManager.semSendWallpaperCommand` (`service call wallpaper <txn> i32 5 s16 <action>`) and the wallpaper logs `mCurrentAngle[…]` under the tag `SprWallpaper\|FoldInteractive`. The transaction number moves between builds (90 on One UI 8, 92 on the Fold 8 Ultra's One UI 9), so read it from `IWallpaperManager$Stub` at runtime. Doesn't work with any other wallpaper. Used by Duo Fold Live and ZFoldDuo. |
| Sensor HAL log `lid_angle_fusion` | Shizuku (shell) | The true angle from about 8°, reported each time the hinge moves another **10–13°** (40–360 ms apart), only about 9 ms behind | No wallpaper requirement. Duos turns the steps into a smooth angle by gliding toward one step ahead. |
| System `TENT` commit (`dumpsys device_state`, logs) | Shizuku (shell) | One exact signal: "the phone has started opening", at 3–13° | The best trigger for early wake (section 3). Its timing is consistent; a first-angle threshold isn't. |
| Magnetometer + game rotation vector | None | An estimate: the cover half's magnets move past the inner half's magnetometer | Experimental. Needs a per-phone calibration table and anchoring at 0°/180° to cancel Earth's field. Errors of 7–10° in good cases, much worse when the phone turns or near metal (Duos `MagHinge`, Flip7 Angle Lab). |
| Public `Sensor.TYPE_HINGE_ANGLE` | None | **0°, 90°, 180° only** (reported resolution 90°), and late | The "90" reaches apps a median **477 ms** after the system knows the phone is opening, at a true angle anywhere from 26° to 111° (Duos). Good for "a fold happened", useless for following your hand. One fork reported a finer public sensor on some builds, so the Hinge probe checks. |
| Jetpack WindowManager `FoldingFeature` | None | `FLAT` / `HALF_OPENED`, on the inner screen only | Layout tool, not a tracker. |

Also useful:
- Device states on a Fold 8, from `cmd device_state print-states`: `CLOSED=0`, `TENT=1`, `HALF_OPENED=2`, `OPENED=3`. Concurrent-display states, with both panels lit, exist under names like `CONCURRENT_INNER_DEFAULT`. Their numbers differ by model, so read them at runtime.
- Model codes: `SM-F971x` is the Fold 8 (verified). `SM-F976x` is named as the Fold 8 Ultra by two projects (unverified). `SM-F966x` is the Fold 7.
- The public hinge sensor on the Fold 8 Ultra also reports resolution 90°.

### Measured on the owner's Fold 8 (December 10, 2026)
SM-F971U1, Android 17, Foldate's Hinge probe. Raw report in [../phase0-log.md](../phase0-log.md).
- **Public sensor:** `hinge_angle Wakeup` (Samsung, type 36) reported only 0°, 90° and 180°, with resolution 90°. That matches the research.
- **Samsung's fine sensors are present but closed to apps.** Registering a listener fails for all three:
  - `Folding Angle` (type 65686, `com.samsung.sensor.folding_angle`)
  - `lid_angle_fusion` (type 65695, `com.samsung.sensor.folding_state`)
  - `folding_state_lpm` (type 65697)

  The second one is the sensor behind the `lid_angle_fusion` log lines that the Power hinge feed plans to read.
- **Two logical displays.** Display 0 is the screen in use and changes size when the panel switches. Display 1 is the panel that just turned off. It's hidden from `getDisplays()` but still sends change events.
- **Screen switch timing:**
  - Unfolding: display 0 turned off and back on within 21–34 ms.
  - Folding: 75–79 ms.
  - Foldate received its new window size at the same millisecond as screen-on.

  "On" is the display state, not the first visible frame. The research puts visible content 0.14–0.36 s later.
- **The hinge sensor gives the earliest warning an app gets, but it depends on hand speed:**
  - Unfolding: 90° arrived from 60 ms to over 1.5 s before the switch, and 180° arrived 0.3–1.25 s after it.
  - Folding: 0° arrived 0.45–1.4 s before the switch to the cover screen.

  So the motion layer can arm itself on the 90° report and be ready for the inner screen's first frame.
- **Double layout.**
  - In one fold, Foldate first got the cover screen in landscape (751 dp wide) while the display was off, then portrait (475 dp) at screen-on.
  - In one unfold, the layout changed again 448 ms after screen-on (932 to 704 dp), probably auto-rotate settling. If so, that second jump is visible, so the motion layer should cover it too.

### Shell log on the owner's Fold 8 (December 10, 2026)
A 90-second `logcat` capture over USB while the owner opened and closed the phone 6 times. Logcat on the phone filtered it to the three line types Duos parses. Raw lines: [../data/fold8-hinge-log-2026-12-10.txt](../data/fold8-hinge-log-2026-12-10.txt). Parser: [tools/spike/hinge_cycles.py](../../tools/spike/hinge_cycles.py).
- **The `lid_angle_fusion` feed works.** It gives about 7 samples a second while the hinge moves (79–280 ms apart, median 142), in median steps of 11° (up to 46° on a quick open), from 3° to 178°. Each line is written as its sample arrives. It's coarse but timely, so the motion layer should glide between samples, as Duos does.
- **Opening with the cover screen awake (3 opens):**
  - One UI committed `TENT` at the lid switch (4–7°), then held `OPENED` until 92°, about 88°, and 92°.
  - That took 2.6 s, 2.0 s and 0.43 s depending on hand speed.
  - Early wake, which requests `OPENED` 280 ms after `TENT`, would have switched 2.3 s, 1.7 s and 0.15 s sooner, at about 10°, 15° and 55°.
- **Opening with the cover screen asleep (3 opens):** One UI committed `OPENED` straight away at the lid switch (3°, 6°, 12°). The panel can switch at the first degree, so the 92° wait is policy.
- **Closing (5 closes):**
  - One UI's policy left `OPENED` at 75–85°.
  - It committed `CLOSED` only at the lid switch (last angle 4–12°), 0.85–2.2 s later.
  - The angle crossed 40° 0.6–1.8 s before the cover switch. That's the room an "early cover" request at 40° would win.

### Early wake on the owner's Fold 8 (December 10, 2026)
[tools/spike/early_wake.py](../../tools/spike/early_wake.py) ran Duos's plan over adb: on `TENT`, wait 280 ms, request `OPENED`, and release once One UI reaches `OPENED` itself. Log: [../data/fold8-early-wake-2026-12-10.log](../data/fold8-early-wake-2026-12-10.log).
- **It worked on all three opens.** One UI committed `OPENED` within the 50–60 ms adb round trip, 336–344 ms after `TENT`, at about 8°, 16° and 22°.
- **Time saved:** One UI's own switch would have come at about 90°, 2.66 s, 1.88 s and 1.35 s later.
- **No flicker on release.** The request was cancelled 50–60 ms after One UI reached `OPENED`, and no further state change was committed.
- **The reset is clean.** `state reset` cleared the override every time, and `Override Request active: false` was confirmed afterwards.
- **Still to check:** whether apps on the inner screen draw sooner too, or only the panel, and how this behaves with the lock screen and with apps set to continue on the cover screen.

## 3. Early wake: the real fix for unfold lag (Power mode)

The shell user holds `CONTROL_DEVICE_STATE`, so with Shizuku Foldate can overrule One UI's wait. This is the realistic form of the "keep the inner screen ready" idea: the screen isn't on all the time, but it's on almost as soon as you start opening.

**How Duos does it (MIT, Fold 8):**
- **Early light:** when the system commits `TENT`, wait about 280 ms for the cover screen's handover. If the phone is still opening, request `OPENED`. The panels swap about 400 ms after the `TENT` commit, and content appears at about 25–40° instead of 122°.
- **Early cover:** while folding, once the hinge drops past about 40°, request `CLOSED`, so the cover screen is lit before the phone shuts. One UI alone waits until about 5°.
- **Always let go.** Release the request when the hinge physically arrives, when the hand reverses, when an opening stalls (700 ms without progress: a peek, or standing it up as a tent), on a 4 s watchdog, and on shutdown. Don't re-arm on the `TENT` that One UI commits again right after a release, or the screen flickers at a held angle.

**Risk:** a request left active can trap the phone on one screen. That can happen if the app is killed, or updated while a request is active. Recovery:
- Check: `adb shell dumpsys device_state | grep 'Override Request active'`
- Cancel: `adb shell cmd device_state state reset` (exact syntax to confirm in Phase 0)
- Foldate must reset any request on start, and never ship early wake without the watchdog and a unit-tested planner.

**Keeping the inner panel always on** is technically possible through concurrent-display states, but it costs battery all day and fights One UI. Early wake gets nearly all of the benefit, so Foldate won't offer always-on. (Lighting both only *while the phone
moves* is another matter: see [Both screens lit](#both-screens-lit-2026-12-21).)

## 4. Animation boost: animate every gap

Your idea is right. Motion that starts the instant something happens, and finishes when the new content is ready, makes waits invisible. A third-party app can't change the animations Samsung's launcher or other apps use. It can cover every gap it can detect:

| Gap | What Foldate shows | Tier |
|---|---|---|
| Hinge moving | Duo-style frosted glass over the moving half, or a light sweep, following the hinge | Standard: blur over the live screen, eased between hinge stops and learned timings. Power: follows the real angle. |
| Panel handover blackout | A prepared dark or frost layer that holds through the switch, then fades out over 250–300 ms once the new screen has content | Standard and Power |
| App redrawing after unfold | Keep the frosted layer until the app underneath has settled, so restarts look like a reveal, not a flash | Standard: timed hold, learned per app. Full build: settles on accessibility window events. |
| Early wake | The inner screen lights at about 30°, and the glass effect picks it up mid-motion | Power |
| Split pairs and Side Home (Foldate's own launches) | Scale and clip-reveal launch animations (`ActivityOptions.makeScaleUpAnimation` / `makeClipRevealAnimation`) from the button you tapped | Standard |
| Foldate's own screens | Shared-element transitions, predictive back, animated lists | Standard |
| System animation speed | Presets that keep motion responsive (0.75× to 1×) | Power |

**Three ways to draw over other apps:**
1. **Overlay with compositor blur** (FoldFX approach): a transparent `TYPE_APPLICATION_OVERLAY` window with `setBlurBehindRadius`, plus a scrim and sweep. It doesn't capture the screen and doesn't need an accessibility service, which makes it **Play-friendly**. It can't draw over the lock screen and has no 3D perspective. **This is Foldate's standard tier.**
2. **Accessibility overlay plus screenshots** (Duo Open, Blurp): draws above the lock screen and can project a snapshot through an AGSL shader. Screenshots are limited to about one every 333 ms, and Play restricts accessibility services that aren't accessibility tools. **This is a sideload build only.**
3. **Shell-side live frames** (ZFoldDuo, Duo Fold Live): live content through the glass, at the cost of more power and complexity. Later, if ever.

**What One UI 9 does to overlays** (from Blurp's notes; facts only, its code is GPL):
1. It stops drawing frames for background apps after about 4 s, so animations need their own frame clock thread.
2. Samsung's process freezer freezes an app a few minutes after last use, so a 1 px invisible window keeps it alive.
3. It hides overlays during its own fold animation, unless the window opts out with Samsung's `SEM_EXTENSION_FLAG2_SKIP_ASYNC_ROTATION` layout flag.
4. After the switch, the new panel needs a short frost hold (about 0.24 s) before revealing.

Foldate doesn't use the 1 px window of point 2: while it's up, Android shows "Foldate is displaying over other apps" for
good (seen on the Android 16 emulator, December 23, 2026). For point 1, a frame that doesn't come within 100 ms is run from
a timer instead (`MotionService.lateFrame`). Neither point has been measured on a Fold 8 with Foldate.

**Related settings:**
- "Lock when folded" and "Continue apps on cover screen" decide whether folding locks the phone. Projects tell users to turn off the first or set the second to Always.
- Temporary rotation locks during an animation must always be released. Duo Fold Live ships an "auto-rotate repair" button because this went wrong.

### Built in 0.2.0 (December 11, 2026)
The first version of the motion layer is an opaque cover that follows the real angle, not a blur. Choices made while building it:
- **Opaque, and touch to skip.** Android caps an untouchable overlay from another app at 80% opacity, so a cover that lets touches through would show the app behind it. The cover takes touches while it's up, any touch finishes it, and it's removed the moment it ends.
- **Glide, then spring.** The hinge log gives 11° steps about 7 times a second and nothing while still. Gliding ahead at the measured speed (capped at ¾ of a step) and following with a critically damped spring keeps it smooth without running ahead of the hand.
- **A rest finishes it.** No sample for max(rest setting, 1.3 × the expected gap) at 25° or more means the hand stopped. The cover finishes quickly and the inner screen stays.
- **150 ms, not 280 ms,** before asking for `OPENED` after `TENT`. In replays this asks at 4–6°, and the inner screen is up about 0.25 s after the first movement.
- Details and numbers: PLAN.md section 6.3, "Unfold animation and Early wake".

### Built in 0.3.0, after the first live test (December 11, 2026)
- **Live result for 0.2.0:** asked at +150–161 ms, inner screen at 4–28° and +238–273 ms, about 110 fps with one slow frame at the switch (`docs/data/fold8-live-0.2.0-2026-12-11.log`).
- **Pausing with the hand.** The ¾-step linear glide kept moving for up to 0.75 of a step after the hand stopped. It now decays: lead = v·τ·(1 − e^(−Δt/τ)), τ = half the expected gap, capped at half a step, so it slows into a stop. A rest only counts after the chosen rest time (default 1 s).
- **Folding.** While folding, One UI commits nothing until the lid switch, and `CLOSED` comes 0.35–1.1 s after the last angle sample. The fold covers in step with the angle from where it began (ease x^1.5), stays covered until the cover screen takes over, then clears there after the redraw hold. Below 35° a pause waits 3 s for the lid switch instead of counting as a rest.
- **Rotation.** An app overlay with `screenOrientation = SCREEN_ORIENTATION_LOCKED` holds the current rotation for the whole animation plus a chosen time (default 1 s). Checked on the Pixel Fold emulator with auto-rotate on. Not yet checked on One UI 9; if it's ignored there, the fallback is a bridge/Shizuku `cmd window user-rotation lock` with a guaranteed restore, which Duo Fold Live's "auto-rotate repair" warns about.
- **Real blur.** Each glass pane is a Dialog window of type `TYPE_APPLICATION_OVERLAY` with `setBackgroundBlurRadius`, so the compositor blurs whatever is behind it. Panes keep their size and only move. `WindowManager.isCrossWindowBlurEnabled` is false in battery saver or with reduced transparency; then a stronger tint stands in.
- **Faster wake.** The 150 ms wait after `TENT` is now 50 ms by default (Instant 0 ms, Careful 150 ms), and the request goes out on its own timer instead of the next frame. In replays the inner screen arrives at about +150 ms (Fast) or +100 ms (Instant).

## 5. What this changes in PLAN.md

- **Flow** is reordered:
  1. Hinge probe (now, standard).
  2. Overlay motion layer (standard).
  3. Power-mode hinge feed (`lid_angle_fusion`; FoldInteractive is optional).
  4. **Early wake** (Power).
  5. Latency meter, to prove the gain.
- The earlier claim that an app "can't keep the inner screen ready" is wrong for Power mode. Early wake is possible and has been measured on a Fold 8.
- **Fit's Power mode** uses `OVERRIDE_ANY_ORIENTATION_TO_USER`. Duos confirms the shell may set it on the Fold 8, that it restarts the app, and that it persists across reboots. Aspectly reported Samsung resetting other overrides at boot, so Phase 0 still checks.
- **Licences:**
  - MIT, reusable with notices: Duo Fold Live, Duo Open, Duos / Folio, ZFoldDuo, Nightfold, FoldFX.
  - GPL-3.0, read for facts only, no code: Blurp, Aspectly.

## Sources

Fold 8 projects:
- [rmb707/Duos-Public](https://github.com/rmb707/Duos-Public): launcher with measured early wake, `lid_angle_fusion` feed, magnetometer estimate and `OVERRIDE_ANY_ORIENTATION_TO_USER` (MIT). Key files: `priv/EarlyLightPlanner.kt`, `HingeFeed.kt`, `duo/MagHinge.kt`, `priv/AppCompatOverrides.kt`.
- [joeconsorti/duo-fold-live](https://github.com/joeconsorti/duo-fold-live): Duo-style fold animation for the Fold 8, using the FoldInteractive angle through Shizuku (MIT).
- [nihal711/Z-Fold-Duo-TEST](https://github.com/nihal711/Z-Fold-Duo-TEST): ZFoldDuo, a Fold 8 Ultra fork with device-state catalog, wallpaper transaction lookup and public-sensor fallback (MIT).
- [devdogs0/blurp](https://github.com/devdogs0/blurp): frost while folding, tested on the Fold 8; One UI 9 workarounds (GPL-3.0).
- [eberhard0/duo-open](https://github.com/eberhard0/duo-open): Fold 8 fork with stops-only sensor handling (MIT, upstream [marcoazeem/duo-open](https://github.com/marcoazeem/duo-open)).
- [Vibe-Coded-Studio/nightfold](https://github.com/Vibe-Coded-Studio/nightfold): 29 hinge-driven open effects for the Fold 8, using Shizuku (MIT).
- [iamkeeler/FoldFX](https://github.com/iamkeeler/FoldFX): overlay plus compositor blur, no accessibility service.
- [CaydenPierce/unfold-apk v0.2](https://github.com/CaydenPierce/unfold-apk/releases/tag/v0.2): Shizuku plus wallpaper angle, with a step and gyro fallback.

Sensor research:
- [CDGDG/duo-fold-effect](https://github.com/CDGDG/duo-fold-effect): public sensor 0/90/180; Samsung sensor 65686 behind `SSENSOR`.
- [TheSigaro/fold-lid-shim](https://github.com/TheSigaro/fold-lid-shim): Fold 7; `SSENSOR` closed even to the shell; device-state requests from an app through the hidden `DeviceStateManager` API from a transparent foreground activity, no root or Shizuku. On the Fold 7 (SM-F966B, Android 16) an app may request only `CLOSED` (rear display); `OPENED` is refused with a SecurityException, even though every state is listed as `app_accessible=true`. That holds for the API, but the `cmd device_state` shell command works from apps (see "No-setup Early wake and
Liquid glass").
- [mentoster/flip7-angle-lab](https://github.com/mentoster/flip7-angle-lab): estimating the angle from public sensors with ML (Flip 7).
- [andrew-malitchuk/axiom-sdk](https://github.com/andrew-malitchuk/axiom-sdk): public hinge sensor as a Kotlin Flow.

Press:
- [Android Headlines on Duo Fold Live](https://www.androidheadlines.com/2026/09/galaxy-z-fold-8-iphone-duo-opening-animation.html)
- [TechRadar](https://www.techradar.com/phones/samsung-galaxy-phones/that-was-quick-someone-already-got-the-iphone-duos-clever-animation-working-on-a-samsung-galaxy-z-fold-8)
- [BusinessToday](https://www.businesstoday.in/technology/news/story/iphone-duo-vs-galaxy-z-fold-8-user-recreates-apples-unfolding-animation-on-samsung-foldable-554758-2026-09-11)


## Lab results on the Fold 8 (2026-12-11)

One recording on an SM-F971U1 (Android 17, SDK 37) with Foldate 0.4.0-lab: 15 open-and-close cycles (slow, normal,
paused halfway, stopped at 90°, flat on a table, from a sleeping cover screen), lined up with the system's own
`lid_angle_fusion` log over USB as the reference.

**What a plain app can see**

- Screen states, through `getSystemService("device_state")` and plain reflection (no hidden-API bypass needed): all
  six states, including TENT. Callbacks arrive a median 5 ms (max 8 ms) after the system commits. TENT comes at the
  very start of an unfold (about 10°), OPENED at about 92°, CLOSED at about 5°. A fold sends nothing until CLOSED.
- The public hinge sensor (`android.sensor.hinge_angle`, wake-up): only 0, 90 and 180, and late. Opening, 90 arrives
  at 37–93° (median about 60°) and 180 at 168–176°. Folding, 90 arrives at 107–146° (median about 120°) and 0 at
  3–20°.
- Samsung's own sensors (`folding_angle`, `lid_angle_fusion`, the second accelerometer and gyro in the other half,
  the Hall sensor) refuse plain apps.

**Asking for the inner screen** (Lab > Ask now, OPENED, from the cover screen with Foldate on top): refused with
`SecurityException: Permission required to request device state ... Neither user ... nor current process has
android.permission.CONTROL_DEVICE_STATE`. The shell command route does work from a normal app, though: see "No-setup
Early wake and Liquid glass" below.

**Estimating the angle**

| Method | Median error | Notes |
|---|---|---|
| Magnetometer (uncalibrated), earth's field removed per cycle | 14° below 90°, 41° above | Direction right on only 53% of steps |
| Gyro in the main half | – | Sees 2–102% of the hinge's movement, depending on which half the hand moves |
| Checkpoints, paced (shipped in no-setup mode) | 9° unfolding, 9° folding | Runs ahead when the hand pauses partway; 90th percentile 66° / 53° |

The paced method: after TENT, the time to OPENED gives the opening speed (80° over that time); the angle moves on
from 92° at that speed, holds at 172° until the sensor reports 180, and a fold (the sensor's 90 while open) moves
down from 125° at the speed of the last unfold. In this recording a user's fold speed tracked their unfold speed
closely, which took the fold error from 35° (fixed speed) to 9°. See `HingeTracker`.

## First beta test on the Fold 8 (2026-12-12)

The owner saw no animation with or without Shizuku on 0.4.0-lab. What the phone's log showed, and what changed:

- **Shizuku on:** TENT and OPENED arrived, but Foldate never attached its animation window. R8 had shrunk
  `ShellService` (the class Shizuku starts by name in its own process) to an empty class, so the helper never
  answered. Fixed with a keep rule; the release APK now keeps its constructor and methods.
- **No setup:** the animation windows did attach, but the reveal ran over 18–90° while the inner screen only came on
  at about 94–105° (from the cover screen, plus the 240 ms hold), so it jumped straight to fully revealed. When the
  inner screen comes on past the end of the reveal range, the reveal now runs from that angle over the next 50° (and
  at least 450 ms). Replaying the owner's hinge log through the public sensor model: every unfold from the cover
  screen is partly revealed for about 430 ms and done 0.8 s after the switch.
- **Opening from sleep:** One UI commits OPENED at about 5°, not 92°. The tracker treated it as 92° and paced to
  172°, so the sensor's opening 90 then looked like a fold. It now starts such an opening low, paces it by the time
  to the sensor's 90, and reads each sensor value by the one before it (90 after 180 is a fold, 90 after 0 an
  opening; the first reading after registering is only a position).
- Slow no-setup unfolds that sit in TENT get 10 s instead of 2.5 s before Foldate gives up on the switch.

## No-setup Early wake and Liquid glass (2026-12-12)

**Feedback:** without Shizuku the animation was too slow to enjoy. The owner's log showed why: in no-setup mode the
inner screen came on when One UI committed OPENED, at 93–98°, 0.9–2.35 s into the opening, and the reveal finished
0.6–0.8 s after that. With Shizuku, Early wake had the inner screen on about 150 ms after TENT.

**Any app can switch screens with the shell command.** The Lab's earlier test asked through
`DeviceStateManager.requestState`, which needs `CONTROL_DEVICE_STATE` unless the app is on top and the state is
app-requestable, so it was refused. But `DeviceStateManagerService` also takes shell commands (`cmd device_state`),
and in AOSP its `onShellCommand` checks neither the caller's uid nor a permission. `DeviceStateManagerShellCommand`
then clears the calling identity and makes the request from system_server itself. So `cmd device_state state <id>`
works from a normal app. Two open-source projects rely on this on Samsung foldables:
[Gustash/Re-Flex](https://github.com/Gustash/Re-Flex) (which lists the Z Fold 8) and
[eiyooooo/Fold_Switcher](https://github.com/eiyooooo/Fold_Switcher) ("user mode", out of the box on most devices).
Both run `cmd device_state state N` from the app's own process. Facts only, no code taken.

What Foldate does with it (`StateSwitch`, `StandardLink`):
- It sends the shell command straight to the `device_state` service over Binder (the same transaction `cmd`
  makes), which takes a few ms. Running `/system/bin/cmd` is the fallback. A probe (`print-state`) at start picks
  the route or turns Early wake off.
- The request belongs to system_server, so it outlives Foldate. Foldate writes "I made a request" to storage
  before asking, resets at start if that's set (after a crash), and only ever resets its own request, never
  another app's. The phone cancels requests when it closes (seen with Shizuku on the Fold 8).
- While Foldate holds OPENED, the committed state stays OPENED, so "One UI caught up" can't come from commits.
  Foldate reads the hinge's own base state (`DeviceStateManagerGlobal.mLastReceivedInfo.baseState`) each frame
  while holding, and lets go as soon as One UI would have switched by itself (OPENED or HALF_OPENED).
- With no exact angle, it never lets go as "fully open" before the estimate reaches 179°.
- From TENT the estimate now moves on at the last opening's pace (up to 50°) instead of waiting for the sensor's
  90, so the animation follows the hand from the first moment.

Checked on the Fold emulator (Android 17): the binder route answers in 4 ms as the app's own uid, `state 1` then
shows `Override Request active: true`, and `state reset` clears it. A replay of the owner's hinge log with Early
wake on: the inner screen comes on 190 ms after TENT on every opening from the cover screen, and the animation
follows the hand for 1.6–2.7 s. Still to confirm on the Fold 8 itself.

**Liquid glass.** Sources read for techniques: Kube's and Prismal's write-ups on liquid glass rendering, Haze's
liquid-glass effect, [Kyant0/AndroidLiquidGlass](https://github.com/Kyant0/AndroidLiquidGlass) and
[bunkaich/Folduo](https://github.com/bunkaich/Folduo) (MIT; an AGSL fold shader over screen captures, with
Shizuku). The common recipe: a signed-distance shape, a height profile across the rim (a squircle bevel), normals
from its slope, refraction by Snell's law with a slightly different index per color, then Fresnel and specular
light. An app's overlay can't read other apps' pixels without screen capture, so Foldate can't bend the image
behind the glass. It uses the system's live blur behind the slabs and carries the look with light: a squircle
bevel lit by Blinn-Phong specular and Fresnel, a light angle that follows the reveal, a glint along the edge, a
slight color split at the rim, a darker band where a lens would bend light away, and a soft glow past each edge.
Speed adds light: the faster the slabs move, the brighter the specular and glint.

**Blur in step with the frame.** Glass panes used to be separate windows that the window manager moved each frame.
On the emulator the panes trailed the edge glow drawn in the main window by about 90 px. Android's public window
blur is built on a hidden `BackgroundBlurDrawable` that a window's `ViewRootImpl` hands out, and the system applies
its blur region in the same frame as the drawing. SystemUI blurs moving panels this way. Foldate now draws each
pane's blur region and glass in its one animation window, so the glass, its light and the blur move together and
no window moves. If a phone doesn't offer it, Foldate falls back to a window per pane.

## Liquid glass as a material (2026-12-12)

**Feedback:** liquid glass should be a switch that works with every animation (changing the tint, not the motion),
animations should be customizable down to fully custom ones, and the glass didn't look good.

**What high-quality liquid glass is made of.** Sources:
[Apple, Meet Liquid Glass (WWDC25)](https://developer.apple.com/videos/play/wwdc2025/219/),
[Kube, Liquid Glass in the browser](https://kube.io/blog/liquid-glass-css-svg/),
[Kyant0/AndroidLiquidGlass](https://github.com/Kyant0/AndroidLiquidGlass) (its AGSL shaders, read for technique
and values only) and [1ar.io, How Liquid Glass works](https://1ar.io/updates/how-liquid-glass-works).
- Lensing is the defining property: a convex edge bends the content behind it. Kube models the rim as a squircle
  profile, `y = (1 - (1 - x)^4)^(1/4)`, and bends light by Snell's law (n = 1.5); Kyant displaces by a circle map
  of the depth into the rim.
- Light is thin and crisp. Kyant's default highlight is a 0.5 dp white line at half opacity, added on top, angled
  at 45°; Kube's rim light depends on the angle between the edge's normal and a fixed light, at 20–50% opacity.
- The body is barely tinted: Kyant's bars use about 40% of near-white (light) or near-black (dark) over a small
  blur, plus a saturation boost. Apple's Clear glass needs a dimming layer; Regular adapts.
- Glass materializes and dematerializes by its lensing and light, not by fading; highlights travel round the
  shape as it moves; bigger glass looks thicker, with deeper shadows.

**What Foldate can do.** An overlay can't read the app behind it, so there's no true lensing or saturation boost.
What it can do: the system's blur behind exact shapes, and light and shade drawn over it. So the glass sells
itself with a light tint, a crisp rim brightest toward the light, a fainter bounced line inside, a sheen and a
brighter bevel near the edge, and a hairline of shade plus a soft shadow just outside. The hairline matters: over
a light app, white light alone disappears, and the shade is what draws the edge. The light angle moves with the
reveal, and speed adds light.

**One geometry for every animation** (`Reveal`). Each animation, built-in or custom, is described at each moment as
rounded rectangles (pieces) or the screen minus one rounded rectangle (an opening, such as Iris's circle or
Stretch's pill). From that one description come both the blur regions and the shader's input, so glass works with
all of them, and glass changes only the material. Openings are blurred around in strips (concave corners cut into
strips that stay outside the curve), about 150 regions at most; soft circles get three rings of increasing blur.
Pieces run on past the screen wherever they shouldn't show an edge, so every edge the shader sees is a real one.
On the emulator, a frame with 152 regions composed without trouble; the Fold 8 is still to be checked.

**Blur was a frame late, or missing.** Reading AOSP's `BackgroundBlurDrawable`: the radius and corners of every
region are copied in a pre-draw listener, and only the positions come from the drawing itself. Foldate set radius
and corners inside `onDraw`, after that copy, so each frame went out with the previous frame's regions, and a
held frame never got its blur. Its probe drawable also stayed registered. Now the regions are set up before the
frame and only drawn in `onDraw`, and unused regions get radius 0, which takes them off the list. On the emulator a
held frame now shows its blur (SurfaceFlinger lists the expected regions).

**One UI doesn't blur other apps' windows for apps.** On the owner's Fold 8 (December 12, 2026),
`ro.surface_flinger.supports_background_blur` is 0 (and `ro.launcher.blur.appLaunch` is 0), so Android's
cross-window blur ([Window blurs](https://source.android.com/docs/core/display/window-blurs)) is off and
`WindowManager.isCrossWindowBlurEnabled` is false. This matches a
[Samsung developer forum thread](https://forum.developer.samsung.com/t/why-does-oneui-not-support-crosswindowblur/34386).
One UI still blurs its own layers (SurfaceFlinger lists `LockscreenShortcutBlur` from SystemUI) through Samsung's
own API, which isn't part of Android. The in-app preview blurs only when the phone will, so it never promises a
look the phone can't draw.

## One UI's own blur, and glass like water (2026-12-12)

**Samsung's blur works from an app.** One UI's `android.view.SemBlurInfo` and `View.semSetBlurInfo` are hidden
APIs, reachable once exempted from Android's hidden-API checks (the same way
[igorcv88/OneUILiquidGlass](https://github.com/igorcv88/OneUILiquidGlass) and
[EnesCevikdogan/OneGlassBoard](https://github.com/EnesCevikdogan/OneGlassBoard) use them; facts only, no code
taken). On the owner's Fold 8 (One UI 9.0, SDK 37) the builder takes a mode (window, captured window or canvas),
and the window mode blurs what's behind a view, with a radius, background color and corner radius. Foldate gives
each blurred region of the glass its own transparent child view in the overlay window, placed and sized every frame;
live unfolds on the phone log "glass blur: One UI's blur". It follows battery saver and Reduce transparency, as
Android's own blur does, and falls back to tint when they're on. The Lab tab has a button to try each blur.

**Glass, not frosted panels.** The first glass looked like blur with a bright outline. Apple's glass
([WWDC25 219](https://developer.apple.com/videos/play/wwdc2025/219/); [Kube](https://kube.io/blog/liquid-glass-css-svg/);
[1ar.io](https://1ar.io/updates/how-liquid-glass-works)) is clear in the middle and does its work at the edges, where
thick glass bends the light. So now:
- The body barely blurs by default. **Frost** is a slider (blur grows with its square and a bit, so the clear end
  has room), replacing Clear, Regular and Frosted, which carry over as 0.08, 0.3 and 1.
- Along each edge that shows on screen, two strips of stronger blur sit beside the body (not over it: overlapping
  regions have no promised order), so the image smears where the bezel would bend it.
- The shader lights the edges from a point light that swings round as the phone opens: a bright rim, a hot spot
  facing the light, a fainter inner line, a crest along the bevel, haze rising toward the rim, a thin line of shade
  inside it, and a faint cool/warm fringe at the rim. With a **Colorless** edge the light is white; with a colored
  edge it's tinted half way.
- Unfolding now defaults to glass Doors with a colorless edge.

## Both screens lit (2026-12-21)

Goal: the cover and inner screens both stay lit from the start of an opening or fold until the phone is completely
open or shut.

**What the Fold 8 offers** (SM-F971U1, One UI 9.0, SDK 37; `cmd device_state print-states`, `dumpsys display`):

| State | Main display (0) | Second display (1) |
|---|---|---|
| `CLOSED` 0, `TENT` 1 | cover | inner, off |
| `HALF_OPENED` 2, `OPENED` 3 | inner | cover, off |
| `CONCURRENT_INNER_DEFAULT` 4 | inner | cover, **on** |
| `CONCURRENT_OUTER_DEFAULT` 5 | cover | inner, **on** |

The second display is lit but empty, not a mirror: nothing shows there unless something draws on it. State 4 is
marked `cancel_when_requester_not_on_top`; asked for over adb it held for the 0.8 s tested, and Foldate falls back if
it's taken away. The ids differ by model, so they're read by name.

**Switches, timed from the phone's log** with the phone lying closed (one run each; the log's own power events, not
light measured from the panels):

| Switch | What went off | Notes |
|---|---|---|
| 0 → 5 | nothing | the inner panel is on about 0.02 s after the commit, plus about 0.15 s to power up |
| 3 → 4 | nothing | the cover panel comes on the same way; the inner screen doesn't blink |
| 4 → 3 | the cover only | the inner screen doesn't blink |
| 5 ↔ 4 | **both** | both panels go dark, main screen back about 0.35 s after asking |
| 0 → 3 | the cover | about 0.3 s, as with Early wake today |

So the main screen can't change panels without both going dark for a moment. Opening asks for state 4 in place of
`OPENED`, and a fold asks for it at the first sample below flat.

**First real test (2026-12-21, no-setup mode, 5 openings and 5 folds, all with both screens lit):** an app overlay does
draw on display 1.

| End of the movement | What went off | How long |
|---|---|---|
| Opening starts, 0 → 1 → 4 | both, then the cover, then the inner | inner back 0.33-0.5 s after asking |
| Fully open, 4 → 3 | the cover only | the inner screen doesn't blink |
| Shut, 4 → 0 | **both** | cover back 0.35-0.44 s after `CLOSED` |

The owner saw the last one as the screen going black for a second after shutting, and found the plain wallpaper wash too
little to look at. No trouble with locking.

**Second real test (no-setup mode, 4 openings and 4 folds): handing over from state 4.** The dark moment can't be
removed, but it can be moved, and 5 → 0 leaves the main screen on. So a fold went 3 → 4 → 5 → 0, asking for state 5 at
60°, or without the exact angle at the public sensor's 0. That was too late, and lighting the cover screen first made it
worse to look at: it was lit, went off for the move, and came back with the app.

| Fold | Asked for 5 | Cover screen back |
|---|---|---|
| 1 | 540 ms before `CLOSED` | 0.42 s after asking, before the shut |
| 2 | 350 ms before `CLOSED` | 0.60 s after asking, 0.24 s after the shut |
| 3, 4 | never (12° came 45 and 199 ms before `CLOSED`) | 0.37 and 0.49 s after the shut |

The owner: "the screen should not shut again before starting again with the app".

**Straight from the inner screen (3 → 5).** Timed once with the phone lying shut: the inner screen went off, and the
cover screen was on, with the app drawn, 0.2 s after asking. It was dark until then, so it comes on once. A fold now
asks for nothing until the handover: the inner screen fades to black, the main screen moves, and the app clears on the
cover screen within about 0.3 s. `CLOSED` then only turns the inner panel off. The price is that the cover screen shows
nothing during the first part of a fold. "Once shut" keeps the old way: the chosen look during the fold, and a dark
moment after it.

**Third real test (not recorded): better, but the cover screen could still be dark after a full fold.** The move takes
longer in a real fold than with the phone lying shut: 0.41 and 0.58 s in the second test, because the system waits for
the app to redraw at its new size. This build waits up to 0.5 s before asking, and for the motion sensors to agree.

**Fourth real test (not recorded): moving right away was worse, and is undone.** It asked for state 5 as soon as the fold
was noticed (the public sensor's 90) and ran the animation over the app on the cover screen until the shut. The owner:
"it just got worse". Asked what: folding the phone just a little already turned the inner screen off. Two bugs
came up while rehearsing it, fixed since: a fold within 2.5 s of a locked opening went unnoticed, and an estimate that drops
back during an opening could look like a fold.

**So a handover needs proof that the phone has closed, and a quick fold hands over sooner.** The sensors now say how far the
phone has moved, not only whether it's moving: the gyroscope's turn added up since the fold was noticed, and the net change in the
magnetic field. Without the exact angle, nothing is handed over, and the inner screen never goes fully dark, until the turn
reaches 20° or the field has changed by 40 µT more than turning in the earth's own field (65 µT) explains. With that
proof the wait is 0.12-0.35 s (it was 0.15-0.5 s), and 0.06 s for a quick fold: 12° turned already, and at the present speed another
34° within 0.25 s. In simulated folds of 0.6-2.8 s, with the half that has the sensors making 5-100% of the movement, the
app moves 0.14-0.76 s after the fold is noticed and 0.27-2.3 s before the shut, and at least 0.6 s before it in every fold of 1.3 s or
more. The move itself takes 0.41-0.58 s, so only the very quickest folds can still end with a dark moment. Folds that
stop at 120°, 115° or 110° never turn the inner screen off. **Used on the owner's Fold 8 on December 21, 2026, and it felt right, but wasn't measured there;** the limits are
first guesses. The activity report on the phone now says when and why each fold handed over, and how long before the shut.

**The always-on cover screen** rests in state 4 while the phone is open: the main screen stays on the inner panel and an
overlay draws on display 1. 3 → 4 and 4 → 3 don't blink the inner screen, so coming and going shows only on the cover. Before
a fold's handover it fades out. If One UI takes the state away it waits 20 s before asking again, doubling up to 10 minutes.
It stands aside while any camera is in use, in battery saver, when the phone is hot, and while it's locked. Still to find
out on the phone: whether One UI lets state 4 last for hours, and what it costs in battery.

**When, without the exact angle.** One UI's drop to `TENT` below 80° never reaches apps (its state stays `OPENED`), and
the paced estimate runs on when the hand stops, which would take the app away in Flex mode. So "Half-way" uses three
signals together: the public sensor's 90 (at 107-146°) starts the fold, the handover comes when the estimate reaches 90°
or 0.35 s later at the latest, and the phone has to have closed some way (above) and be moving at that moment. Moving means the gyroscope reads 0.25
rad/s or more, or the magnetometer changes by 45 µT/s or more (the other half's magnets going past, for a hand that
holds this half still). These limits are first guesses. Still for 0.45 s: the fold is treated as stopped, the picture
clears and nothing is asked for until the sensor's 0. Handed over and then still for 0.8 s without shutting: the inner
screen comes back. The sensors are on only during a fold. In the second test `CLOSED` came 1.1-2.1 s after 90°.

Resetting from 3 to 0 put the phone to sleep (`device_folded`) although `fold_lock_behavior_setting` read
`stay_awake_on_fold_key`; 5 to 0 and 4 to 0 didn't.

**While folding, One UI's policy says `TENT` below 80° but never commits it,** so the inner screen stays the main one
until the lid switch. Letting go of a request there may or may not follow the policy, so a rest below 80° asks for
`OPENED` instead of letting go.

**Letting go:** fully open (165°, after a 0.18 s fade), shut, a rest (only the cover goes dark), screen off, no
answer in 0.4 s, taken away by One UI, nothing to draw with, and the 4 s watchdog. It isn't tried in battery saver,
when the phone is hot, or while it's locked. Replaying the recorded folds, it lit both screens 39 times and let go
every time by reaching fully open or shut.

**What the cover shows** is a setting. The one closest to the iPhone Duo is a picture of the app, sharp where an opening
starts, then blurring and growing out of the hinge. It's one `AccessibilityService.takeScreenshot` per opening (and
per fold with "Once shut"), only with that look chosen. The other looks (a glow, a color, dark) need no picture.

**How the iPhone Duo does it.** Apple says only that its display engine drives both displays at once and that they share an
aspect ratio, so content scales in proportion ([Apple](https://apple.com/newsroom/2026/09/apple-unveils-iphone-duo/)).
In Apple's simulator the system covers the change with a blurred snapshot of the app
([FoldHunt](https://foldhunt.com/guides/iphone-duo-animation/)). A Fold 8 recreation is two screenshots with a blur, set
by the hinge angle ([9to5Google](https://9to5google.com/2026/09/10/iphone-duo-unfold-animation-recreated-for-galaxy-z-fold-8/)).
No source gives angles or timings.
