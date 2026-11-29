#!/usr/bin/env bash
# Show server health, GPU memory, the last log lines and (if EITSCAN_PUBLIC_URL is set) the phone route.
source "$(dirname "$0")/common.sh"
echo "== $URL/health"
if h=$(health) && [ -n "$h" ]; then echo "$h" | "$PY" -m json.tool 2>/dev/null || echo "$h"; else echo "server NOT running"; fi
echo "== processes"; pgrep -af "uvicorn eitscan.server:app" || echo "(none)"
SMI=nvidia-smi; [ -x /usr/lib/wsl/lib/nvidia-smi ] && SMI=/usr/lib/wsl/lib/nvidia-smi
echo "== GPU"; "$SMI" --query-gpu=memory.used,memory.total,utilization.gpu --format=csv,noheader 2>/dev/null || echo "nvidia-smi unavailable"
echo "== RAM"; free -m | head -2
echo "== last log lines ($LOG)"; tail -n 15 "$LOG" 2>/dev/null
if [ -z "$EITSCAN_PUBLIC_URL" ]; then
  echo "== phone URL: not configured (EITSCAN_PUBLIC_URL in config.local.sh)   (PC: http://localhost:$PORT)"
  exit 0
fi
echo "== phone URL: $EITSCAN_PUBLIC_URL   (PC: http://localhost:$PORT)"
hostport="${EITSCAN_PUBLIC_URL#*://}"; hostport="${hostport%%/*}"
case "$hostport" in *:*) ;; *) hostport="$hostport:443" ;; esac
resolve=(); [ -n "$EITSCAN_PUBLIC_RESOLVE_IP" ] && resolve=(--resolve "$hostport:$EITSCAN_PUBLIC_RESOLVE_IP")
if curl -fsk -m 10 "${resolve[@]}" "${EITSCAN_PUBLIC_URL%/}/health" >/dev/null; then
  echo "route OK"
else
  echo "ROUTE DOWN - e.g. Tailscale Serve: tailscale serve --bg --https=${hostport##*:} http://127.0.0.1:$PORT"
fi
