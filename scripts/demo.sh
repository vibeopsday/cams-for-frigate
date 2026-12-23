#!/usr/bin/env bash
# Demo Frigate server with five freely licensed clips as cameras (demo/README.md).
#   scripts/demo.sh up      fetch + convert the clips if missing, start the server, print how to log in
#   scripts/demo.sh down    stop and remove the container (recordings stay in .cache/demo/media)
#   scripts/demo.sh clean   down, then delete .cache/demo (clips, recordings, generated password)
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
set -a; . "$ROOT/demo/demo.env"; set +a
DEMO="$ROOT/.cache/demo"
CLIPS="$DEMO/clips"
compose() { docker compose --env-file "$ROOT/demo/demo.env" -f "$ROOT/demo/compose.yml" -p cams-demo "$@"; }

# source file on Commons -> camera name
SOURCES="1_hour_Wilhelmshoeher_Allee.ogv:avenue Berbera-cityscape-evening.ogv:square Berbera-cityscape-morning.ogv:harbour E18-Lysaker_(02).ogv:highway Africanis_Dogs_Resting_In_Grass.ogv:backyard"

fetch_clips() {
    mkdir -p "$CLIPS/source"
    for pair in $SOURCES; do
        src="${pair%%:*}"
        [ -f "$CLIPS/source/$src" ] && continue
        echo "Downloading $src"
        curl -fsSL -A "cams-demo/1.0" -o "$CLIPS/source/$src" "$DEMO_CLIPS_BASE/$(python3 -c 'import sys,urllib.parse;print(urllib.parse.quote(sys.argv[1]))' "$src")"
    done
    (cd "$CLIPS/source" && sha256sum -c --quiet "$ROOT/demo/clips.sha256")
    for pair in $SOURCES; do
        src="${pair%%:*}"; cam="${pair##*:}"
        [ -f "$CLIPS/$cam.mp4" ] && continue
        echo "Converting $src -> $cam.mp4"
        # H.264, 1280x720, 15 fps, keyframe every 2 s: like a real camera's main stream.
        ffmpeg -loglevel error -y -i "$CLIPS/source/$src" -an \
            -vf "scale=1280:720:force_original_aspect_ratio=decrease,pad=1280:720:(ow-iw)/2:(oh-ih)/2,fps=15" \
            -c:v libx264 -preset veryfast -profile:v high -pix_fmt yuv420p -g 30 -bf 0 -crf 26 "$CLIPS/$cam.mp4"
    done
}

case "${1:-}" in
up)
    command -v ffmpeg >/dev/null || { echo "ffmpeg is needed to convert the clips" >&2; exit 1; }
    docker image inspect "$DEMO_FRIGATE_IMAGE" >/dev/null 2>&1 || { echo "Image missing: docker pull $DEMO_FRIGATE_IMAGE" >&2; exit 1; }
    fetch_clips
    mkdir -p "$DEMO/config" "$DEMO/media"
    cp "$ROOT/demo/config.yml" "$DEMO/config/config.yml"
    PW_FILE="$DEMO/admin-password"
    if [ ! -s "$PW_FILE" ] && [ -f "$DEMO/config/frigate.db" ]; then
        # Frigate prints the generated password only once; without the saved copy, ask it for a new one.
        sed -i '/^auth:$/a\  reset_admin_password: true' "$DEMO/config/config.yml"
        compose down
    fi
    compose up -d
    if [ ! -s "$PW_FILE" ]; then
        # Saved (owner-only) instead of printed, so it does not end up in terminal logs.
        for _ in $(seq 1 60); do
            pw="$(docker logs cams-demo-frigate 2>&1 | grep -oP 'Password: \K\S+' | tail -1 || true)"
            [ -n "$pw" ] && break
            sleep 2
        done
        [ -n "${pw:-}" ] || { echo "Frigate did not print a password; see docker logs cams-demo-frigate" >&2; exit 1; }
        (umask 077 && printf '%s\n' "$pw" > "$PW_FILE")
    fi
    echo "Demo Frigate: https://$DEMO_BIND:$DEMO_HTTPS_PORT (login) and http://$DEMO_BIND:$DEMO_HTTP_PORT (no login)."
    echo "From the Android emulator type 10.0.2.2. User admin, password in .cache/demo/admin-password."
    ;;
down) compose down ;;
clean) compose down; rm -rf "$DEMO" ;;
*) echo "usage: $0 up|down|clean" >&2; exit 2 ;;
esac
