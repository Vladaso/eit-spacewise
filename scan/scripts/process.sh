#!/usr/bin/env bash
# CLI fallback: scripts/process.sh <video_or_image_dir> [--known-height-cm N] [--out runs/x] [--gt w,d,h]
source "$(dirname "$0")/common.sh"
[ $# -ge 1 ] || { echo "usage: $0 <video_or_image_dir> [--known-height-cm N] [--out DIR] [--gt w,d,h] [--frames N]"; exit 1; }
cd "$PROJ" && exec "$PY" -m eitscan.cli process "$@"
