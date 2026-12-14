# Split screen on the Fold 8, and a Home for each half

Research notes, December 12–13, 2026. Sources are reviews, owner forums, competitors' documentation, AOSP source and Google's docs, plus tests on a stock Android 16 emulator shaped like the Fold 8's inner screen (2208 × 1840). **Nothing here has been checked on a Fold 8 yet.** Samsung ships its own SystemUI and split-screen code, so section 7 lists what to check on the phone.

> **Restricted settings (December 13, 0.5.0-beta.2).** On Android 15 and up, Enhanced Confirmation Mode keeps an accessibility switch greyed out for an app installed from a local or downloaded file, or by an installer that isn't trusted, until the user taps it once ("App was denied access", with a Close button), then allows it under App info > ⋮ > Allow restricted settings ([Google](https://support.google.com/android/answer/12623953), [AOSP EnhancedConfirmationService](https://android.googlesource.com/platform/packages/modules/Permission/+/refs/heads/main/service/java/com/android/ecm/EnhancedConfirmationService.java), [Android Authority](https://www.androidauthority.com/android-15-enhanced-confirmation-mode-3436697/)). Apps can't read the restriction (the app op is gated), so Foldate guesses from its own install source and walks through the three steps; checked on the emulator by setting the op to deny. Android's details page for a service opened the list rather than the service's own page for a normal app. Only an app store install avoids the step. Also tried: opening Android's notice directly (`android.app.ecm.action.SHOW_ECM_RESTRICTED_SETTING_DIALOG`) is refused to apps (Permission Denial), and watching the app op gets no callbacks (the op is read-restricted), so step 2 ends with Back; once the service connects, it brings Foldate forward (an accessibility service may start activities from the background).
>
> **Update, 0.5.0-beta.1 (December 13):** on the Fold 8 the swipe handles worked but were too complex to start, so Side Home now opens only from its Quick Settings tile. The handles, the Shizuku split route and Side Home in pairs were removed. Notes below about handles and Shizuku describe that earlier version.

## 1. What owners want: less friction, not more windows

