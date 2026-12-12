#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Foldate Phase 0 device spikes (see PLAN.md, section 11).
# Run on your computer with the phone connected over USB or Wireless debugging.
#
#   tools/spike/phase0.sh info              0.1  model, build, displays, device states (read-only)
#   tools/spike/phase0.sh app <pkg>         facts for one app (read-only)
#   tools/spike/phase0.sh compat <pkg>      0.3  try aspect-ratio overrides on one app, one at a time
#   tools/spike/phase0.sh reset <pkg>       undo every compat override on one app
#   tools/spike/phase0.sh labs              0.5  look for the "Multi window for all apps" setting key
#   tools/spike/phase0.sh hinge             0.8  hinge sensor and device-state details (read-only)
#   tools/spike/phase0.sh anim              0.10 show the current animation scales (read-only)
#   tools/spike/phase0.sh unfold-log        0.8/0.9 capture system logs around one unfold
#
# Answers are appended to docs/phase0-log.md. Copy the conclusions into docs/phase0-results.md.

set -euo pipefail

ADB="${ADB:-$HOME/Library/Android/sdk/platform-tools/adb}"
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
LOG="$ROOT/docs/phase0-log.md"
PKG_RE='^[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z0-9_]+)+$'

die() { echo "error: $*" >&2; exit 1; }
sh_() { "$ADB" shell "$@"; }
log() { printf '%s\n' "$*" >> "$LOG"; }
heading() { echo; echo "== $* =="; }

need_device() {
  [[ -x "$ADB" ]] || die "adb not found at $ADB (set ADB=/path/to/adb)"
  local n
  n=$("$ADB" devices | awk 'NR>1 && $2=="device"' | wc -l | tr -d ' ')
  [[ "$n" == "1" ]] || die "expected exactly one connected device, found $n. Run: $ADB devices"
}

need_pkg() {
  [[ -n "${1:-}" && "$1" =~ $PKG_RE ]] || die "give a package name, e.g. com.ubercab"
  sh_ pm path "$1" >/dev/null 2>&1 || die "$1 isn't installed"
}

relaunch() {
  sh_ am force-stop "$1"
  sh_ monkey -p "$1" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1 || true
}

ask() {
  local reply
  read -r -p "$1 " reply
  printf '%s' "$reply"
}

cmd_info() {
  heading "Device"
  for p in ro.product.manufacturer ro.product.model ro.product.device ro.build.version.release \
           ro.build.version.sdk ro.build.version.oneui ro.build.display.id; do
    printf '%-28s %s\n' "$p" "$(sh_ getprop "$p" | tr -d '\r')"
  done
  heading "Window size and density (current screen)"
  sh_ wm size; sh_ wm density
  heading "Displays"
  sh_ dumpsys display | grep -E "DisplayDeviceInfo\{|mDisplayId=|uniqueId=" | head -20 || true
  heading "Device states"
  sh_ cmd device_state print-states 2>/dev/null || echo "(cmd device_state not available)"
  sh_ cmd device_state state 2>/dev/null || true
  echo
  echo "Run this once folded and once unfolded. Paste both into docs/phase0-results.md (0.1)."
  log "## info $(date '+%Y-%m-%d %H:%M')"
  log "- model: $(sh_ getprop ro.product.model | tr -d '\r'), build: $(sh_ getprop ro.build.display.id | tr -d '\r'), size: $(sh_ wm size | tr -d '\r' | tail -1)"
}

cmd_app() {
  need_pkg "${1:-}"
  heading "$1"
  sh_ dumpsys package "$1" | grep -E "versionName=|targetSdk=|minSdk=|category=|resizeMode=|screenOrientation" | sort -u | head -20 || true
  heading "Launcher activity"
  sh_ cmd package resolve-activity --brief -c android.intent.category.LAUNCHER "$1" | tail -1
}

# Each experiment is one set of compat changes. They're applied one at a time and reset after each.
EXPERIMENTS=(
  "A fill-the-screen override|OVERRIDE_ANY_ORIENTATION_TO_USER"
  "B force resizable + fill|FORCE_RESIZE_APP OVERRIDE_ANY_ORIENTATION_TO_USER"
  "C Android 16 big-screen rules for an older app|UNIVERSAL_RESIZABLE_BY_DEFAULT"
)

