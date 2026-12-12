#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Foldate's Mac bridge: Power mode over USB, for testing live mode before Shizuku support lands.

The bridge build of Foldate connects to this script through `adb reverse`. The script:
  - streams the phone's filtered fold log (lid_angle_fusion angles and device-state lines) to the app
  - runs the app's device-state commands, from a fixed allowlist only:
      cmd device_state print-states | print-state | state <id> | state reset
  - resets the device state when the app disconnects, when its heartbeat stops while a request is active,
    and always on exit, then confirms "Override Request active: false"
  - logs everything, including the app's notes about each unfold, to LOGFILE

Live, on a phone:     foldate_bridge.py SERIAL LOGFILE
Replay, on emulator:  foldate_bridge.py SERIAL LOGFILE --replay docs/data/fold8-hinge-log-2026-12-10.txt \
                          --drive-emulator [--from EPOCH] [--to EPOCH] [--speed 0.5]
"""
import argparse
import os
import queue
import re
import select
import signal
import socket
import subprocess
import sys
import threading
import time

ADB = os.path.expanduser("~/Library/Android/sdk/platform-tools/adb")
PORT = 47474
REGEX = "Committing state|notifyDeviceStateChangedIfNeeded|lid_angle_fusion ts="
TAGS = ["DeviceStateManagerService:D", "DeviceStatePolicy:D", "sensors-hal:I", "*:S"]
ALLOWED = re.compile(r"^(print-states|print-state|state reset|state \d{1,2})$")
STAMP = re.compile(r"^\s*(\d+\.\d+)")
ANGLE = re.compile(r"lid_angle_fusion ts=\d+ ns value \[\s*\d+/\s*(-?\d+)/")
COMMIT_ID = re.compile(r"(Committing state: DeviceState\{identifier=)(\d+)(, name='([A-Z_]+)')")
POLICY_ID = re.compile(r"(notifyDeviceStateChangedIfNeeded: newState=)(-?\d+)(, lastState=)(-?\d+)")
HEARTBEAT_S = 3.0

args = None
log_file = None
state = {"override": False, "last_ping": 0.0}
lock = threading.Lock()


def say(msg):
    line = f"{time.time():.3f} {msg}"
    print(line, flush=True)
    if log_file:
        log_file.write(line + "\n")


def adb(*a, timeout=10):
    return subprocess.run([ADB, "-s", args.serial, *a], capture_output=True, text=True, timeout=timeout)


class Shell:
    """A long-lived `adb shell` so each device-state command costs a few ms instead of a new adb connection."""

    def __init__(self):
        self.proc = subprocess.Popen([ADB, "-s", args.serial, "shell"], stdin=subprocess.PIPE,
                                     stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True, bufsize=1)
        self.n = 0

    def run(self, command):
        self.n += 1
        mark = f"__foldate_{self.n}__"
        try:
            self.proc.stdin.write(f"{command} 2>&1; echo {mark} $?\n")
            self.proc.stdin.flush()
            out = []
            while True:
                line = self.proc.stdout.readline()
                if not line:
                    raise OSError("adb shell ended")
                if line.startswith(mark):
                    return int(line.split()[1]), "\n".join(out)
                out.append(line.rstrip("\n"))
        except Exception:
            r = subprocess.run([ADB, "-s", args.serial, "shell", command], capture_output=True, text=True, timeout=10)
            self.__init__()
            return r.returncode, (r.stdout + r.stderr).strip()


shell = None


def device_state(arg):
    """Runs one allowlisted `cmd device_state` command. Returns (rc, output, ms)."""
    if not ALLOWED.match(arg):
        return 1, f"refused: {arg!r} is not on the allowlist", 0
    t = time.time()
    with lock:
        rc, out = shell.run(f"cmd device_state {arg}")
        if arg.startswith("state "):
            state["override"] = arg != "state reset"
    return rc, out, (time.time() - t) * 1000


def reset(reason):
    rc, out, ms = device_state("state reset")
    r = adb("shell", "dumpsys device_state | grep 'Override Request active'")
    say(f"RESET ({reason}) rc={rc} {ms:.0f} ms; {r.stdout.strip() or 'no override line'}")


def send(conn, text):
    try:
        conn.sendall((text + "\n").encode())
        return True
    except OSError:
        return False


def handle_app(conn):
    """Reads the app's commands until it disconnects."""
    buf = b""
    while True:
        try:
            chunk = conn.recv(65536)
        except OSError:
            break
        if not chunk:
            break
        buf += chunk
        while b"\n" in buf:
            raw, buf = buf.split(b"\n", 1)
            line = raw.decode(errors="replace")
            if line == "PING":
                state["last_ping"] = time.time()
            elif line.startswith("NOTE "):
                say(f"APP {line[5:]}")
            elif line.startswith("RUN "):
                _, rid, arg = line.split(" ", 2)
                rc, out, ms = device_state(arg)
                say(f"RUN {arg} -> rc={rc} ({ms:.0f} ms) {out[:120]!r}")
                esc = out.replace("\\", "\\\\").replace("\n", "\\n")
                send(conn, f"DONE {rid} {rc} {esc}")


