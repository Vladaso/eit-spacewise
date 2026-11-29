#!/usr/bin/env bash
# Rebuild the demo samples (video.mp4, thumb.jpg, gt.json) from Google Objectron.
# The mp4 files are git-ignored, so run this once after a fresh clone (needs network, ~60 MB).
#
#   samples/_tools/build_samples.sh [SAMPLES_DIR]      (default: the samples/ dir containing this script)
#
# Environment overrides:
#   RAW_DIR   where originals are kept            (default: SAMPLES_DIR/_raw)
#   WORK_DIR  protoc output / scratch             (default: /tmp/eit-scan-samples-work)
#   PY        python command with protobuf, grpcio-tools, imageio-ffmpeg, numpy, pillow available
#             (default: uv run --with ... python)  -- uv: https://docs.astral.sh/uv/
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
SAMPLES_DIR="${1:-$(dirname "$HERE")}"
RAW_DIR="${RAW_DIR:-$SAMPLES_DIR/_raw}"
WORK_DIR="${WORK_DIR:-/tmp/eit-scan-samples-work}"
UV="${UV:-$HOME/.local/bin/uv}"
PY="${PY:-$UV run --quiet --with protobuf --with grpcio-tools --with imageio-ffmpeg --with numpy --with pillow python}"

# id -> Objectron sequence (class/batch/n)
SAMPLES=(
  "chair-1:chair/batch-24/14"
  "chair-2:chair/batch-7/10"
  "chair-3:chair/batch-13/44"
)
SCHEMA_URL=https://raw.githubusercontent.com/google-research-datasets/Objectron/master/objectron/schema
BASE=https://storage.googleapis.com/objectron

mkdir -p "$RAW_DIR/schema" "$WORK_DIR/pb"

echo "== proto schema"
for f in annotation_data.proto object.proto a_r_capture_metadata.proto; do
  [ -s "$RAW_DIR/schema/$f" ] || curl -fsS -m 120 -o "$RAW_DIR/schema/$f" "$SCHEMA_URL/$f"
done
$PY -m grpc_tools.protoc -I "$RAW_DIR/schema" --python_out="$WORK_DIR/pb" \
    annotation_data.proto object.proto a_r_capture_metadata.proto
FFMPEG="$($PY -c 'import imageio_ffmpeg; print(imageio_ffmpeg.get_ffmpeg_exe())')"
echo "ffmpeg: $FFMPEG"

for pair in "${SAMPLES[@]}"; do
  id="${pair%%:*}"; seq="${pair#*:}"; raw="$RAW_DIR/$(echo "$seq" | tr '/' '_')"
  out="$SAMPLES_DIR/$id"
  mkdir -p "$raw" "$out"
  echo "== $id  <-  $seq"
  [ -s "$raw/video.MOV" ]         || curl -fsS -m 900 -o "$raw/video.MOV" "$BASE/videos/$seq/video.MOV"
  [ -s "$raw/annotation.pbdata" ] || curl -fsS -m 300 -o "$raw/annotation.pbdata" "$BASE/annotations/$seq.pbdata"

  # ffmpeg applies the display-matrix rotation itself, so the output is upright with no rotation tag.
  "$FFMPEG" -hide_banner -loglevel error -y -i "$raw/video.MOV" \
      -vf "scale=w='if(gte(iw,ih),720,-2)':h='if(gte(iw,ih),-2,720)'" \
      -c:v libx264 -preset medium -crf 20 -pix_fmt yuv420p -movflags +faststart -an "$out/video.mp4"
  # (bare `ffmpeg -i` exits 1 by design; `|| true` keeps pipefail from aborting the probe)
  dur="$({ "$FFMPEG" -hide_banner -i "$out/video.mp4" 2>&1 || true; } | grep -oP 'Duration: \K[0-9:.]+' | awk -F: '{print $1*3600+$2*60+$3}')"
  mid="$(awk -v d="$dur" 'BEGIN{printf "%.2f", d*0.5}')"
  "$FFMPEG" -hide_banner -loglevel error -y -ss "$mid" -i "$out/video.mp4" -frames:v 1 \
      -vf "scale=w='if(gte(iw,ih),480,-2)':h='if(gte(iw,ih),-2,480)'" -q:v 3 "$out/thumb.jpg"
  $PY -I "$HERE/objectron_gt.py" "$raw/annotation.pbdata" --pb-dir "$WORK_DIR/pb" --seq "$seq" --out "$out/gt.json"
  ls -l "$out" | sed 's/^/   /'
done
echo "done. manifest.json is hand-maintained; check gt_dims_cm against <id>/gt.json if sequences changed."
