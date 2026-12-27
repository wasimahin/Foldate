# Foldate: product and build plan

**Status:** v0.4, December 11, 2026 (fold and unfold animation, glass styles, rotation hold and faster Early wake in app version 0.3.0, after the first live test of 0.2.0)
**Devices:** Samsung Galaxy Z Fold 8 and Galaxy Z Fold 8 Ultra, on One UI 9 (Android 17, API 37)
**Platform:** Android, Kotlin, Jetpack Compose
**Working package id:** `app.foldate` (placeholder; settle it before the first Play upload)

Research behind this plan: [research/hinge-and-motion.md](research/hinge-and-motion.md), [research/widgets.md](research/widgets.md), [research/sound.md](research/sound.md) and the Phase 0 notes in this folder.

**Update, December 22, 2026:** Shizuku was removed after 0.5.0-beta.5.1, and with it Power mode. Everything Foldate does
now works without it; the parts of this plan that mention Shizuku or Power mode are kept as history.

---

## 1. Summary

Foldate fixes the software rough edges of Samsung's 2026 foldables. It does that through the few levers Android gives a third-party app, plus an optional **Power mode** that uses shell-level access (Shizuku, or self-paired Wireless debugging) for the fixes Samsung's own settings won't make.

It has four parts, built in this order:

