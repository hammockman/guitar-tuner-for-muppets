#!/usr/bin/env bash
# Keep adb connected to the phone over Wi-Fi, reconnecting whenever it drops.
#
# One-time setup after each phone reboot: turn on Wireless debugging, wait for
# `adb devices` to list the phone, then run:  adb tcpip 5555
#
# Usage:  scripts/phone-link.sh <phone-ip> [logfile]
#   With a logfile, also appends the tuner app's log output to it.

if [ -z "$1" ]; then
    echo "usage: $0 <phone-ip>[:port] [logfile]" >&2
    exit 1
fi
PHONE="$1"
case "$PHONE" in *:*) ;; *) PHONE="$PHONE:5555" ;; esac
LOG="$2"

connected() { [ "$(adb -s "$PHONE" get-state 2>/dev/null)" = device ]; }

logger_pid=""
while true; do
    if ! connected; then
        [ -n "$logger_pid" ] && kill "$logger_pid" 2>/dev/null && logger_pid=""
        adb disconnect "$PHONE" >/dev/null 2>&1
        if adb connect "$PHONE" 2>&1 | grep -q "connected to"; then
            echo "$(date +%T) connected to $PHONE"
        fi
    fi
    if connected && [ -n "$LOG" ] && ! kill -0 "$logger_pid" 2>/dev/null; then
        adb -s "$PHONE" logcat -v time -T 1 -s MuppetTuner:* AndroidRuntime:E >> "$LOG" 2>&1 &
        logger_pid=$!
    fi
    sleep 3
done
