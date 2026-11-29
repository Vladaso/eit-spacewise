# Machine-specific settings for the scan server. Copy to config.local.sh (git-ignored) and edit;
# scripts/common.sh sources it. Every value can also be set as an environment variable.

# Address uvicorn binds to. Keep 127.0.0.1 and publish with an HTTPS proxy (e.g. Tailscale Serve).
EITSCAN_HOST=127.0.0.1
EITSCAN_PORT=8787

# HTTPS address the phone opens (shown as QR code in the UI, checked by scripts/status.sh). Empty = none.
# Example with Tailscale Serve: tailscale serve --bg --https=8443 http://127.0.0.1:8787
EITSCAN_PUBLIC_URL=
# EITSCAN_PUBLIC_URL=https://<pc-name>.<tailnet>.ts.net:8443/

# Optional: IP to resolve the public host name to in status.sh (for hosts without MagicDNS, e.g. WSL).
EITSCAN_PUBLIC_RESOLVE_IP=

# Optional server tuning (defaults in eitscan/server.py)
# EITSCAN_FRAMES=16
# EITSCAN_RES=448
# EITSCAN_MAX_UPLOAD_MB=500
