#!/usr/bin/env bash
# Rebuilds docs/media/*.gif from the running demo (start it with scripts/demo.sh first).
#   scripts/media/make-gifs.sh
# Needs ffmpeg (brew install ffmpeg), Pillow (pip install pillow) and the frontend's Playwright browsers
# (cd finflow-frontend && npx playwright install chromium).
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
STATE="${FINFLOW_DEMO_DIR:-${TMPDIR:-/tmp}/finflow-demo}"; STATE="${STATE%/}"
[[ -f "$STATE/demo.env" ]] || { echo "Start the demo first: scripts/demo.sh" >&2; exit 1; }
command -v ffmpeg >/dev/null || { echo "ffmpeg is missing. On macOS: brew install ffmpeg" >&2; exit 1; }
# shellcheck disable=SC1091
source "$STATE/demo.env"
OUT="$(mktemp -d)"; trap 'rm -rf "$OUT"' EXIT
mkdir -p "$ROOT/docs/media"

echo "Dashboard: recording with Playwright"
(cd "$ROOT/finflow-frontend" && DEMO_WEB_URL="$DEMO_WEB_URL" DEMO_EMAIL="$DEMO_EMAIL" DEMO_PASSWORD="$DEMO_PASSWORD" \
  MEDIA_OUT="$OUT" npx playwright test -c media/playwright.config.ts)
ffmpeg -v error -y -ss 0.7 -i "$(find "$OUT" -name video.webm | head -1)" \
  -vf "fps=8,scale=960:-1:flags=lanczos,split[a][b];[a]palettegen=max_colors=96:stats_mode=diff[p];[b][p]paletteuse=dither=bayer:bayer_scale=4:diff_mode=rectangle" \
  "$ROOT/docs/media/dashboard.gif"

echo "Terminal: running the walkthrough and rendering it"
python3 -I "$ROOT/scripts/media/terminal-gif.py" "$ROOT/docs/media/terminal-walkthrough.gif"
ls -l "$ROOT"/docs/media/*.gif