About half of foldable owners use split screen: Google reported 47% of Pixel Fold users ([9to5Google](https://9to5google.com/2024/05/17/pixel-fold-split-screen/)), and 44% of an Android Authority reader poll called multitasking the main reason to own a foldable ([Android Authority](https://www.androidauthority.com/galaxy-z-fold-8-biggest-weakness-multitasking-3695394/)). The other half rarely split, so anything Foldate adds must cost nothing when only one app is open.

The loudest complaint, that One UI's windowing feels cluttered, is Samsung's to fix. Below it sit frictions a companion app can reach:

| Friction | Evidence | Foldate's answer |
|---|---|---|
| Starting a split is hard to find. One UI 9's split and pop-up swipes are **off by default** | [SamMobile](https://www.sammobile.com/news/must-try-multitasking-gestures-galaxy-z-fold-8-ultra/), [Android Authority](https://www.androidauthority.com/galaxy-z-fold-8-biggest-weakness-multitasking-3695394/) | Tips in the Split tab that name each setting |
| Changing one app got harder: the divider's **Change App** option is gone since One UI 8 | [Samsung Community thread, 2,970 views](https://community.samsung.com/us/conversations/Tablets/Samsung-how-could-you-remove-this/us_3383899) | Side Home in either half |
| **Home closes both apps** of a split | [Samsung support](https://www.samsung.com/us/support/answer/ANS10002022/); a Fold 8 owner asks for Home in the free half, and a "Duo" layout on unfold ([Samsung Members](https://community.samsung.com/ca/conversations/galaxy-z/fold-8-multitasking/r1_39396834)) | Side Home and Duo Home |
| Apps that refuse split screen | [Samsung support](https://www.samsung.com/us/support/answer/ANS10002022) | Point to Labs > Multi window for all apps |
| The pane you're not using is dimmed or paused | Owner forums | Good Lock MultiStar's job, not Foldate's |

People frame their wishes as options (a toggle, a choice of layout on unfold), not as replacements for Samsung's defaults. Reddit couldn't be read by the research tools, so everyday complaints are probably undercounted.

## 2. What rivals get praised for

| Platform | Praised | Lesson |
|---|---|---|
| OnePlus Open / Oppo Find N (Open Canvas) | An app parked as a strip at the edge; "Switch app" replaces the app in a window ([XDA](https://www.xda-developers.com/oneplus-open-best-multitasking-system/), [Digital Trends](https://www.digitaltrends.com/phones/oneplus-open-software-multitasking-better-than-samsung-why/)) | Replacing one side has precedent on Android |
| Samsung One UI 9 | Pushing apps "off to the side"; three-app layouts ([Android Central](https://www.androidcentral.com/phones/samsung-galaxy/multitasking-on-the-galaxy-z-fold-8)) | Don't rebuild ratios, swap arrows or three-app layouts |
| Pixel Fold (Android 15–17) | 90:10 split, App Bubbles ([9to5Google](https://9to5google.com/2025/10/08/pixel-10-pro-fold-review/), [Android Police](https://www.androidpolice.com/android-17-app-bubbles-pixel-fold/)) | Stock Android has no per-side Home either |
| Apple iPhone Duo (iOS 27) | The Home Screen fills the empty half while you pick the second app; pinned pairs ([9to5Mac](https://9to5mac.com/2026/09/12/apple-nailed-iphone-duo-split-screen-even-as-ipad-multitasking-feels-convoluted/), [Engadget](https://www.engadget.com/2292333/apple-iphone-duo-review/)) | Side Home borrows the look |

Apple documents a swipe up from the middle as Home for both apps, and a swipe up and pause under one app as moving it to the other side ([Apple Support](https://support.apple.com/guide/iphone/open-two-apps-in-split-view-on-iphone-duo-iphrj13y9uxz/ios)). No Apple page documents a Home for one side only. The closer precedent is iPadOS 18, where pulling one app down showed the Home Screen beside the other ([Apple iPad User Guide](https://support.apple.com/guide/ipad/open-two-apps-in-split-view-ipad08c9970c/18.0/ipados/18.0)).

## 3. Third-party apps

No third-party split app has earned meaningful reviews. Most are old and built on an accessibility service, which brings battery-saver kills and silent breakage after updates ([Splitz on F-Droid](https://f-droid.org/en/packages/com.deehem.splitz/)). One pair launcher's own notes put tap-to-split at 0.8–1.2 s on Android 12L and later ([Split Screen Launcher notes](https://sakuradevjp.github.io/split-screen-launcher-notes/)). The paid **Duo Launcher** for the Fold 8 advertises a Home for each side, but as the phone's Home app it has hooks Foldate doesn't, and no independent review was found ([Duo Launcher](https://getduolauncher.com/)). **Fold Paper** (GPL-3.0) opens an app beside Home on One UI ([GitHub](https://github.com/abfshaal/fold-paper)).

## 4. What Android lets an app do

| Capability | No setup | With Shizuku (shell) |
|---|---|---|
| Start a split | A full-screen activity starts an app with `FLAG_ACTIVITY_LAUNCH_ADJACENT`; "best effort" ([Android Developers](https://developer.android.com/develop/ui/views/layout/support-multi-window-mode)) | Same, or move a task |
| Replace the half you're in | Built in: an app started from inside a half opens in that half ([TaskDisplayArea](https://android.googlesource.com/platform/frameworks/base/+/refs/tags/android-17.0.0_r2/services/core/java/com/android/server/wm/TaskDisplayArea.java)) | Same |
| Put a screen into a chosen half of an existing split | Not with a plain start: one with no activity behind it (overlay, tile, service) goes full screen over the split. **Yes, with two see-through stepping stones or a drag** (section 5) | `wm shell splitscreen moveToSideStage <task> <0\|1>` ([SplitScreenShellCommandHandler](https://android.googlesource.com/platform/frameworks/base/+/refs/tags/android-17.0.0_r2/libs/WindowManager/Shell/src/com/android/wm/shell/splitscreen/SplitScreenShellCommandHandler.java)) |
| Know which app is in each half | Only your own window, **or with an accessibility service**: the window list has the divider and each app window's bounds and package ([AccessibilityWindowInfo](https://developer.android.com/reference/android/view/accessibility/AccessibilityWindowInfo)) | `am stack list` |
| Swap sides, or leave the split keeping one app | **With an accessibility service**: the divider's own labelled controls | `switchSplitPosition`, `exitSplitScreen <task>` |
| Set the divider ratio | **With an accessibility service**: the divider's "Left 70% / 50% / 30%" controls on stock Android | No |
| Three-app layouts, Samsung app pairs | No | No |

A gesture strip must sit **above** the system gesture area: a swipe that starts inside it goes to Android's Home gesture, which apps can't opt out of ([gesture navigation](https://developer.android.com/develop/ui/views/touch-and-input/gestures/gesturenav)).

## 5. Without Shizuku: an accessibility service and stepping stones

Research and tests on December 13, 2026. Prior art: Fold Paper, a GPL launcher for the Fold 8 on One UI 9, places an app in one pane by starting a drag from an invisible accessibility overlay and carrying it to that pane ([PaneAccessibilityService](https://github.com/abfshaal/fold-paper/blob/HEAD/app/src/main/java/dev/foldlauncher/PaneAccessibilityService.java)). Foldate uses the ideas, not the code.

**Seeing the split.** An accessibility service with `flagRetrieveInteractiveWindows` gets the window list: a `TYPE_SPLIT_SCREEN_DIVIDER` window, each app window with its bounds and stacking layer, and the keyboard and system windows ([AccessibilityWindowInfo](https://developer.android.com/reference/android/view/accessibility/AccessibilityWindowInfo)). Each window's root node gives the package name; nothing on screen needs reading. The halves lie either side of the divider, and each half's app is the topmost window that fills it. Foldate's accessibility overlays need no "Display over other apps" permission, and permission dialogs don't hide them.

**Placing Side Home: stepping stones.** "Launch adjacent" needs an activity behind it ([ActivityStarter](https://android.googlesource.com/platform/frameworks/base/+/refs/tags/android-17.0.0_r1/services/core/java/com/android/server/wm/ActivityStarter.java#2834)); from a service it's ignored ("Launch adjacent ignored due to missing source activity" in the log). But it works from a see-through full-screen activity opened over a split, which leaves the split active behind it:

1. Stone 1 opens full screen over the split and, once focused, opens stone 2 "beside" itself. Android puts stone 2 in the split's side stage, the half it adds to ([StageCoordinator](https://android.googlesource.com/platform/frameworks/base/+/refs/tags/android-17.0.0_r1/libs/WindowManager/Shell/src/com/android/wm/shell/splitscreen/StageCoordinator.java#2740)).
2. Stone 2 reads its own bounds to learn which half that is. If it's the half asked for, it opens Side Home with a plain start, which stays in the half. If not, it opens Side Home "beside" itself, which from inside the side stage means the other half.
3. Both stones close with no animation. Side Home sits on top of the app that was there, in the same half; that app stays underneath, so Back is just closing Side Home.

**Placing Side Home: a drag.** The fallback, and Fold Paper's way: an invisible 48 dp accessibility overlay starts a global drag of `application/vnd.android.activity` carrying Side Home's `PendingIntent`, and a dispatched gesture carries it to the middle of the half. System UI's own drop zone opens it there ([View.DRAG_FLAG_START_INTENT_SENDER_ON_UNHANDLED_DRAG](https://developer.android.com/reference/android/view/View#DRAG_FLAG_START_INTENT_SENDER_ON_UNHANDLED_DRAG) documents the clip type). Fold Paper found One UI ignores a drop pressed for under about 30 ms or carried in under about 120 ms.

**Beside a single app: always the drag.** With one app on screen there's no split for a stone to land in, and a stone would pair with itself. A drag needs neither: dropped on one half of a full-screen app, System UI's drop zone builds a split with Side Home in that half and moves the app to the other, just as dragging an app from the taskbar does. The service sees a single app as one app window covering at least 90% of the screen, under the status bar; not the home screen app (the one `CATEGORY_HOME` resolves to, as Settings also has a home screen, for start-up), Foldate itself, or an app with the status bar hidden (a video or a game), on phones that list their status bar. Measured on the emulator: dropped 0.58–0.61 s after the finger lifts, Side Home started 0.2 s later, and the system's split animation done about 0.9 s after that. Back closes Side Home and the app has the whole screen again.

**The Quick Settings tile.** The notification shade hides everything under it from the window list (only the shade is listed while it's open), so the service remembers what was on screen before it came down. A tap on the tile closes the shade (`GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE`), waits until the window list is clear and 250 ms more (a press sent while the shade was still closing went to the shade and started no drag), then drops Side Home beside the app. In a split it keeps the half with input focus and replaces the other; on the home screen it opens Duo Home. A drop whose press starts no drag is tried once more.

**Measured on the emulator** (host GPU; slower than a phone):

| | Stepping stones | Drag |
|---|---|---|
| Into the side stage's half | Side Home started 454–486 ms after the finger lifts | Dropped 630 ms after lifting |
| Into the other half | 754–809 ms (one more stone) | Same |
| Side Home drawn | +356 to +873 ms more when the app is warm; about 1.7 s on its first open after install | Same |
| Back | Closes Side Home; the old app is right there | Reopens the old app (a drop may have taken it out of the half on One UI) |

**Pitfalls found:**
- **Stepping stones need a split on screen.** Over a single app, Android pairs the stepping stone itself with Side Home: a black half and "App does not support split screen". A single app gets the drag instead.
- **Focus stays on the other app** after the two-stone route, so Back closed that app and ended the split. Side Home now brings its own task to the front (`ActivityManager.AppTask.moveToFront`) once it has animated in.
- **A window takes touches only once it has a frame on screen.** A press dispatched 7 ms after adding the drag source missed it; A frame commit wasn't enough either: the first tap after install or a service restart still missed ("no input channel"). Foldate now waits until the drag source shows in the accessibility window list, which comes from the same window information input uses, then one more frame (34 ms): 6 of 6 placed on the emulator, first tap included. Likewise, a tap passed through a handle must wait until input knows the handle stepped aside (frame commit plus 66 ms), or it lands on the handle again.
- **Hold the drag before dropping.** A drop straight after the carry ended the drag with no drop; holding still for 150 ms gives System UI's drop zone time to pick a target.
- **Read the window list off the main thread, throttle instead of debounce, and read again once things go quiet.** A stream of events kept pushing a debounced read back for seconds, and apps can rejoin the list at the end of a transition with no further event.
- **Android 16 and 17 switch "launch adjacent" off for 1 s after a split forms** ([StageCoordinator A16](https://android.googlesource.com/platform/frameworks/base/+/refs/tags/android-16.0.0_r1/libs/WindowManager/Shell/src/com/android/wm/shell/splitscreen/StageCoordinator.java#3385)), and Android 17 sets no adjacent target at all with flexible three-app split or "shell modes" on ([StageCoordinator A17](https://android.googlesource.com/platform/frameworks/base/+/refs/tags/android-17.0.0_r1/libs/WindowManager/Shell/src/com/android/wm/shell/splitscreen/StageCoordinator.java#2740)). When stone 2 doesn't land in a half, Foldate drags Side Home in instead, and after two misses in a row it drags from then on.
- **The stock Android 16 divider's controls** (as the service sees them): "Left full screen", "Left 70%", "Left 50%", "Left 30%", "Right full screen" and "Swap left app with right". Full screen and Swap in Side Home use these; double-tapping the divider and dragging it to the edge are fallbacks for other labels.

**What it costs the user.** A one-time switch in Accessibility settings and Android's standard "full control" warning. For an app installed from GitHub, Android 13+ first blocks it as a "Restricted setting" until App info > ⋮ > Allow restricted settings ([Google](https://support.google.com/android/answer/12623953)); since Android 15 the same block covers "Display over other apps", so Shizuku users meet it too. Advanced Protection mode turns off accessibility services that aren't accessibility tools ([Android Developers](https://developer.android.com/privacy-and-security/advanced-protection-mode)). Owners report Samsung phones switching accessibility services off on their own ([Norton community](https://community.norton.com/t/accessibility-service-automatically-toggles-off-on-samsung-devices-s23-ultra-tab-s5e-device/494122)); the Split tab then shows the setup again. Foldate keeps `isAccessibilityTool` false (it isn't one), asks only for window events, and asks for none at all while the swipe is off.

## 6. Found while building it (emulator, stock Android 16)

- **Moving a task too early crashes System UI.** `moveToSideStage` on a task that WM Shell hasn't registered yet (about 50 ms after it was created) threw `IllegalArgumentException: Unknown taskId` on SystemUI's `wmshell.main` thread. SystemUI restarted and both apps of the split were closed. Waiting for `Activity.onEnterAnimationComplete` (241–284 ms after create) avoided it in every run. Foldate never moves any task but its own.
- **Left and right halves behave differently.** Moved into the left half, Side Home sits on top of the app that was there, in the same stage; that app stays underneath. Moved into the right half, the app there is pushed out to its own full-screen task. Back restores it either way: by finishing Side Home, or by reopening the app.
- **The wallpaper stays under both halves.** In a split, the wallpaper window sits below every task even when Side Home asks to show it, so a see-through Side Home in the left half shows the app beneath it. Side Home paints its own backdrop from the wallpaper's colours instead (`WallpaperManager.getWallpaperColors`, no permission), laid out in display coordinates so two halves join up.
- **A see-through screen keeps the app beneath running.** Side Home turns solid after it fades in, so a video behind it pauses.
- **A see-through pair launcher joins the split on screen.** Opened from a Quick Settings tile over a split, a translucent launcher left the old split active, so "launch adjacent" put the new app into the old split. The pair launcher stays opaque.
- **Permission dialogs hide every app overlay** while they're up (tap-jacking protection), so the handles disappear until the dialog closes.
- **`am stack list` reports a task under an opaque screen as `visible=true`.** Within a half, the task listed last is the one on top.
- **The gesture area on the emulator** is the bottom 84 px (32 dp) of the inner screen; navigation-bar and mandatory-gesture insets match.

## 7. Check on a Fold 8 before relying on it

Most are read-only; the move, swap and exit commands change the layout but can be undone. Rows 0.14–0.20 of [phase0-results.md](../phase0-results.md) track them.

1. Do One UI 9's WM Shell split commands exist? `adb shell wm shell help` and `adb shell dumpsys activity service SystemUIService WMShell help`. This decides the whole Shizuku tier.
2. Does the pair launcher form a split, and which side does the adjacent app take? (row 0.6)
3. Does an app started from inside one half replace only that half?
4. Does `moveToSideStage` place Side Home reliably in each half, from a 90:10 split and from a three-app layout, and on the Fold 8 Ultra?
5. What does `am stack list` print for 50:50, 90:10, three-app and pop-up layouts? Save each as a unit-test fixture.
6. Does a strip just above the gesture area get touches with the taskbar hidden, on "Stay on screen", and with "Swipe for split screen" on?
7. What does One UI do natively when a taskbar icon is dropped on an occupied half? (row 0.11)
8. How long from tap to a formed split, for pairs and for the swipe? Competitors report about 1 s.
9. Without Shizuku: does the accessibility service see One UI's divider (and what are its controls' labels: `--ez divider true` on the debug probe logs them)? Do the stepping stones land Side Home in each half, from 50:50, 90:10 and three-app layouts? Does the drag? Does the old app stay under Side Home after each, so Back can just close it?
10. Does the "Restricted setting" step appear for a GitHub install on One UI 9, and does Samsung's Auto Blocker add another?
