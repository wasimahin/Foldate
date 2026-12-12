# Phase 0 results

Fill this in as you run `tools/spike/phase0.sh`. Raw output lands in `docs/phase0-log.md`.
Each answer unlocks or kills a feature (PLAN.md, section 11).

| # | Question | Fold 8 | Fold 8 Ultra | Decision |
|---|---|---|---|---|
| 0.1 | Model code, One UI build, display sizes folded and unfolded | SM-F971U1, Android 17 (API 37), build CP2A.260605.016.F971U1UES4AZK5. Cover 1248×1972 (475 × 751 dp), inner 2448×1848 (932 × 704 dp), about 420 dpi on both | | Pixel sizes match Aspectly's notes |
| 0.2 | App aspect ratios offers Full screen for Uber / Uber Eats? | | | |
| 0.3 | Which `am compat` experiment (A, B, C) makes a boxed app fill? Survives fold? Reboot? | | | |
| 0.4 | Direct Settings intent for the aspect-ratio page? | | | |
| 0.5 | Settings key for Labs "Multi window for all apps" | | | |
| 0.6 | Trampoline + launch-adjacent builds a split? | | | |
| 0.7 | Display-over-apps app can start an activity on unfold? | | | |
| 0.8 | Hinge probe verdict (Flow tab) and the hinge-vs-screen timing; paste **Copy report** below | **Stops only** (0°, 90°, 180°, resolution 90°). Samsung's fine sensors (Folding Angle 65686, lid_angle_fusion 65695, folding_state_lpm 65697) are listed but refuse app listeners. Screen on 21–34 ms after an unfold switch, 75–79 ms after a fold switch; Foldate gets its new size at the same moment. Raw report in [phase0-log.md](phase0-log.md) | | Standard tier can't follow the hinge: motion layer reacts to stops and switches; smooth tracking needs Power mode (0.13) |
| 0.9 | Blur-behind overlay stays visible through One UI's fold animation (with and without `SEM_EXTENSION_FLAG2_SKIP_ASYNC_ROTATION`)? | | | |
| 0.10 | Animation presets change measured unfold time? | | | |
| 0.11 | Taskbar drag onto an occupied half replaces it? | | | |
| 0.12 | Early wake by hand: `cmd device_state state 3` while opening, then `cmd device_state state reset`. Lights early? Reset always clean? | **Yes.** [tools/spike/early_wake.py](../tools/spike/early_wake.py) over adb, 3 opens with the cover awake: the inner screen was committed 336–344 ms after `TENT`, at about 8°, 16° and 22°. One UI's own switch came at about 90°, 2.66 s, 1.88 s and 1.35 s later. Releasing the request at that point caused no further state change, and reset left no override. Log: [data/fold8-early-wake-2026-12-10.log](data/fold8-early-wake-2026-12-10.log) | | Early wake goes into Power mode. On-device latency should beat adb's 50–60 ms per command |
| 0.13 | `logcat` shows `lid_angle_fusion` angle lines while folding? | **Yes.** About 7 samples a second while moving (median 142 ms apart), median 11° steps (up to 46° on quick moves), from 3° to 178°. Lines are written as each sample arrives (spread ≤1 ms). Raw log: [data/fold8-hinge-log-2026-12-10.txt](data/fold8-hinge-log-2026-12-10.txt) | | Power hinge feed is viable; glide between samples for smooth motion |

## Fit prediction check

Open each app on the inner screen and compare with what Foldate predicted.

| App | Package | Foldate said | Actually | Model |
|---|---|---|---|---|
| | | | | |
