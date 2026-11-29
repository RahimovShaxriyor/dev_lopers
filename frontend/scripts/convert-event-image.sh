#!/usr/bin/env bash
# One-off helper: turns one source photo into the event image set of the poster (public/images/events).
#
#   scripts/convert-event-image.sh <source.jpg|png> <slug> [focusY]
#
# Writes (EXIF/GPS stripped - cwebp copies no metadata by default):
#   <slug>-card.webp   4:5   800x1000   card of the list           (<= 120 KB)
#   <slug>-cover.webp  16:9  1920x1080  hero of the event page     (<= 250 KB)
#   <slug>-sm.webp     4:5   400x500    small card / phone          (<= 40 KB)
#   <slug>-blur.webp   4:5   20x25      tiny low-res placeholder while the real image loads (a few hundred
#                                       bytes; not blurred itself - show it stretched with a CSS blur filter)
#
# focusY (0..1, default 0.5): which part of the photo stays when the 16:9 or 4:5 crop cuts its height
# (0 = keep the top, 1 = keep the bottom). The width is always cropped around the centre.
#
# Needs cwebp (brew install webp) and sips (macOS). Nothing is added to package.json: the app only serves the
# ready files. New photos: add the files and a line to public/images/events/CREDITS.md.
set -euo pipefail

if [[ $# -lt 2 ]]; then
  echo "usage: $0 <source image> <slug> [focusY 0..1]" >&2
  exit 2
fi
SRC=$1
[[ "$SRC" == -* ]] && SRC=./$SRC # a file name starting with "-" is not an option of sips/cwebp
SLUG=$2
FOCUS_Y=${3:-0.5}
if [[ ! "$SLUG" =~ ^[a-z0-9]+(-[a-z0-9]+)*$ ]]; then
  echo "slug must be lowercase latin letters, digits and dashes: $SLUG" >&2
  exit 2
fi
if ! awk -v f="$FOCUS_Y" 'BEGIN { exit !(f ~ /^(0(\.[0-9]+)?|1(\.0+)?)$/) }'; then
  echo "focusY must be a number from 0 to 1: $FOCUS_Y" >&2
  exit 2
fi
# cwebp and sips -g pixelWidth ignore the EXIF orientation: a rotated phone photo would come out sideways
ORIENTATION=$(sips -g orientation "$SRC" | awk '/orientation/ {print $2}')
if [[ -n "$ORIENTATION" && "$ORIENTATION" != "1" && "$ORIENTATION" != "<nil>" ]]; then
  echo "the photo has EXIF orientation $ORIENTATION: save it rotated first (e.g. export from Preview), then retry" >&2
  exit 2
fi
OUT_DIR=$(cd "$(dirname "$0")/.." && pwd)/public/images/events
mkdir -p "$OUT_DIR"

W=$(sips -g pixelWidth "$SRC" | awk '/pixelWidth/ {print $2}')
H=$(sips -g pixelHeight "$SRC" | awk '/pixelHeight/ {print $2}')

# crop box of aspect AW:AH inside the W x H source -> "x y w h"
crop_box() {
  awk -v W="$W" -v H="$H" -v aw="$1" -v ah="$2" -v fy="$FOCUS_Y" 'BEGIN {
    cw = W; ch = int(W * ah / aw);
    if (ch > H) { ch = H; cw = int(H * aw / ah); }
    x = int((W - cw) / 2);
    y = int((H - ch) * fy);
    print x, y, cw, ch;
  }'
}

# encode with the highest quality (from 82 down) that fits the size limit
encode() {
  local box=$1 width=$2 height=$3 limit=$4 out=$5 q
  for q in 82 76 70 64 58 52 46; do
    # shellcheck disable=SC2086 # box is "x y w h"
    cwebp -quiet -metadata none -q "$q" -m 6 -sharp_yuv -crop $box -resize "$width" "$height" "$SRC" -o "$out"
    if (( $(wc -c < "$out") <= limit )); then
      return 0
    fi
  done
  echo "warning: $out is larger than $limit bytes even at q=$q" >&2
}

CARD_BOX=$(crop_box 4 5)
COVER_BOX=$(crop_box 16 9)
# a crop smaller than the output is stretched (soft image): say so, the files are still written
read -r _ _ CARD_W _ <<< "$CARD_BOX"
read -r _ _ COVER_W _ <<< "$COVER_BOX"
if (( CARD_W < 800 || COVER_W < 1920 )); then
  echo "warning: $SRC is too small (${W}x${H}): card crop ${CARD_W}px wide (needs 800), cover ${COVER_W}px (needs 1920) - upscaled" >&2
fi
encode "$CARD_BOX" 800 1000 122880 "$OUT_DIR/$SLUG-card.webp"
encode "$COVER_BOX" 1920 1080 256000 "$OUT_DIR/$SLUG-cover.webp"
encode "$CARD_BOX" 400 500 40960 "$OUT_DIR/$SLUG-sm.webp"
# shellcheck disable=SC2086
cwebp -quiet -metadata none -q 40 -crop $CARD_BOX -resize 20 25 "$SRC" -o "$OUT_DIR/$SLUG-blur.webp"

printf '%s: card %s B, cover %s B, sm %s B, blur %s B\n' "$SLUG" \
  "$(wc -c < "$OUT_DIR/$SLUG-card.webp" | tr -d ' ')" "$(wc -c < "$OUT_DIR/$SLUG-cover.webp" | tr -d ' ')" \
  "$(wc -c < "$OUT_DIR/$SLUG-sm.webp" | tr -d ' ')" "$(wc -c < "$OUT_DIR/$SLUG-blur.webp" | tr -d ' ')"
