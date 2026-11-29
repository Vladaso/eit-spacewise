#!/usr/bin/env bash
# Build the scan server environment from scratch in this folder (Linux/WSL2 x86-64, NVIDIA driver with CUDA 12.x).
# Creates .venv (Python 3.12 via uv), installs requirements.txt, clones Depth Anything 3 at a pinned commit into
# third_party/ and downloads both checkpoints into models/ckpt/ (~2.8 GB). About 11 GB of downloads in total.
# Re-running is safe: finished steps are skipped.
set -euo pipefail
PROJ="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$PROJ"

DA3_REPO=https://github.com/ByteDance-Seed/Depth-Anything-3
DA3_COMMIT=3d835ec1a5802d64a8b8b15f817a1ab54809bfe4
UV="$(command -v uv || echo "$HOME/.local/bin/uv")"
[ -x "$UV" ] || { echo "uv not found: install it with  curl -LsSf https://astral.sh/uv/install.sh | sh"; exit 1; }

echo "[1/4] Python venv (.venv)"
[ -x .venv/bin/python ] || "$UV" venv .venv --python 3.12

echo "[2/4] Python packages (torch cu128 + pinned requirements)"
"$UV" pip install --python .venv/bin/python --index-strategy unsafe-best-match -r requirements.txt

echo "[3/4] Depth Anything 3 at $DA3_COMMIT"
if [ ! -d third_party/Depth-Anything-3/.git ]; then
  mkdir -p third_party
  git clone "$DA3_REPO" third_party/Depth-Anything-3
fi
git -C third_party/Depth-Anything-3 checkout --quiet "$DA3_COMMIT"
# --no-deps: eitscan talks to DepthAnything3Net directly and never imports depth_anything_3.api, so the declared
# extras (evo, moviepy, pycolmap, xformers, ...) are not needed.
"$UV" pip install --python .venv/bin/python --no-deps -e third_party/Depth-Anything-3

echo "[4/4] model checkpoints (models/ckpt/)"
HF_HOME="$PROJ/models" .venv/bin/python -c "
from eitscan.da3 import ensure_checkpoint
for name in ('da3-large', 'da3metric-large'):
    print(name, ensure_checkpoint(name))
"

[ -f config.local.sh ] || { cp config.example.sh config.local.sh; echo "created config.local.sh (edit EITSCAN_PUBLIC_URL for phone access)"; }
echo "done. Start the server with scripts/start.sh"
