# SPDX-License-Identifier: GPL-3.0-or-later
import re, sys
ev = []
for l in open(sys.argv[1]).read().splitlines():
    m = re.match(r"\s*(\d+\.\d+)", l)
    if not m: continue
    t = float(m.group(1))
    a = re.search(r"lid_angle_fusion ts=\d+ ns value \[\s*\d+/\s*(-?\d+)/", l)
    if a: ev.append((t, "A", int(a.group(1)))); continue
    c = re.search(r"Committing state: DeviceState\{identifier=\d+, name='([A-Z_]+)'", l)
    if c: ev.append((t, "C", c.group(1))); continue
    p = re.search(r"notifyDeviceStateChangedIfNeeded: newState=(-?\d+).*?\.(onSensorChanged|notifyLidSwitchChanged):", l)
    if p: ev.append((t, "P", (int(p.group(1)), p.group(2)))); continue
t0 = ev[0][0]
commits = [e for e in ev if e[1] == "C"]
angles = [e for e in ev if e[1] == "A"]
def ang_between(a, b): return [e for e in angles if a <= e[0] <= b]
print("OPENS")
for i, c in enumerate(commits):
    if c[2] != "OPENED": continue
    prev = commits[i-1] if i else None
    start = prev[0] if prev and prev[2] == "TENT" else c[0]
    awake = prev is not None and prev[2] == "TENT"
    seq = ang_between(start - 0.05, c[0] + 1.5)
    at_commit = [e for e in seq if e[0] <= c[0] + 0.005]
    tent_angle = next((e[2] for e in seq if e[0] >= start - 0.05), None)
    reach170 = next((e[0] for e in seq if e[2] >= 170), None)
    ew_save = (c[0] - start - 0.28) if awake else 0
    print(f"  {start-t0:6.2f}s  {'cover awake' if awake else 'cover asleep'}: "
          f"{'TENT at ~'+str(tent_angle)+'°, ' if awake else ''}OPENED at ~{at_commit[-1][2] if at_commit else seq[0][2]}°"
          f"{f', {round((c[0]-start)*1000)} ms after TENT' if awake else ' (at the lid switch)'}"
          f"{f'; flat (170°+) {round((reach170-start)*1000)} ms after start' if reach170 else ''}"
          f"{f'; Early wake would switch {ew_save*1000:.0f} ms sooner' if awake else ''}")
    print("           angles:", " ".join(f"{round((e[0]-start)*1000)}:{e[2]}" for e in seq[:16]))
print("CLOSES")
for i, c in enumerate(commits):
    if c[2] != "CLOSED": continue
    seq = ang_between(c[0] - 4, c[0])
    leave = [e for e in ev if e[1] == "P" and e[2] == (1, "onSensorChanged") and c[0]-4 < e[0] < c[0]]
    below40 = next((e for e in seq if e[2] <= 40), None)
    lv = leave[-1] if leave else None
    lv_ang = [e[2] for e in seq if e[0] <= lv[0]][-1:] if lv else []
    print(f"  {c[0]-t0:6.2f}s  CLOSED at the lid switch, last angle {seq[-1][2] if seq else '?'}°"
          f"{f'; policy left OPENED at ~{lv_ang[0]}° {round((c[0]-lv[0])*1000)} ms earlier' if lv and lv_ang else ''}"
          f"{f'; angle fell below 40° {round((c[0]-below40[0])*1000)} ms before CLOSED' if below40 else ''}")
