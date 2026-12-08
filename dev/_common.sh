# Shared helpers for ./dev/* (sourced, not run).
# Every ./dev/* script works on the host (WSL or Linux VM) AND inside the dev container:
# on the host it re-runs itself inside the container with `docker exec`.
set -euo pipefail

if [ -n "${IN_DEVCONTAINER:-}" ]; then
  ROOT=/workspace
else
  ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
  # One compose project per worktree: folder name + hash of the full path.
  WT_ID="$(printf %s "$(basename "$ROOT")" | tr -c 'a-zA-Z0-9_-' '-' | tr 'A-Z' 'a-z' | cut -c1-30)-$(printf %s "$ROOT" | sha256sum | cut -c1-8)"
  export COMPOSE_PROJECT_NAME="$WT_ID"
  # Per-worktree localhost port for the test host: 20000-29999 from the path hash.
  export CODYNC_SPOT_TESTHOST_PORT="$((20000 + 0x$(printf %s "$ROOT" | sha256sum | cut -c1-6) % 10000))"
  export CODYNC_SPOT_ROOT="$ROOT"
  export CODYNC_SPOT_UID="$(id -u)" CODYNC_SPOT_GID="$(id -g)"
  export CODYNC_SPOT_IMAGE_TAG="$(cat "$ROOT/.devcontainer/Dockerfile" | sha256sum | cut -c1-12)"
  COMPOSE=(docker compose -f "$ROOT/.devcontainer/compose.yaml")
fi

SPOT_SERIAL="${SPOT_SERIAL:-100.126.98.121:5555}"
SPOT_LOCK=/locks/spot.lock

# Host only: make sure the shared volumes exist.
ensure_volumes() {
  for v in codync-spot-gradle codync-spot-adbkeys codync-spot-locks; do
    docker volume inspect "$v" >/dev/null 2>&1 || docker volume create "$v" >/dev/null
  done
}

# Host only: id of this worktree's running dev container ("" if none).
dev_container() { "${COMPOSE[@]}" ps -q dev 2>/dev/null || true; }

# Call at the top of a script: on the host, re-run this script inside the container.
in_container() {
  [ -n "${IN_DEVCONTAINER:-}" ] && return 0
  if [ -z "$(dev_container)" ]; then "$ROOT/dev/up" >&2; fi
  local tty=(); [ -t 0 ] && [ -t 1 ] && tty=(-t)
  local rel="${PWD#"$ROOT"}"; [ "$rel" = "$PWD" ] && rel=""
  exec docker exec -i "${tty[@]}" -w "/workspace$rel" "$(dev_container)" "/workspace/dev/$(basename "$0")" "$@"
}

# Inside the container: make sure adb is connected to the Spot.
spot_connect() {
  local state="" i
  for i in 1 2 3 4 5; do
    # 9>&- : never let a freshly started adb server inherit the Spot lock fd.
    adb connect "$SPOT_SERIAL" >/dev/null 2>&1 9>&- || true
    state="$(adb -s "$SPOT_SERIAL" get-state 2>&1 || true)"
    [ "$state" = "device" ] && return 0
    sleep 2
  done
  if [ "$state" != "device" ]; then
    echo "[dev] Spot not ready ($SPOT_SERIAL): $state" >&2
    echo "[dev] If 'unauthorized': someone must tap Allow on the Spot screen." >&2
    return 1
  fi
}
