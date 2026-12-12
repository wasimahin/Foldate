#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Early wake prototype over adb (Phase 0 question 0.12).

Watches the phone's fold-state log. When One UI commits TENT (opening has started but it's
holding the cover screen), waits 280 ms and asks for OPENED so the inner screen lights early.

Safety:
  - one request per open, armed only after the phone has been seen CLOSED
  - released when One UI reaches OPENED by itself, at 150 degrees, when the hinge reverses
    15 degrees, when the phone closes, after a 5 s watchdog, and always on exit
  - log lines older than the watcher's start are ignored

Usage: early_wake.py SERIAL LOGFILE
"""
import os
import re
import select
import signal
import subprocess
import sys
import time

ADB = os.path.expanduser("~/Library/Android/sdk/platform-tools/adb")
SERIAL = None
OPENED, CLOSED = 3, 0
DELAY_S, WATCHDOG_S, REVERSAL_DEG, ARRIVED_DEG = 0.28, 5.0, 15, 150
REGEX = "Committing state|notifyDeviceStateChangedIfNeeded|lid_angle_fusion ts="
TAGS = ["DeviceStateManagerService:D", "DeviceStatePolicy:D", "sensors-hal:I", "*:S"]

ANGLE = re.compile(r"lid_angle_fusion ts=\d+ ns value \[\s*\d+/\s*(-?\d+)/")
COMMIT = re.compile(r"Committing state: DeviceState\{identifier=(\d+), name='([A-Z_]+)'")
POLICY = re.compile(r"notifyDeviceStateChangedIfNeeded: newState=(-?\d+), lastState=(-?\d+), caller=\S*?\.(\w+):\d+ \S*?\.(\w+):\d+ \S*?\.(\w+):")
STAMP = re.compile(r"\s*(\d+\.\d+)")

out = None


def say(msg):
    line = f"{time.time():.3f} {msg}"
    print(line, flush=True)
    if out:
        out.write(line + "\n")


def shell(*args):
    t = time.time()
    r = subprocess.run([ADB, "-s", SERIAL, "shell", *args], capture_output=True, text=True, timeout=10)
    return r, (time.time() - t) * 1000


st = {"armed": False, "pending_at": None, "active_at": None, "max": None, "angle": None}


def request():
    r, ms = shell("cmd", "device_state", "state", str(OPENED))
    st["active_at"], st["max"] = time.time(), st["angle"]
    say(f"REQUEST OPENED at {st['angle']}deg (adb {ms:.0f} ms, rc={r.returncode}) {r.stdout.strip()} {r.stderr.strip()}")


def release(reason):
    r, ms = shell("cmd", "device_state", "state", "reset")
    st["active_at"], st["pending_at"] = None, None
    say(f"RELEASE {reason} at {st['angle']}deg (adb {ms:.0f} ms, rc={r.returncode}) {r.stdout.strip()} {r.stderr.strip()}")


def handle(line, started):
    m = STAMP.match(line)
    if not m or float(m.group(1)) < started:
        return
    if a := ANGLE.search(line):
        st["angle"] = deg = int(a.group(1))
        say(f"angle {deg}")
        if st["active_at"]:
            st["max"] = max(st["max"] or deg, deg)
            if deg >= ARRIVED_DEG:
                release("arrived")
            elif st["max"] - deg >= REVERSAL_DEG:
                release("reversed")
        return
    if c := COMMIT.search(line):
        name = c.group(2)
        say(f"COMMIT {name}")
        if name == "TENT" and st["armed"] and not st["active_at"]:
            st["armed"], st["pending_at"] = False, time.time() + DELAY_S
            say("armed: requesting in 280 ms")
        elif name == "CLOSED":
            st["armed"] = True
            if st["pending_at"]:
                st["pending_at"] = None
                say("cancelled: closed before the request")
            if st["active_at"]:
                release("closed")
        return
    if p := POLICY.search(line):
        new, via = int(p.group(1)), p.group(5)
        say(f"policy {new} via {via}")
        if st["active_at"] and new == OPENED:
            release("One UI reached OPENED itself")
        elif new == CLOSED:
            if st["pending_at"]:
                st["pending_at"] = None
                say("cancelled: policy closed")
            if st["active_at"]:
                release("policy closed")


def stop(*_):
    raise SystemExit(0)


def main():
    global SERIAL, out
    SERIAL, out = sys.argv[1], open(sys.argv[2], "a", buffering=1)
    signal.signal(signal.SIGTERM, stop)
    signal.signal(signal.SIGINT, stop)
    shell("cmd", "device_state", "state", "reset")  # start clean
    r, _ = shell("cmd", "device_state", "print-state")
    st["armed"] = "CLOSED" in r.stdout or r.stdout.strip() == str(CLOSED)
    say(f"start: state={r.stdout.strip()} armed={st['armed']}")
    started = time.time() - 0.5
    proc = subprocess.Popen([ADB, "-s", SERIAL, "logcat", "-v", "epoch", "-T", "1", "-e", REGEX, *TAGS],
                            stdout=subprocess.PIPE)
    buf = b""
    try:
        while True:
            ready, _, _ = select.select([proc.stdout], [], [], 0.01)
            if ready:
                chunk = os.read(proc.stdout.fileno(), 65536)
                if not chunk:
                    say("logcat ended")
                    break
                buf += chunk
                while b"\n" in buf:
                    raw, buf = buf.split(b"\n", 1)
                    handle(raw.decode(errors="replace"), started)
            now = time.time()
            if st["pending_at"] and now >= st["pending_at"]:
                st["pending_at"] = None
                request()
            if st["active_at"] and now - st["active_at"] > WATCHDOG_S:
                release("watchdog")
    finally:
        release("exit")  # always leave the phone with no override
        proc.terminate()


if __name__ == "__main__":
    main()
