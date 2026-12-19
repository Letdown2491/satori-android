#!/usr/bin/env bash
# Phone measurements for #51 and #43, read from outside the app with adb.
#
#   tools/phone-checks.sh info                       phone, Android and app versions
#   tools/phone-checks.sh background <min> <label>   send the app home, sample every minute
#   tools/phone-checks.sh startup [runs]             cold starts, then memory 45 s later
#   tools/phone-checks.sh memory                     memory and threads now
#   tools/phone-checks.sh frames <label>             reset frame stats, wait for Enter, report
#
# PKG picks the build (default: the staging build, which is optimized like a release).
# OUT is where results go. Use a throwaway account for anything that signs or publishes.
# Debug builds are much slower, so don't treat their timings as release results.
set -u

PKG="${PKG:-io.github.letdown2491.satori.android.staging}"
OUT="${OUT:-$HOME/Documents/notes/satori-android/phone-checks}"
ADB="${ADB:-adb}"
command -v "$ADB" >/dev/null || ADB="$HOME/Android/Sdk/platform-tools/adb"

sh_() { "$ADB" shell "$@" | tr -d '\r'; }
pid() { sh_ pidof "$PKG"; }
uid() { sh_ cmd package list packages -U "$PKG" | sed -n "s/^package:$PKG uid://p" | head -1; }

need_app() {
    "$ADB" get-state >/dev/null 2>&1 || { echo "No phone connected."; exit 1; }
    [ -n "$(uid)" ] || { echo "$PKG isn't installed. Set PKG for another build."; exit 1; }
}

log_file() { mkdir -p "$OUT"; echo "$OUT/$(date +%F-%H%M)-$1.txt"; }

info() {
    echo "Phone:    $(sh_ getprop ro.product.model), Android $(sh_ getprop ro.build.version.release)"
    echo "App:      $PKG $(sh_ dumpsys package "$PKG" | sed -n 's/^ *versionName=//p' | head -1)"
    echo "Battery:  $(sh_ dumpsys battery | sed -n 's/^ *level: //p')%, plugged: $(sh_ dumpsys battery | grep -cE 'powered: true')"
    echo "Time:     $(date '+%F %T')"
    echo "Record by hand: account size, whether Tor is on, and whether audio is playing."
}

# Bytes the app has received and sent on all networks, as "rx tx" in KB, since Android began counting.
traffic() {
    sh_ "dumpsys netstats --poll >/dev/null; dumpsys netstats detail" | awk -v u="$1" '
        /uid=/ { mine = ($0 ~ "uid=" u " " && $0 ~ /tag=0x0/) }
        mine && /rb=/ { for (i = 1; i <= NF; i++) { split($i, a, "="); if (a[1] == "rb") r += a[2]; if (a[1] == "tb") t += a[2] } }
        END { printf "%d %d", r / 1024, t / 1024 }'
}

# CPU time in seconds (user + system), threads, open TCP sockets, and whether Android froze it.
sample() {
    local p u ticks hz threads tcp frozen rx tx
    p=$(pid)
    if [ -z "$p" ]; then printf '%s  not running\n' "$(date +%T)"; return; fi
    u=$(uid)
    ticks=$(sh_ cat "/proc/$p/stat" | awk '{print $14 + $15}')
    hz=$(sh_ getconf CLK_TCK 2>/dev/null); hz=${hz:-100}
    threads=$(sh_ ls "/proc/$p/task" | wc -l)
    # Column 8 of /proc/net/tcp* is the owning uid; state 01 is established.
    tcp=$(sh_ cat /proc/net/tcp /proc/net/tcp6 2>/dev/null | awk -v u="$u" '$8 == u && $4 == "01"' | wc -l)
    frozen=$(sh_ dumpsys activity processes "$PKG" 2>/dev/null | grep -cE 'isFrozen=true|frozen=true')
    read -r rx tx <<<"$(traffic "$u")"
    printf '%s  cpu %6.1f s  threads %4s  tcp %3s  rx %7s KB  tx %7s KB  frozen %s\n' \
        "$(date +%T)" "$(echo "$ticks $hz" | awk '{print $1 / $2}')" "$threads" "$tcp" "$rx" "$tx" "$([ "$frozen" -gt 0 ] && echo yes || echo no)"
}

# Network and CPU use for the app alone since the battery stats were reset. Tor runs as its own
# process, so it has its own CPU line here and isn't in the samples above.
battery_report() {
    sh_ dumpsys batterystats "$PKG" | awk '/^  u0a[0-9]+:/ { f = 1 } /^Per process state/ { f = 0 } f' |
        grep -iE 'cpu|network:|wake lock|foreground service|Proc ' | head -40
}

background() {
    local minutes="${1:?minutes}" label="${2:?label, e.g. tor-on}" file
    need_app
    file=$(log_file "background-$label")
    {
        info
        echo "Test:     $minutes minutes in the background ($label)"
        echo
    } | tee "$file"
    sh_ dumpsys batterystats --reset >/dev/null
    sh_ input keyevent KEYCODE_HOME
    echo "The app is in the background. Lock the phone and unplug it now if this run needs that." | tee -a "$file"
    for ((i = 0; i <= minutes; i++)); do
        sample | tee -a "$file"
        [ "$i" -lt "$minutes" ] && sleep 60
    done
    { echo; echo "Battery stats since the start:"; battery_report; } | tee -a "$file"
    echo "Saved to $file"
}

startup() {
    local runs="${1:-3}" file
    need_app
    file=$(log_file startup)
    info | tee "$file"
    for ((i = 1; i <= runs; i++)); do
        sh_ am force-stop "$PKG"
        sleep 2
        sh_ am start -W -n "$PKG/io.github.letdown2491.satori.MainActivity" | grep -E 'TotalTime|WaitTime' | tee -a "$file"
        sleep 45
        echo "  45 s later: $(sh_ dumpsys meminfo "$PKG" | sed -n 's/^ *TOTAL PSS: *\([0-9]*\).*/PSS \1 KB/p' | head -1), $(sample)" | tee -a "$file"
    done
    echo "Saved to $file"
}

memory() {
    need_app
    sh_ dumpsys meminfo "$PKG" | grep -E 'TOTAL PSS|Java Heap|Native Heap|Graphics|Views:|Activities:'
    sample
}

frames() {
    local label="${1:?label, e.g. home-scroll}" file
    need_app
    file=$(log_file "frames-$label")
    sh_ dumpsys gfxinfo "$PKG" reset >/dev/null
    read -r -p "Do the test on the phone ($label), then press Enter. "
    { info; echo; sh_ dumpsys gfxinfo "$PKG" | grep -E 'Total frames|Janky|percentile'; } | tee "$file"
    echo "Saved to $file"
}

case "${1:-}" in
    info) need_app; info ;;
    background) shift; background "$@" ;;
    startup) shift; startup "$@" ;;
    memory) memory ;;
    frames) shift; frames "$@" ;;
    *) sed -n '2,13p' "$0"; exit 1 ;;
esac