| Part | Problem it solves | Feasibility | Ship tier |
|---|---|---|---|
| **Fit** | Apps that are boxed in (letterboxed) or look wrong on the inner screen | High. A predictions-only tab was built, then removed from the app in December 2026: testers didn't use it. It returns only if it can fix apps, not just guess | Standard, plus Power mode |
| **Split** | Multitasking that works with every app | Medium; mostly guidance and shortcuts | Standard |
| **Flow** | Lag and abruptness when folding or unfolding | Medium. Power mode's Early wake cuts the lag (inner screen lights at about 30° instead of 122°); the motion layer hides what's left | Standard, plus Power mode |
| **Split: Side Home** | A home screen for one half of a split: pick an app there and it opens in that half | Built (December 2026). In 0.5.0-beta.1 the Quick Settings tile became the one way in, after the owner found the swipe handles too complex to start; tile emulator-tested over one app, in a split and on the home screen. In 0.5.0-beta.2 a split gives both halves Side Home, and the restricted-settings setup is guided. In 0.5.0-beta.3 the bars under each half of a split came back (owner's request), on by default, with a switch. In 0.5.0-beta.7: widgets in Side Home and on the cover screen, from other apps and the first ten of Foldate's own ([plan](research/widgets.md)) | With Foldate's accessibility service (one setup step): the Side Home tile beside any app, or Duo Home from the home screen. Pairs with no setup |
| **Cover** | A second screen that's dark while the phone is open | Built in 0.5.0-beta.6 (animations, clocks). In 0.5.0-beta.7: widgets, Music modes that move to what the phone plays ([research](research/sound.md)), and a menu with a page for each part. In 0.5.0-beta.8 Flow, Split and About got the same menu | Standard. Music modes need the Microphone permission, asked for only when turned on |

Guiding rule: **never promise what an app can't do.** Hardware limits and Samsung's own gesture handling stay out of reach. Display power is reachable only in Power mode, and only briefly (Early wake). Where a fix really belongs to Samsung, Foldate gathers the evidence (measurements, demos) and helps pitch it.

---

## 2. Decisions made so far

| Decision | Choice | Why |
|---|---|---|
| Name | Foldate | Owner's choice |
| Devices | Galaxy Z Fold 8 **and** Fold 8 Ultra | Owner's choice. Behaviour differs by model (section 4). |
| Picks to solve | 4:3 app fit, multitasking for every app, fold/unfold lag, one-side swipe home | Owner's choice from the research |
| Lag approach | Animate every gap (motion layer), plus Early wake in Power mode | Owner's ideas, revised after the hinge research (section 6.3) |
| First release | Fit, with no special access | Highest demand and highest feasibility; can go on the Play Store |
| Power mode backend | Shizuku first, built-in self-pairing later and optional | Smaller security surface; Shizuku is already known to power users |
| Project shape | One `:app` module, split into modules when Power mode grows | Fastest start |
| minSdk / targetSdk | 34 / 37 | 34 allows emulators and older test devices; 37 matches the devices |

---

## 3. Research summary

The full evidence and links are in the two research pages above.

- **4:3 fit.** On the Fold 8's wide inner screen, apps that lock to portrait, declare a fixed shape or refuse resizing get black bars. Android 16 started ignoring those requests on screens at least 600dp across, but only for apps targeting API 36, and they could opt out. **Android 17 removes the opt-out for apps targeting API 37**. Games are exempt. Google Play has required API 36 targets since August 31, 2026, and an API 37 deadline will probably follow around August 2027. Samsung's App aspect ratios menu doesn't offer a fix for some of the worst offenders, and apps can block the user menu. The open-source **Aspectly** app shows that per-app `am compat` overrides work on a Fold 8 (Android 17, SM-F971U) through self-paired ADB, with caveats (section 7).
- **Multitasking.** Forcing apps into split screen is already possible: Settings > Advanced features > Labs > Multi window for all apps. What remains is apps that lay out badly or restart when resized, which only their developers can fix. One UI 9 adds a three-app split: three columns on the Fold 8, one large panel plus two stacked on the Ultra.
- **Lag.** Unfolding is a relay: hinge threshold, display state switch, inner panel power-on, a configuration change to every window (many apps restart), then the first frame and animation. AOSP deliberately pauses rotation during an unfold. A Fold 8 owner recreated the iPhone Duo's hinge-driven unfold using the hinge sensor, AGSL shaders and the Presentation API, but running it system-wide needed root or Shizuku. **Folduo**, an experimental app for the Fold 7, drew a frosted-glass hinge-driven transition between screens and needed Shizuku. **New (December 2026):** a dozen open-source Fold 8 projects show where the lag comes from, and how to read the hinge and wake the inner screen early through Shizuku. Details in section 6.3 and [docs/research/hinge-and-motion.md](docs/research/hinge-and-motion.md).
- **Side Home.** Three iPhone Duo guides don't document a one-side swipe-home gesture. Either way the Fold 8 lacks it: swiping up sends the whole split home. Android doesn't let apps opt out of the bottom-edge home gesture, so a third-party version needs its own trigger.

---

## 4. Supported devices and model differences

| | Galaxy Z Fold 8 (wide) | Galaxy Z Fold 8 Ultra (tall) |
|---|---|---|
| Inner screen | 7.6 in, about 4:3, landscape-first. 2448 × 1848 (932 × 704 dp), measured | 8 in, taller. Exact pixels TBD in Phase 0 |
| Cover screen | Wide. 1248 × 1972 (475 × 751 dp), measured | 6.5 in. Pixels TBD |
| Hinge | Doesn't hold mid-angles; **no Flex Mode** | Holds angles; Flex Mode |
| Three-app split | Three vertical columns | One large panel plus two stacked |
| Letterboxing risk | **High**: portrait-locked apps are boxed on a landscape-first screen | Lower: portrait-locked apps fit a tall screen better |
| Known model codes | SM-F971x (SM-F971U1 measured; SM-F971U verified by Aspectly, Duo Fold Live and Duos) | SM-F976x, named by Duo Fold Live and ZFoldDuo; unverified |
| Public hinge sensor | Reports 0°, 90°, 180° only (measured). Samsung's fine angle sensors are present but refuse apps | Reports resolution 90° |

### How Foldate identifies the device
1. Check `Build.MANUFACTURER == "samsung"` and look `Build.MODEL` up in a model table. Fill in the table during Phase 0 and from crowd reports.
2. Fall back on geometry when the model is unknown. Once the phone has been seen unfolded, record the inner screen's natural orientation and size. Landscape-first means `WIDE` (Fold 8); portrait-first means `TALL` (Ultra).
3. Persist the last-seen inner-screen geometry so predictions also work while the phone is folded.
4. On any other device, show a "Built for Galaxy Z Fold 8 and Fold 8 Ultra" banner and keep the read-only features running.

Every crowd report is keyed by **model family** (`FOLD8`, `FOLD8_ULTRA`) because the same app can look fine on one and boxed on the other.

---

## 5. Goals, non-goals, success measures

**Goals**
- Make every app on the inner screen either fill it properly or come with a known best setting, reachable in one or two taps.
- Make split screen more predictable: know which apps work, open the usual pairs fast.
- Make folding and unfolding feel quicker, and prove it with measurements.
- Prototype Side Home well enough to judge it, and to pitch it.

**Non-goals**
- Hardware issues: camera, dust rating, crease, battery capacity.
- Replacing Samsung's launcher or System UI.
- Root-only features.
- Selling or sharing user data.

**Success measures**
- Fit predictions match what actually happens for at least 85% of the 200 most-installed apps on each model.
- Crash-free sessions at least 99.5%.
- At least 30% of active users submit one or more fit reports in the first month after crowd reports launch.
- Flow: claim a speed-up only if the latency meter shows at least 100 ms improvement on the median, measured on both models.

---

## 6. Feature specs

### 6.1 Fit: apps that fit the inner screen

**User stories**
- As an owner, I see which of my apps will be boxed in on the inner screen before I open them.
- As an owner, I fix an app in one or two taps, with clear steps.
- As an owner, I can tell other owners what setting works best for an app, and see what they found.
- As a Power-mode user, I can apply an override Samsung's menu won't offer, and undo it.

**How the prediction works (implemented in `FitRules.kt`)**

Inputs per app, all read through public APIs:
- `ApplicationInfo.targetSdkVersion`
- `ApplicationInfo.category == CATEGORY_GAME`. Games are exempt from Android 17's forced resizing.
- The manifest property `android.window.PROPERTY_COMPAT_ALLOW_RESTRICTED_RESIZABILITY`, the Android 16 opt-out, read with `PackageManager.getProperty()` at app and launcher-activity level
- `android.window.PROPERTY_COMPAT_ALLOW_USER_ASPECT_RATIO_OVERRIDE`. If `false`, Samsung's user menu won't help.
- The launcher activity's `screenOrientation`: portrait-locked, landscape-locked or free

Device inputs: OS SDK level, inner-screen shape (`WIDE` or `TALL`).

Verdicts:

| Verdict | When | Shown as |
|---|---|---|
| `FILLS` | targetSdk ≥ 37 on Android 17, or targetSdk 36 with no opt-out (not a game) | Fills the screen |
| `LIKELY_BOXED` | Restrictions honoured (targetSdk ≤ 35, or opted out) **and** orientation-locked against the inner screen's shape | Likely boxed in |
| `PROBABLY_FILLS` | Restrictions honoured, but no orientation lock and targetSdk ≥ 24 (`resizeableActivity` defaults to true). Most well-built apps land here, e.g. Chrome on API 34. | Probably fine |
| `MAY_BE_BOXED` | Restrictions honoured, and either the lock suits only one way of holding the phone, or targetSdk < 24 (not resizable by default). Resizability itself isn't readable through public APIs. | Check it |
| `GAME` | Game category: allowed to keep its fixed shape | Game, may keep bars |

Crowd and personal reports **always override** the prediction once they exist.

**Fix routes**
1. **Settings route (standard):** open the app's info page with `Settings.ACTION_APPLICATION_DETAILS_SETTINGS`, and show the step "App aspect ratios > Full screen" with a short illustration. Phase 0 checks whether Settings exposes a direct intent to the aspect-ratio page.
2. **Power-mode route:** apply `am compat enable OVERRIDE_ANY_ORIENTATION_TO_USER <pkg>`. That's the same change Samsung's "Full screen" option uses. The Duos launcher confirms on a Fold 8 that the shell may set it, that it restarts the app, and that it persists across reboots. Undo with `am compat reset`. Phase 0 still checks persistence, because Aspectly saw Samsung reset other overrides at boot.
3. **Report:** after opening the app, ask "How did it look?" (Fills well / Boxed in / Stretched or broken), plus which setting worked.

**Crowd reports (Phase 1b)**
- Record: package, app versionCode, model family, One UI build, observed result, best setting, timestamp. No account, no device ids, no app list upload. Only the package being reported is sent.
- Backend: Supabase or Firebase with anonymous auth, per-install rate limits, and aggregation by (package, model family, major app version).
- Bootstrap: test the 200 most-installed apps yourself on both models before launch.

**Edge cases**
- The phone is folded during a scan: use the persisted inner geometry, or model-table defaults.
- Work-profile apps: list them separately. You can open their settings but can't override them in Power mode.
- An app updates: predictions re-run on package-replaced broadcasts. Reports for older major versions are faded.
- An app blocks the user override: say so plainly, and offer Power mode or "ask the developer" (prefilled email with what to change).

**Done when**
- All launchable apps are listed with a verdict and a plain-English reason in under 2 s on the device (icons can load progressively).
- One tap opens the right settings page for any listed app.
- Predictions are checked against at least 50 real apps on each model, with mismatches logged to improve the rules.

### 6.2 Split: multitasking that works with every app

**User stories**
- I know whether "Multi window for all apps" is on, and how to turn it on.
- I see which apps work well in split, from crowd ratings.
- I open my usual app pair with one tap, or automatically when I unfold.

**Features**
1. **Labs check:** detect the "Multi window for all apps" switch (Phase 0 finds its settings key) and deep-link to Labs.
2. **"Works in split" ratings:** a per-app crowd rating (Great / Usable / Breaks), per model.
3. **Pair shortcuts:** pinned home-screen shortcuts (`ShortcutManager.requestPinShortcut`) open a trampoline activity that builds the split:
   - The trampoline starts app A with `FLAG_ACTIVITY_NEW_TASK | FLAG_ACTIVITY_LAUNCH_ADJACENT`. Since Android 12L this lets a full-screen activity enter split screen with A beside it.
   - The trampoline then starts app B normally, so it lands on the trampoline's own side, and finishes.
   - Phase 0 checks this sequence on One UI 9; Samsung may handle it differently.
4. **Posture pairs:** on unfold, open the pair chosen for that posture. This needs a background activity start. Apps granted "Display over other apps" are exempt from that block, but Android 15 tightened the rule so a visible overlay window may be required. Spike it in Phase 0.

**Out of reach:** One UI's three-app split (no public API) and how other apps resize. Say so in the UI.

**Done when** pairs open correctly at least 9 times in 10 on both models, and the Labs check works.

### 6.3 Flow: folding and unfolding feel instant

Full research with sources: [docs/research/hinge-and-motion.md](docs/research/hinge-and-motion.md).

#### Why unfolding feels slow
Measured on a Fold 8 (SM-F971U1) by the open-source Duos launcher:
- **Opening while the cover screen is awake:** One UI notices the opening at 3–13° (it commits the `TENT` device state), but holds the switch until about 92°. Content first appears at a median **122°**.
- **Opening from sleep:** the same panel shows content at about **25°**.

The wait is One UI policy, not hardware. **Confirmed on the owner's Fold 8 (December 10, 2026):** with the cover awake, `TENT` at 4–7° and `OPENED` at 85–92°, 0.4–2.6 s later. With the cover asleep, `OPENED` at the lid switch (3–12°). The shell's `lid_angle_fusion` log gives about 7 angle samples a second in 11° steps (Phase 0 questions 0.12 and 0.13). After the switch, the new panel lights 0.14–0.36 s later, and apps that restart on the configuration change add their own delay.

#### The owner's ideas, assessed (revised after research)
1. **"A smooth animation that triggers very quickly when you fold or unfold"**, and **"make everything animated to hide the delays."** Right idea: motion that starts instantly and finishes when content is ready makes waits invisible. Foldate can't change the animations Samsung's launcher or other apps use, but it can cover every gap it can detect (the motion layer below).
2. **"A performance mode that keeps the inner screen ready all the time."** The always-on version isn't worth it: it costs battery all day and fights One UI. But the earlier verdict that an app can't do this was **wrong for Power mode**. The shell user holds `CONTROL_DEVICE_STATE`, so Foldate can request the `OPENED` state as soon as One UI commits `TENT`. The inner screen then lights at about 25–40° instead of 122°. That's **Early wake**: a real latency cut, not a mask, and the biggest single win available. **Verified on the owner's Fold 8 (December 10, 2026):** the inner screen switched at about 8–22° instead of about 90°, 1.35–2.66 s sooner on slow-to-normal opens, with a clean release and reset.

#### How Foldate knows where the hinge is
| Tier | Source | Quality |
|---|---|---|
| Standard | Public `TYPE_HINGE_ANGLE` | 0°, 90°, 180° only. The "90" arrives a median 477 ms late. Good for "a fold happened". |
| Standard (experimental) | Magnetometer + game rotation vector, calibrated per phone | Estimate with 7–10° error at best; breaks near metal or when the phone turns |
| Power | `TENT` / `CLOSED` commits from `dumpsys device_state` | Exact "opening started / closed" signals. The trigger for Early wake. |
| Power | Sensor HAL log `lid_angle_fusion` (logcat, shell) | True angle in 10–13° steps, about 9 ms behind; smooth it by gliding toward the next step |
| Power (optional) | `FoldInteractive` wallpaper log through `service call wallpaper` | 40 Hz, three decimals, but only with Samsung's stock Folding wallpaper on the Home screen |

Samsung's own fine sensor needs `com.samsung.permission.SSENSOR`, which neither apps nor the shell can get.

#### Components, in build order
1. **Hinge probe (standard, built).** In the Flow tab:
   - Shows what the phone's hinge sensors really report, plus a timeline of hinge and display events with millisecond timestamps.
   - Copies a report.
   - Answers question 0.8 on the phone itself.
2. **Motion layer (standard).** A transparent `TYPE_APPLICATION_OVERLAY` window with compositor blur behind it (`setBlurBehindRadius`) plus scrim and light sweep, drawn on every lit panel. Touches pass through.
   - Hinge moving: Duo-style frost over the moving half, eased between hinge stops and learned timings.
   - Panel handover: a prepared dark or frost layer holds through the blackout, then fades over 250–300 ms once the new screen has content.
   - App redraw after unfold: hold the frost until the app settles (a timed hold, learned per app).
   - Foldate's own launches (Split pairs, Side Home): scale and clip-reveal animations from the tapped button.
   - Engineer around One UI 9: its own frame clock thread (One UI stops background frames after about 4 s), a 1 px anchor window against the process freezer, and Samsung's `SEM_EXTENSION_FLAG2_SKIP_ASYNC_ROTATION` flag so One UI doesn't hide the overlay mid-fold. Verify each in Phase 0.
   - No screenshots and no accessibility service, so it can ship on Play. It can't draw over the lock screen.
3. **Power hinge feed.** A Shizuku user service tails `lid_angle_fusion` and the device-state commits, and delivers samples over Binder. A loopback socket is any-app-readable, so it's for dev builds only. The motion layer then follows the real angle. FoldInteractive is an opt-in extra for people who use that wallpaper.
4. **Early wake (Power).** A pure, unit-tested planner, modelled on Duos's MIT `EarlyLightPlanner`:
   - On `TENT`, wait about 280 ms; if the phone is still opening, request `OPENED`.
   - When folding past 40°, request `CLOSED`.
   - Always release: on arrival, on reversal, on a 700 ms stall, on a 4 s watchdog, and on shutdown. Never re-arm on One UI's re-commit after a release.
   - Reset any leftover request at startup. Recovery for users: `cmd device_state state reset`.
5. **Fold latency meter.** Measures hinge, then display, then app, using the probe's events plus `UsageStatsManager`. Power mode adds the logcat times. Medians per app, and before and after Early wake. The proof card says plainly if there's no gain.
6. **Performance mode (bundle)**
   - Early wake on.
   - Motion layer on.
   - Animation-speed presets that keep motion responsive (0.75× to 1×, never so fast it stops covering gaps), with exact restore (`WRITE_SECURE_SETTINGS` through the shell).
   - Guided settings: **Never sleeping apps**; "Continue apps on cover screen" set to Always and "Lock when folded" off, or folding locks the phone.
   - Proof card from the latency meter.
7. **Full build (sideload only, later).** An accessibility overlay draws above the lock screen and projects a snapshot through an AGSL glass shader, like Duo Open or Duo Fold Live. Screenshots are limited to about one every 333 ms. Play restricts accessibility use, so this never goes in the Play build.
8. **Samsung pitch pack:** export the latency data plus a screen recording, for Samsung Members feedback (section 12).

#### Unfold animation and Early wake (built in 0.2.0, December 11, 2026)
The owner's brief: the animation starts at the first hinge movement, follows the angle, is smooth, looks good and can be customised, and when the hinge stops part-way the animation finishes the job by itself.

What was built (`app/src/main/java/app/foldate/motion/`):
- **One unfold session** drives both parts. On `TENT` with the cover awake, Early wake waits 150 ms and asks for `OPENED`. A full-screen cover goes up on the inner screen the moment it takes over (about 0.25 s after the first movement in replays), then opens with the hinge.
- **Following the hinge.** The angle arrives in 11° steps about 7 times a second, so the session glides ahead at the measured speed (never more than ¾ of a step) and a critically damped spring follows. It never moves backwards while opening and never overshoots. Reveal maps the angle through an ease-out curve to "fully revealed by" 70°, 90° or 120°.
- **Stops part-way.** No new sample for max(the chosen pause, 1.3 × the expected gap) at 25° or more, and the cover finishes on a faster spring and gets out of the way. The inner screen stays (Early wake is held, not released). Below 25° the phone is treated as a peek and goes back to the cover screen.
- **Touch to skip.** While the cover is up it takes touches, and any touch finishes it at once. Android limits an untouchable overlay from another app to 80% opacity, which would let the app show through, so this is also what keeps the cover solid. The window is removed the instant the animation ends.
- **Customisation:** four styles (Doors, Iris, Seam light, Fade), four colours (Black, Graphite, Wallpaper from Material You, Light), three feels (Soft, Balanced, Snappy), three reveal ranges, four rest times (0.2, 0.3, 0.5, 1 s), and Early wake on or off. A live preview in the Flow tab plays the owner's own recorded unfolds, in 11° steps as the phone reports them.
- **Releases** (Early wake): One UI caught up, fully open (150°), closing again (15° reversal), closed, screen off, rested below 25° for 1.3 s, a 4 s watchdog unless held, and shutdown. Never re-armed except by `CLOSED`.
- **Limits:** no drawing over the lock screen (Early wake still works there, the cover doesn't show). `SEM_EXTENSION_FLAG2_SKIP_ASYNC_ROTATION` is applied by reflection when the phone has it (question 0.9 still open).
- **Feed today:** the `bridge` build type gets the hinge log and device-state commands from `tools/bridge/foldate_bridge.py` on a Mac over USB. Shizuku (Phase 3) replaces the Mac. The Play build has no network permission and shows the live card as "coming with Power mode".

Measured in replay tests on the owner's December 10 logs (app/src/test/.../UnfoldSessionTest.kt):

| Open | Inner screen, One UI alone | Inner screen, Foldate | 90% revealed |
|---|---|---|---|
| Open 1 | 2.74 s | 0.25 s | 1.51 s |
| Open 2 | 2.10 s | 0.26 s | 1.76 s |
| Open 3, quick | 0.57 s | 0.25 s | 0.67 s |

Smoothness checks on every replay at 120 Hz: never backwards, biggest step 6.5% of the reveal per frame, biggest change between steps 2.2%. On the Pixel Fold emulator, a replay of the owner's hinge log through the bridge asked for the inner screen 152–167 ms after the first movement, drew the animation over a real app, finished on a rest at 49°, and finished on a touch. Every run ended with "Override Request active: false". The emulator draws at about 30 fps in software, so its frame timings say nothing about the phone.

#### Live test of 0.2.0, and 0.3.0 (December 11, 2026)
**Live test on the owner's Fold 8** through the bridge build, 13 unfolds from the cover screen (log: `docs/data/fold8-live-0.2.0-2026-12-11.log`):
- Asked for the inner screen 150–161 ms after the first movement; the inner screen took over at 4–28°, 238–273 ms after it.
- About 110 fps, with one slow frame (74–108 ms) per unfold, at the panel switch.
- Folds took 0.3–2.3 s. Every run ended with "Override Request active: false".

**The owner's verdict:** "doing a great job, but needs further tuning". The asks, and what 0.3.0 does about each:

| Ask | 0.3.0 |
|---|---|
| Orientation must not change mid-animation, with at least 1 s after it | A 1 px invisible overlay asks for `SCREEN_ORIENTATION_LOCKED` from the start of each animation until 1 s after it (Off, 1, 2 or 3 s). Verified on the emulator: rotated mid-animation, the screen stayed put and turned about 1 s after the animation ended |
| Speed should follow the angle; a short stop should pause it | The glide now eases off between samples (half a step at most, time constant half the expected gap), so the animation slows and stops with the hand. Only a rest of the chosen length (0.5, 1, 1.5 or 2 s; default 1 s) finishes it. Replays: a 0.6 s pause moves it less than 1% |
| More animation options | Nine styles. New: Blur (real cross-window blur that clears), Blur sweep (clears from one side), Frosted doors (two blurred panes part), Curtain and Blinds. Glass styles use one Dialog window per pane with `setBackgroundBlurRadius`, moved per frame; a stronger tint stands in when the phone has blur off |
| Border color picker | Edge color: Match, six presets, None, or Custom with hue, saturation and brightness bars |
| Fold as well as unfold, with its own look | A fold animation: covers the inner screen in step with the hinge from wherever the fold starts, the cover screen takes over already covered and clears after the 0.24 s hold. "Animate folding" and "Same look as unfolding" switches, with its own style, color and edge otherwise. A rest part-way (Flex mode) clears it and keeps the inner screen |
| Turn the inner screen on even faster | Early wake's wait after `TENT` is a setting: Instant (0 ms), Fast (50 ms, default) or Careful (150 ms), sent on its own timer rather than the next frame. Replays: the inner screen at +100, +150 and +250 ms (was about +260 ms measured on the phone) |

Other changes in 0.3.0:
- **Turning back mid-opening** no longer gives the cover screen back while the animation is up: Early wake keeps the request and the fold animation covers the closing, as One UI does once it has switched. With nothing drawn (locked, or folding off) it lets go as before.
- **Near shut,** a pause while folding is not a rest: One UI commits `CLOSED` up to 1.1 s after the last sample (December 10 log), so below 35° it waits 3 s.
- **Clearing** eases in (no kick at the start) and takes about 0.3 s; a touch clears faster.
- **Locked after folding:** overlays can't show on the lock screen, so a fold that locks ends at once.
- Replays (`MotionSessionTest.kt`, 33 tests) include every fold and unfold of the live test, rebuilt with One UI's lines: 14 folds covered the switch fully and cleared on the cover screen, biggest step 6.5% per frame, biggest change of speed 3.4%.

**Done when** the meter produces stable medians (spread under 15% across 20 unfolds) on both models, Early wake shows a measured cut in time-to-content with no stuck screens across 200 folds, and Performance mode reports its effect honestly.

### 6.4 Side Home (one-side swipe home)

**Status, December 13, 2026 (0.5.0-beta.1): tile only.** Testing on the Fold 8 showed the swipe handles worked but were too complex to start, so the owner made the Side Home Quick Settings tile the one way in. The handles (accessibility and Shizuku), the Shizuku split commands, Duo Home's shortcuts and Side Home in pairs are removed; Duo Home stays, from the tile on the home screen. The tile waits for its invisible drag source to show in the window list before pressing, which fixed the first tap after install. Later the same day the owner asked for Side Home in both halves of a split again: the tile now fills every half, each Side Home keeping its app for Back (emulator: 5 of 5 when a split was on screen). On December 14 (0.5.0-beta.3) the owner asked for the bars under each half of a split back: they show only in a two-app split (not over one app), sit above the system's swipe area, pass taps on to the app beneath, and a swipe up places Side Home in that half (emulator: swipe, short swipe, tap pass-through, Back, shade and switch all checked). The paragraph below describes the swipe version that came before.

**Earlier status:** built and moved from Lab into the Split tab, after the research in [research/split-and-side-home.md](research/split-and-side-home.md). With no setup: Duo Home (Side Home in each half) and pairs with Side Home on either side, from the Split tab, Foldate's icon or a pinned icon. With Foldate's accessibility service (one setup step): a handle under each half of any app or split; swiping it up places Side Home in that half, and Side Home offers Back, Full screen and Swap. In a split, Side Home goes in with two see-through stepping stones (or, where those don't land, a drag into System UI's drop zone). Beside a single app it's always the drag: Android 16 ignores "launch adjacent" from anything but an activity ("Launch adjacent ignored due to missing source activity"), and a stepping stone would pair with itself, while System UI's drop zone moves the app over and takes the side you chose. The Side Home Quick Settings tile does the same for the app you were using (the service remembers it, since the shade hides everything under it), or opens Duo Home on the home screen. Full screen and Swap use the divider's own controls. With Shizuku, `am stack list` and `moveToSideStage` run the swipe under a split. The swipe under a split was confirmed on a Fold 8 by the owner on December 13; rows 0.21–0.26 of the Phase 0 results are the remaining checks. The original design notes follow.

**Goal:** in a two-app split, swipe up under one half to turn just that half into a small app grid; pick an app to replace only that half.

**Constraints**
- Apps can't capture or opt out of the bottom-edge home gesture. Foldate needs its own trigger.
- A standard app can't see split bounds without an accessibility service, which draws strict Play review for non-accessibility use. (Foldate ships on GitHub, and now uses one, optional and limited to window positions: see section 5 of the research.)

**Design**
- **Trigger:** two slim handles drawn as an overlay just above the mandatory system-gesture area (use `WindowInsets.getMandatorySystemGestureInsets()`), one per half. On the Ultra in portrait, the halves may be stacked top and bottom; handle both layouts.
- **Split detection:**
  - Power mode: read task bounds from `dumpsys activity`/`dumpsys window`, or hidden task APIs over Shizuku.
  - Standard (demo only): the user turns the handles on from a Quick Settings tile, assuming a 50/50 split.
- **Picker:** a translucent `SideHomeActivity` (a grid of pinned and recent apps) has to land in the chosen half. Within a split, an app launched from one side normally opens on that same side. So once the picker is in the right half, launching the chosen app replaces only that half.
- **Landing experiments (Phase 5):**
  - A: start the picker from the overlay service with `NEW_TASK`, and record which half it lands in.
  - B: Power mode: aim the launch at the target half's task using hidden APIs.
  - C: fallback: teach Samsung's taskbar drag onto a half, if Phase 0 confirms it replaces that app.
- **Go or no-go:** if it works in at least 45 of 50 trial swaps on both models, polish it as a Lab feature. Otherwise it stays a demo for the Samsung pitch.

---

## 7. Power mode

**What it is:** optional shell-level access, used only for an allowlisted set of commands.

**Backends**
1. **Shizuku (first):** integrate the Shizuku API (`dev.rikka.shizuku:api`, `provider`). The user installs Shizuku and starts it through Wireless debugging; Foldate asks for Shizuku permission and runs commands in a Shizuku user service.
2. **Built-in self-pairing (later, optional, possibly a separate GitHub build):** pair with the phone's own `adbd` on 127.0.0.1, as Aspectly does with libadb-android. Aspectly found on Android 17:
   - mDNS discovery now opens a user-facing picker, so it scans loopback ports instead (about 1.5 s).
   - Platform Conscrypt reflection fails, so it bundles `org.conscrypt:conscrypt-android`.
   - Wireless debugging silently needs USB debugging on, and kept switching itself off.
   - Aspectly is **GPL-3.0**: write Foldate's own implementation; don't copy its code unless Foldate goes GPL.

**Command allowlist.** Nothing outside this list ever runs. Package names are checked against installed packages and a strict regex.

| Purpose | Command shape |
|---|---|
| Fit overrides | `am compat enable|reset OVERRIDE_ANY_ORIENTATION_TO_USER <pkg>` (others only if Phase 0 shows they're needed); read state from `dumpsys platform_compat` |
| Device states (Early wake) | `cmd device_state print-states`, `dumpsys device_state`, `cmd device_state state <OPENED|CLOSED id>`, `cmd device_state state reset` |
| Hinge feed | `logcat` filtered to the `lid_angle_fusion` lines and device-state commits; optional `service call wallpaper <txn> i32 5 s16 <action>` for FoldInteractive |
| Undo everything for an app | `am compat reset-all <pkg>` |
| Animation presets | `settings put global {window_animation_scale|transition_animation_scale|animator_duration_scale} {0.5|0.75|1.0|saved}` |
| Grant Foldate itself | `pm grant app.foldate android.permission.WRITE_SECURE_SETTINGS` / `READ_LOGS` |
| Read-only diagnostics | `dumpsys display`, `dumpsys window`, `dumpsys activity activities`, `logcat -d` filtered |

**Lifecycle**
- Keep the desired state on the device. Re-apply after reboot, because Samsung resets some overrides at boot (seen by Aspectly). Re-apply when the Shizuku binder arrives, or on a WorkManager job after unlock.
- Activity log: every command, with time and result, visible to the user.
- **Revert all:** reset every touched package and restore the saved animation scales.
- Consent screen: "Power mode gives Foldate shell-level access to your phone. Foldate only runs the commands listed here, and you can see each one in the activity log."
- Apps targeting API 37 can't be overridden (non-overridable change `DISABLE_OPT_OUT_UNIVERSAL_RESIZABLE_BY_DEFAULT`, per Aspectly). They already fill the inner screen, so nothing is lost.

---

## 8. Architecture

**Stack:** Kotlin 2.4, Jetpack Compose (Material 3), coroutines and Flow, AndroidX ViewModel. Settings live in SharedPreferences for now (DataStore later if needed). Room arrives with crowd reports and latency samples. Dependencies are wired by hand through an `AppContainer`; no DI framework until it hurts.

**Build:**
- AGP 9.5.1 with built-in Kotlin, plus the Kotlin Compose compiler plugin 2.4.21
- Gradle 9.9.1 wrapper; runs on Android Studio's bundled JDK
- Compose BOM 2026.11.01
- compileSdk 37 and targetSdk 37 (needs the Android 17 SDK platform installed); minSdk 34

**Package layout (single `:app` module to start)**
```
app.foldate
├── MainActivity.kt          single activity, tab shell
├── FoldateApp.kt            Application + AppContainer
├── device/                  DeviceProfile, model table, inner-screen geometry
├── fit/                     FitRules (pure), AppScanner, FitViewModel, FitScreen
├── split/                   Labs check, pair shortcuts, posture pairs   (Phase 2)
├── flow/                    latency meter, Unfold FX, Performance mode  (Phase 4)
├── lab/                     Side Home prototype                         (Phase 5)
├── power/                   Shizuku backend, command allowlist, log    (Phase 3)
├── data/                    reports, backend client                     (Phase 1b)
└── ui/                      theme, shared components
```
Split into Gradle modules (`:core:device`, `:core:power`, `:feature:*`) once Power mode lands.

**Core data types**
```kotlin
enum class ModelFamily { FOLD8, FOLD8_ULTRA, OTHER }
enum class InnerShape { WIDE, TALL, UNKNOWN }
data class AppFacts(pkg, label, targetSdk, isGame, optedOutOfResizing, userOverrideAllowed, orientationLock)
enum class FitVerdict { FILLS, LIKELY_BOXED, MAY_BE_BOXED, GAME }
data class FitReport(pkg, versionCode, model: ModelFamily, oneUiBuild, result, bestSetting, at)
data class UnfoldSample(at, hingeCrossMs, displayOnMs, appResumedMs, pkg, coldStart: Boolean?)
data class AppPair(id, pkgA, pkgB, trigger: Manual | OnUnfold)
```

---

## 9. Permissions and Play policy

| Permission or API | Used for | Policy note |
|---|---|---|
| `<queries>` on launcher intent | List launchable apps | Avoids `QUERY_ALL_PACKAGES`, which Play restricts |
| `PACKAGE_USAGE_STATS` (special access) | Foreground app timing in Flow | User grants it in Settings; explain why |
| `SYSTEM_ALERT_WINDOW` | Unfold FX overlay | Allowed with a clear in-app reason |
| `FOREGROUND_SERVICE` + `FOREGROUND_SERVICE_SPECIAL_USE` | Latency meter, Unfold FX | Declare the special use in Play Console; run only while the feature is on |
| `POST_NOTIFICATIONS` | Required notification for the foreground service | — |
| Shizuku API | Power mode | Many Play apps integrate it; self-pairing build may live outside Play |
| `WRITE_SECURE_SETTINGS`, `READ_LOGS` (shell-granted) | Animation presets, precise timing | Can't be requested normally; granted through Power mode |
| Accessibility service | **Not in the Play build.** Sideload "full" build only (draws over the lock screen, takes screenshots) | Strict Play review for non-accessibility use |
| `INTERNET` | Crowd reports | Disclose in Data safety |

---

## 10. Privacy

- Your list of installed apps never leaves the phone. A report sends only the one package being rated, its version, model family and One UI build.
- No account, no advertising id, no device serial.
- Latency samples stay on the device unless the user exports them.
- Power mode's activity log stays on the device.
- Fill in the Play Data safety form to match exactly.

---

## 11. Roadmap

Time estimates assume one developer working full time. Adjust to your pace.

### Phase 0: device spikes (about 1 week)
Run `tools/spike/phase0.sh` and record the answers in `docs/phase0-results.md`. Each answer gates a feature:

| # | Question | Gates |
|---|---|---|
| 0.1 | Model codes, One UI build, display ids and sizes for both models | Device detection |
| 0.2 | Does App aspect ratios offer Full screen for known offenders (Uber, Uber Eats)? | Fit settings route |
| 0.3 | Which `am compat` change ids make a boxed, older-target app fill the inner screen, and do they survive a fold or a reboot? | Fit Power mode |
| 0.4 | Is there a direct Settings intent for the aspect-ratio page? | Fit settings route |
| 0.5 | Settings key for Labs "Multi window for all apps" | Split Labs check |
| 0.6 | Does the trampoline plus launch-adjacent sequence build a split on One UI 9? | Split pairs |
| 0.7 | Can a Display-over-apps app start an activity on unfold from the background? | Posture pairs |
| 0.8 | What does the public hinge sensor report on our phone (stops or continuous), and how late? Use the in-app **Hinge probe** and **Copy report** | Motion layer tuning |
| 0.9 | Does a blur-behind overlay stay visible through One UI's fold animation? With and without `SEM_EXTENSION_FLAG2_SKIP_ASYNC_ROTATION`? | Motion layer go or no-go |
| 0.10 | Do animation scale presets change the measured unfold time? | Performance mode claims |
| 0.11 | Does dragging a taskbar app onto an occupied half replace it? | Side Home fallback C |
| 0.12 | Early wake by hand: on the cover screen, run `cmd device_state state 3` while opening slowly, then `cmd device_state state reset`. Does the inner screen light early? Does reset always restore normal behaviour? | Early wake |
| 0.13 | Does `logcat` show `lid_angle_fusion` angle lines while folding (shell)? | Power hinge feed |

### Phase 1a: Fit MVP (3–4 weeks)
- [x] Project scaffold, theme, tab shell
- [x] `FitRules` with unit tests
- [x] `AppScanner` (launcher apps, target SDK, properties, orientation, game category)
- [x] Fit list (search, filter by verdict, reasons, open settings, open app)
- [ ] Device detection with persisted inner geometry and model table (scaffolded; fill the table in Phase 0)
- [ ] App icon, onboarding, empty and error states polish
- [ ] Personal notes per app ("How did it look?")
- [ ] Internal testing track on Play

### Phase 1b: crowd reports (2–3 weeks)
- [ ] Backend (Supabase or Firebase), anonymous auth, rate limiting, aggregation
- [ ] Report flow, crowd verdict overriding the prediction
- [ ] Self-test and seed the top 200 apps on both models

### Phase 2: Split (2–3 weeks)
- [ ] Labs check and deep link
- [ ] "Works in split" ratings
- [ ] Pair shortcuts (if 0.6 passes)
- [ ] Posture pairs (if 0.7 passes)

### Phase 3: Power mode (3–4 weeks)
- [ ] Shizuku integration, command allowlist, activity log, revert all
- [ ] Fit overrides (change ids from 0.3), re-apply after reboot
- [ ] Self-grant `WRITE_SECURE_SETTINGS` and `READ_LOGS`

### Phase 4: Flow (4–5 weeks)
- [x] Hinge probe: sensor report and fold timeline in the Flow tab
- [x] Unfold animation: follows the real angle, four styles, finishes on rest or touch, replay-tested on the owner's logs (0.2.0)
- [x] Early wake: unit-tested planner, watchdog, startup reset, in the app (0.2.0; runs through the bridge build until Shizuku)
- [x] Live test of 0.2.0 on the owner's Fold 8 through the bridge: 13 unfolds, inner screen at +238–273 ms, about 110 fps
- [x] Fold animation, five new styles (three with real blur), edge colour picker, rotation hold, pause on short stops, wake speed (0.3.0)
- [x] Live test of 0.3.0 on the owner's Fold 8 (`docs/data/fold8-live-0.3.0-2026-12-11.log`): 8 unfolds, inner screen at 5–23° and +145–171 ms on Fast (0.2.0: +238–273 ms); 9 full folds, each covered until the cover screen took over at 2–15°, then cleared there; 5 folds that turned back reopened; a 1.2 s pause at 14° stayed covered; no frame over 16 ms on the inner screen except at the switch
- [ ] Still to confirm on the phone: rotation hold, blur on One UI, Instant, a 2 s hold at 90° in both directions
- [ ] Power hinge feed: Shizuku user service, `lid_angle_fusion` and device-state commits over Binder (0.13 passed; the bridge proves the pipeline over USB)
- [ ] Motion layer extras: hold for apps that redraw slowly, One UI 9 workarounds (0.9)
- [ ] Latency meter with charts and export, before and after Early wake
- [ ] Performance mode bundle with proof card

### Phase 5: Side Home (2–4 weeks, timeboxed)
- [x] Handles overlay, Side Home screen, placement with Shizuku (`moveToSideStage`), Duo Home and Side Home in pairs (emulator, December 2026)
- [ ] Phase 0 rows 0.14–0.20 on a Fold 8 and a Fold 8 Ultra
- [ ] Go or no-go at 45 of 50 swaps on both models; demo video either way

### Phase 6: launch and pitch
- [ ] Play listing, Data safety form, special-use foreground service declaration
- [ ] Samsung pitch pack: latency data, Side Home demo, Unfold FX demo

---

## 12. Samsung pitch pack

What Samsung could ship that Foldate can only approximate:
1. **Early inner-panel wake** when the hinge starts opening. One UI already detects the opening at 3–13° but waits until about 92° while the cover screen is awake (content at a median 122°); from sleep it shows content at 25°. Foldate's Early wake will demonstrate the difference.
2. **Hinge-driven unfold animation** from the first degree of motion.
3. **One-side swipe home** in split view.
4. Every app offered in **App aspect ratios**, and per-app overrides for known offenders.

Channels: Samsung Members (feedback and community), Good Lock community (the MultiStar team shipped experimental multi-window features before), Samsung Developer forums. Attach measured data and short screen recordings.

---

## 13. Testing

- **Unit:** `FitRules` truth table, command allowlist validation, model detection fallbacks.
- **Motion replays:** the owner's recorded hinge logs run through the real unfold session with simulated One UI timing, at 120 Hz. Checks: when the inner screen is asked for and arrives, that it beats One UI, that rests finish and peeks give the cover back, and that the reveal never moves backwards, never steps more than 8% in a frame, and never changes step by more than 3.5%.
- **Emulator:** `foldate_bridge.py --replay ... --drive-emulator` plays a recorded log into the Pixel Fold emulator's hinge and checks the whole path, overlay included.
- **Instrumented:** scanner against a fixture set of test APKs (one per verdict path: portrait-locked old target, opted-out, game, API 37).
- **Devices:** the owner's Fold 8. For the Ultra, borrow one or use Samsung Remote Test Lab (check availability). An emulator works for UI only.
- **Field:** internal testing track with 10–20 Fold owners before public release.

---

## 14. Risks

| Risk | Likelihood | Mitigation |
|---|---|---|
| Samsung improves the aspect-ratio menu (a per-app zoom toggle has been reported) | Medium | Crowd "best setting" data and Split/Flow keep value; ship fast |
| Problem shrinks as apps target API 37 (expected deadline about August 2027) | High over time | Games and stretched layouts persist; pivot Fit toward "best setting" |
| Play rejects Power mode or the overlay uses | Medium | Shizuku-only on Play; self-pairing build outside Play |
| One UI updates break shell behaviour | Medium | Version-gate commands, re-test each One UI release, kill switch |
| Motion layer makes things feel slower | Medium | Phase 0 go or no-go; off by default; motion starts instantly and ends when content is ready |
| Early wake leaves a device-state request active and traps the phone on one screen | Medium | Pure planner with unit tests, 4 s watchdog, stall and reversal release, reset on every start, recovery command in the app and README |
| Samsung changes private interfaces (`lid_angle_fusion` log, wallpaper transaction numbers, `SEM_` flags) | High over time | Detect at runtime, fall back to the public sensor, kill switch per feature |
| Foreground services drain battery | Low to medium | Only run while a feature is on; measure drain |
| Licence contamination | Low | Aspectly and Blurp are GPL-3.0: read for facts only. Duos/Folio, Duo Fold Live, Duo Open, ZFoldDuo, Nightfold are MIT: reuse with their notices in a NOTICES file |
| Small market (Fold owners only) | Medium | Keep scope tight; Pro tier for Power mode, Flow and posture pairs |

---

## 15. Business model (proposal)

Free: Fit (predictions, settings route, reports), Split ratings.
Pro, a one-time purchase: Power mode, Flow (meter, Performance mode, Unfold FX), posture pairs, Side Home when it's ready.
No ads, no data sales.

---

## 16. Open questions

- [ ] Final package id and developer account name
- [ ] Owner's model (Fold 8 or Ultra) and how to get access to the other one
- [ ] Backend choice: Supabase or Firebase
- [ ] Is the self-pairing build worth maintaining outside Play?
- [ ] Price for Pro

---

## Appendix A: code sketches

**Launch-adjacent pair trampoline (Phase 2, verify in 0.6)**
```kotlin
class PairTrampolineActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pm = packageManager
        val a = pm.getLaunchIntentForPackage(intent.getStringExtra("a")!!) ?: return finish()
        val b = pm.getLaunchIntentForPackage(intent.getStringExtra("b")!!) ?: return finish()
        startActivity(a.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT))
        window.decorView.post {
            startActivity(b.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) // lands on this side
            finish()
        }
    }
}
```

**Hinge and display timing (Phase 4, verify in 0.8)**
```kotlin
val sm = getSystemService(SensorManager::class.java)
val hinge = sm.getDefaultSensor(Sensor.TYPE_HINGE_ANGLE)
sm.registerListener(object : SensorEventListener {
    override fun onSensorChanged(e: SensorEvent) { if (e.values[0] > OPEN_THRESHOLD) mark("hinge", e.timestamp) }
    override fun onAccuracyChanged(s: Sensor?, a: Int) {}
}, hinge, SensorManager.SENSOR_DELAY_FASTEST)

getSystemService(DisplayManager::class.java).registerDisplayListener(object : DisplayManager.DisplayListener {
    override fun onDisplayChanged(id: Int) = mark("display", SystemClock.elapsedRealtimeNanos())
    override fun onDisplayAdded(id: Int) = mark("display", SystemClock.elapsedRealtimeNanos())
    override fun onDisplayRemoved(id: Int) {}
}, Handler(Looper.getMainLooper()))
```

**Power-mode allowlist check (Phase 3)**
```kotlin
private val PKG = Regex("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z0-9_]+)+$")
fun compatCommand(op: String, change: String, pkg: String, installed: Set<String>): List<String> {
    require(op in setOf("enable", "disable", "reset")) { "op" }
    require(change in ALLOWED_CHANGE_IDS) { "change" }       // filled from Phase 0.3
    require(PKG.matches(pkg) && pkg in installed) { "pkg" }
    return listOf("am", "compat", op, change, pkg)            // argv, never a shell string
}
```

---

## Appendix B: sources

Platform
- Android 17, restrictions ignored: https://developer.android.com/about/versions/17/changes/ff-restrictions-ignored
- Preparing for Android 17 resizability: https://developer.android.com/blog/posts/prepare-your-app-for-the-resizability-and-orientation-changes-in-android-17
- User per-app overrides: https://developer.android.com/about/versions/14/features/user-per-app-overrides
- Manufacturer per-app overrides: https://developer.android.com/about/versions/14/features/manufacturer-per-app-overrides
- Device compatibility mode: https://developer.android.com/guide/practices/device-compatibility-mode
- Optimize for Galaxy screen sizes: https://android-developers.googleblog.com/2026/07/optimize-galaxy-screen-sizes.html
- Play target API requirements: https://developer.android.com/google/play/requirements/target-sdk
- Multi-window support: https://developer.android.com/guide/topics/ui/multi-window
- 12L features: https://developer.android.com/about/versions/12/12L/summary
- Gesture navigation: https://developer.android.com/guide/navigation/gesturenav
- Foldable display modes: https://developer.android.com/guide/topics/large-screens/foldable-display-modes
- AOSP, pause rotation while unfolding: https://android.googlesource.com/platform/frameworks/base/+/f50f8dcb0c12%5E%21/
- AOSP, unfold animation prototype: https://android.googlesource.com/platform/frameworks/base/+/dc99480f8b34%5E%21/

Prior art
- Fold 8 hinge and motion projects (Duos, Duo Fold Live, ZFoldDuo, Blurp, Duo Open, Nightfold, FoldFX and more): listed with notes in [docs/research/hinge-and-motion.md](docs/research/hinge-and-motion.md#sources)
- Aspectly: https://github.com/bossman-CT/aspectly and https://github.com/bossman-CT/aspectly/blob/main/ADB-NOTES.md
- Folduo wiki: https://github.com/bunkaich/Folduo/wiki
- iPhone Duo unfold recreated on Fold 8: https://9to5google.com/2026/09/10/iphone-duo-unfold-animation-recreated-for-galaxy-z-fold-8/ and https://sammobile.com/news/someone-made-an-iphone-duo-animation-for-the-galaxy-z-fold-8-with-a-huge-caveat

Samsung and device coverage
- Hidden aspect-ratio setting: https://www.sammobile.com/news/hidden-galaxy-z-fold-8-setting-fixes-awkward-aspect-ratios-in-some-apps/
- Fixing scaling on the Fold 8: https://www.engadget.com/2286431/how-to-fix-scaling-app-size-issues-samsung-galaxy-z-fold-8/
- Multi window for all apps: https://sammobile.com/news/one-ui-4-0-multitasking-hack-you-need-to-check-out
- Fold 8 three-way split: https://www.androidauthority.com/samsung-galaxy-z-fold-8-three-way-split-screen-3690958/
- How apps behave when you fold: https://www.sammobile.com/news/control-how-apps-behave-when-you-fold-your-samsung-galaxy-z-fold-8/
- Sleeping apps: https://www.samsung.com/ae/support/mobile-devices/how-to-manage-sleeping-apps-to-save-battery-life-on-your-galaxy-device/
- No Flex Mode on the Fold 8: https://www.sammobile.com/news/looking-for-flex-mode-on-the-galaxy-z-fold-8-dont-bother/
- One UI 9 on the Fold 8: https://www.androidauthority.com/samsung-one-ui-9-stable-3690019/

iPhone Duo
- iGeeksBlog: https://www.igeeksblog.com/how-to-use-split-view-on-iphone-duo/
- TapSmart: https://www.tapsmart.com/tips-and-tricks/iphone-duo-split-view/
- MacRumors: https://macrumors.com/how-to/iphone-duo-open-two-apps-side-by-side/
