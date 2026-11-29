# shared by the scripts; sourced, not executed
PROJ="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
# machine-specific settings (git-ignored; template: config.example.sh)
# shellcheck source=/dev/null
[ -f "$PROJ/config.local.sh" ] && source "$PROJ/config.local.sh"
export EITSCAN_HOST="${EITSCAN_HOST:-127.0.0.1}"
export EITSCAN_PORT="${EITSCAN_PORT:-8787}"
export EITSCAN_PUBLIC_URL="${EITSCAN_PUBLIC_URL:-}"
export EITSCAN_PUBLIC_RESOLVE_IP="${EITSCAN_PUBLIC_RESOLVE_IP:-}"
export HF_HOME="$PROJ/models"
export PYTHONUNBUFFERED=1
PY="$PROJ/.venv/bin/python"
PORT="$EITSCAN_PORT"
HOST="$EITSCAN_HOST"
URL="http://$HOST:$PORT"
LOG="$PROJ/logs/server.log"
PIDFILE="$PROJ/logs/server.pid"
mkdir -p "$PROJ/logs" "$PROJ/runs"
health() { curl -s -m 3 "$URL/health" 2>/dev/null; }
