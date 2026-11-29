#!/usr/bin/env bash
# Start the eit-scan server detached (idempotent) and wait until the model is loaded.
set -u
source "$(dirname "$0")/common.sh"
if h=$(health) && [ -n "$h" ]; then
  echo "already running at $URL"; echo "$h"; exit 0
fi
cd "$PROJ"
echo "starting uvicorn on $URL (log: $LOG)"
setsid nohup "$PROJ/.venv/bin/uvicorn" eitscan.server:app --host "$HOST" --port "$PORT" --workers 1 --log-level info \
  >> "$LOG" 2>&1 < /dev/null &
echo $! > "$PIDFILE"
for i in $(seq 1 60); do
  sleep 1
  if h=$(health) && [ -n "$h" ]; then break; fi
  if ! kill -0 "$(cat "$PIDFILE")" 2>/dev/null; then echo "server died, see $LOG"; tail -20 "$LOG"; exit 1; fi
done
echo "server up; waiting for the model..."
for i in $(seq 1 180); do
  h=$(health)
  if echo "$h" | grep -q '"model_loaded":true'; then echo "model loaded"; echo "$h"; exit 0; fi
  if echo "$h" | grep -q '"model_error":"[^n]'; then echo "MODEL ERROR:"; echo "$h"; tail -30 "$LOG"; exit 1; fi
  sleep 1
done
echo "timeout waiting for the model; last health: $(health)"; exit 1