cmd_compat() {
  need_pkg "${1:-}"
  local pkg="$1"
  echo "This changes how $pkg is displayed, one experiment at a time, and resets it after each."
  echo "Have the phone UNFOLDED. The app will be closed and reopened for each experiment."
  [[ "$(ask "Continue? [y/N]")" == "y" ]] || exit 0
  log "## compat $pkg $(date '+%Y-%m-%d %H:%M') ($(sh_ getprop ro.product.model | tr -d '\r'))"

  relaunch "$pkg"
  log "- baseline: $(ask "Baseline: how does it look? [f]ills / [b]oxed / [s]tretched or broken:")"

  for exp in "${EXPERIMENTS[@]}"; do
    local name="${exp%%|*}" changes="${exp#*|}" out ok=1
    heading "Experiment $name"
    for c in $changes; do
      out=$(sh_ am compat enable "$c" "$pkg" 2>&1 | tr -d '\r') || ok=0
      echo "am compat enable $c: $out"
      if [[ "$out" == *rror* || "$out" == *xception* || "$out" == *annot* ]]; then ok=0; fi
    done
    if [[ $ok == 1 ]]; then
      relaunch "$pkg"
      local r1 r2 r3
      r1=$(ask "Unfolded: [f]ills / [b]oxed / [s]tretched or broken:")
      r2=$(ask "Fold and unfold again. Still the same? [y/n]:")
      r3=$(ask "Notes (Enter to skip):")
      log "- $name ($changes): $r1, survives fold: $r2 ${r3:+, $r3}"
    else
      log "- $name ($changes): rejected by the system"
    fi
    sh_ am compat reset-all "$pkg" >/dev/null 2>&1 || true
  done

  relaunch "$pkg"
  echo
  echo "All overrides on $pkg are reset. To test whether one survives a reboot, enable it by hand:"
  echo "  $ADB shell am compat enable OVERRIDE_ANY_ORIENTATION_TO_USER $pkg"
  echo "then reboot, check, and run: tools/spike/phase0.sh reset $pkg"
}

cmd_reset() {
  need_pkg "${1:-}"
  sh_ am compat reset-all "$1"
  sh_ am force-stop "$1"
  echo "Reset every compat override on $1."
}

cmd_labs() {
  heading "Settings keys that might be the Labs switch"
  echo "Turn Settings > Advanced features > Labs > Multi window for all apps OFF, then press Enter."
  read -r _
  local before after
  before=$(for ns in global secure system; do sh_ settings list "$ns" | sed "s/^/$ns:/"; done | tr -d '\r' | sort)
  echo "Now turn it ON, then press Enter."
  read -r _
  after=$(for ns in global secure system; do sh_ settings list "$ns" | sed "s/^/$ns:/"; done | tr -d '\r' | sort)
  local changes
  # diff exits 1 when files differ; don't let pipefail turn that into "no change".
  changes=$({ diff <(echo "$before") <(echo "$after") || true; } | grep -E '^[<>]' || true)
  heading "Changed keys"
  echo "${changes:-(nothing changed in settings: Samsung may store it elsewhere)}"
  log "## labs $(date '+%Y-%m-%d %H:%M')"
  log '```'
  log "${changes:-(no change)}"
  log '```'
}

cmd_hinge() {
  heading "Hinge sensors"
  sh_ dumpsys sensorservice | grep -i -E "hinge|angle" | head -20 || echo "(none listed)"
  heading "Device state service"
  sh_ dumpsys device_state | head -40 || true
}

cmd_anim() {
  for k in window_animation_scale transition_animation_scale animator_duration_scale; do
    printf '%-28s %s\n' "$k" "$(sh_ settings get global "$k" | tr -d '\r')"
  done
}

cmd_unfold_log() {
  local dir="$ROOT/docs/spike-logs" f
  mkdir -p "$dir"
  f="$dir/unfold-$(date '+%Y%m%d-%H%M%S').txt"
  echo "Fold the phone with an app open on the cover screen, then press Enter."
  read -r _
  "$ADB" logcat -c
  echo "Now unfold it, wait 3 seconds, then press Enter."
  read -r _
  "$ADB" logcat -d -v epoch -b main,system,events \
    | grep -i -E "device_?state|DisplayPowerController|DisplayManagerService|screen_toggled|wm_|Displayed |ActivityTaskManager|Unfold|Fold|hinge" \
    > "$f" || true
  echo "Saved $(wc -l < "$f" | tr -d ' ') lines to $f"
  echo "Look for: the device-state change, the inner display turning on, and the app's 'Displayed' line."
}

need_device
case "${1:-}" in
  info) cmd_info ;;
  app) cmd_app "${2:-}" ;;
  compat) cmd_compat "${2:-}" ;;
  reset) cmd_reset "${2:-}" ;;
  labs) cmd_labs ;;
  hinge) cmd_hinge ;;
  anim) cmd_anim ;;
  unfold-log) cmd_unfold_log ;;
  *) sed -n '2,15p' "$0"; exit 1 ;;
esac