def live_lines(conn, stop):
    """Streams the phone's filtered fold log to the app."""
    started = time.time() - 0.5
    proc = subprocess.Popen([ADB, "-s", args.serial, "logcat", "-v", "epoch", "-T", "1", "-e", REGEX, *TAGS],
                            stdout=subprocess.PIPE)
    buf = b""
    try:
        while not stop.is_set():
            ready, _, _ = select.select([proc.stdout], [], [], 0.05)
            if not ready:
                continue
            chunk = os.read(proc.stdout.fileno(), 65536)
            if not chunk:
                say("logcat ended")
                break
            buf += chunk
            while b"\n" in buf:
                raw, buf = buf.split(b"\n", 1)
                line = raw.decode(errors="replace")
                m = STAMP.match(line)
                if not m or float(m.group(1)) < started:
                    continue
                if a := ANGLE.search(line):
                    say(f"angle {a.group(1)}")
                if not send(conn, "LOG " + line.strip()):
                    return
    finally:
        proc.terminate()


def replay_lines(conn, stop):
    """Replays a recorded logcat file with its real timing; optionally moves the emulator's hinge along."""
    rows = []
    src = {}
    for line in open(args.replay, errors="replace"):
        m = STAMP.match(line)
        if not m or not re.search(REGEX, line):
            continue
        t = float(m.group(1))
        if (args.start and t < args.start) or (args.end and t > args.end):
            continue
        if c := COMMIT_ID.search(line):
            src[int(c.group(2))] = c.group(4)
        rows.append((t, line.strip()))
    # Map the recording's state ids (Samsung's) to this device's ids by name.
    rc, out, _ = device_state("print-states")
    dst = {name: int(i) for i, name in re.findall(r"identifier=(\d+), name='([A-Z_]+)'", out)}

    def translate(line):
        line = COMMIT_ID.sub(lambda m: f"{m.group(1)}{dst.get(m.group(4), m.group(2))}{m.group(3)}", line)
        return POLICY_ID.sub(lambda m: m.group(1) + str(dst.get(src.get(int(m.group(2)), ""), m.group(2))) +
                             m.group(3) + str(dst.get(src.get(int(m.group(4)), ""), m.group(4))), line)

    if args.drive_emulator:
        adb("emu", "sensor", "set", "hinge-angle0", "0")
    say(f"replaying {len(rows)} lines from {args.replay} at {args.speed}x; ids {src} -> {dst}")
    time.sleep(2.0)
    t0, w0 = rows[0][0], time.time()
    for t, line in rows:
        wait = (t - t0) / args.speed - (time.time() - w0)
        if stop.wait(max(0.0, wait)):
            return
        if a := ANGLE.search(line):
            say(f"angle {a.group(1)} (replay)")
            if args.drive_emulator:
                threading.Thread(target=adb, args=("emu", "sensor", "set", "hinge-angle0", a.group(1)), daemon=True).start()
        if not send(conn, "LOG " + translate(line)):
            return
    say("replay finished")


def watchdog(stop):
    while not stop.wait(0.5):
        if state["override"] and time.time() - state["last_ping"] > HEARTBEAT_S:
            reset("the app stopped answering")


def main():
    global args, log_file, shell
    p = argparse.ArgumentParser()
    p.add_argument("serial")
    p.add_argument("logfile")
    p.add_argument("--port", type=int, default=PORT)
    p.add_argument("--replay")
    p.add_argument("--from", dest="start", type=float)
    p.add_argument("--to", dest="end", type=float)
    p.add_argument("--speed", type=float, default=1.0)
    p.add_argument("--drive-emulator", action="store_true")
    args = p.parse_args()
    log_file = open(args.logfile, "a", buffering=1)
    shell = Shell()

    def stop_now(*_):
        raise SystemExit(0)

    signal.signal(signal.SIGTERM, stop_now)
    signal.signal(signal.SIGINT, stop_now)

    r = adb("reverse", f"tcp:{args.port}", f"tcp:{args.port}")
    say(f"adb reverse tcp:{args.port}: rc={r.returncode} {r.stderr.strip()}")
    server = socket.socket()
    server.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    server.bind(("127.0.0.1", args.port))
    server.listen(1)
    say(f"waiting for Foldate on port {args.port} ({'replay' if args.replay else 'live'})")
    try:
        while True:
            conn, _ = server.accept()
            conn.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
            state["last_ping"] = time.time()
            say("Foldate connected")
            mode = "replay" if args.replay else "live"
            send(conn, f"HELLO foldate-bridge 1 {args.serial} {mode}")
            stop = threading.Event()
            feeder = threading.Thread(target=replay_lines if args.replay else live_lines, args=(conn, stop), daemon=True)
            dog = threading.Thread(target=watchdog, args=(stop,), daemon=True)
            feeder.start()
            dog.start()
            handle_app(conn)
            stop.set()
            conn.close()
            say("Foldate disconnected")
            if state["override"]:
                reset("the app disconnected")
    finally:
        reset("bridge exit")
        adb("reverse", "--remove", f"tcp:{args.port}")
        server.close()


if __name__ == "__main__":
    main()
