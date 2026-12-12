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

**Keeping the inner panel always on** is technically possible through concurrent-display states, but it costs battery all day and fights One UI. Early wake gets nearly all of the benefit, so Foldate won't offer always-on.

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
- [TheSigaro/fold-lid-shim](https://github.com/TheSigaro/fold-lid-shim): Fold 7; `SSENSOR` closed even to the shell; device-state requests from an app through the hidden `DeviceStateManager` API from a transparent foreground activity, no root or Shizuku. On the Fold 7 (SM-F966B, Android 16) an app may request only `CLOSED` (rear display); `OPENED` is refused with a SecurityException, even though every state is listed as `app_accessible=true`. So Early wake from a plain app is very likely blocked on the Fold 8 too (to confirm on the owner's phone).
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
android.permission.CONTROL_DEVICE_STATE`. Early wake needs shell access (Shizuku or the bridge).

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
