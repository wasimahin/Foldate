# Phase 0 raw log

## Hinge probe, Galaxy Z Fold 8, December 10, 2026

Foldate 0.1.0, **Copy report** from the Flow tab, pasted as-is. Folds 1 and 2 are one slow unfold, and folds 3 and 4 are one slow fold: version 0.1.0 split events at 1.5 s gaps. Version 0.1.1 groups them by screen switch instead.

```
Foldate hinge probe
Device: SM-F971U1, Android API 37, build CP2A.260605.016.F971U1UES4AZK5
Verdict: Hinge stops only
Public hinge angles seen: 0°, 90°, 180°

Sensors:
  hinge_angle  Wakeup | Samsung | type 36 (android.sensor.hinge_angle) | res 90.0 | range 180.0 | wake-up | listener ok | events 17
  Folding Angle  Non-wakeup | Samsung | type 65686 (com.samsung.sensor.folding_angle) | res 0.01 | range 1.0 | non-wake-up | listener refused | events 0
  lid_angle_fusion  Wakeup | sec | type 65695 (com.samsung.sensor.folding_state) | res 0.01 | range 1.0 | wake-up | listener refused | events 0
  folding_state_lpm  Wakeup | Samsung | type 65697 (com.samsung.sensor.folding_state_lpm) | res 0.01 | range 1.0 | wake-up | listener refused | events 0

Displays: Display 0 on, 1248×1972

Fold 1:
  +0 ms  Hinge sensor: 90°

Fold 2:
  +0 ms  Display 1 off, 1248×1972
  +1 ms  Display 0 off, 2448×1848
  +34 ms  Display 0 on, 2448×1848
  +34 ms  Foldate's window became 932 dp wide (inner screen)
  +482 ms  Foldate's window became 704 dp wide (inner screen)
  +1254 ms  Hinge sensor: 180°
  The hinge sensor reported 1254 ms after the screen switched.

Fold 3:
  +0 ms  Hinge sensor: 90°

Fold 4:
  +0 ms  Hinge sensor: 0°
  +1392 ms  Display 1 off, 2448×1848
  +1398 ms  Display 0 off, 1248×1972
  +1432 ms  Foldate's window became 751 dp wide (cover screen)
  +1473 ms  Display 0 on, 1248×1972
  +1473 ms  Foldate's window became 475 dp wide (cover screen)
  The hinge sensor reported 1392 ms before the screen switched.

Fold 5:
  +0 ms  Hinge sensor: 90°
  +60 ms  Display 1 off, 1248×1972
  +60 ms  Display 0 off, 2448×1848
  +81 ms  Display 0 on, 2448×1848
  +81 ms  Foldate's window became 932 dp wide (inner screen)
  +399 ms  Hinge sensor: 180°
  +1400 ms  Hinge sensor: 90°
  +1800 ms  Hinge sensor: 0°
  +2246 ms  Display 1 off, 2448×1848
  +2254 ms  Display 0 off, 1248×1972
  +2333 ms  Display 0 on, 1248×1972
  +2333 ms  Foldate's window became 475 dp wide (cover screen)
  The hinge sensor reported 60 ms before the screen switched.
```
