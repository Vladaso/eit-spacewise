#!/usr/bin/env bash
# Stop the eit-scan server.
source "$(dirname "$0")/common.sh"
stopped=0
if [ -f "$PIDFILE" ]; then
  pid=$(cat "$PIDFILE")
  if kill -0 "$pid" 2>/dev/null; then kill "$pid" 2>/dev/null && stopped=1; fi
fi
# any leftover uvicorn of this app (e.g. started by hand)
pkill -f "uvicorn eitscan.server:app" 2>/dev/null && stopped=1
for i in $(seq 1 20); do
  if ! pgrep -f "uvicorn eitscan.server:app" >/dev/null; then break; fi
  sleep 0.5
done
pgrep -f "uvicorn eitscan.server:app" >/dev/null && { echo "still running, sending SIGKILL"; pkill -9 -f "uvicorn eitscan.server:app"; }
rm -f "$PIDFILE"
[ "$stopped" = 1 ] && echo "stopped" || echo "was not running"
