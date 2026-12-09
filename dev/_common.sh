# Shared helpers for ./dev/* (sourced, not run).
# Every ./dev/* script works in three places:
#   - inside the dev container (IN_DEVCONTAINER=1): runs the command;
#   - on the homelab's shared dev pool (the front, codync): no Docker here; `wt-up` starts this
#     worktree's sandbox and the script re-runs itself in its dev container through `wt-exec`;
#   - on a machine of your own (WSL or a Linux VM with Docker): re-runs itself in the dev container
#     with `docker exec`, starting it first (compose.yaml + compose.local.yaml).
set -euo pipefail

# Every script: -h / --help prints its header comment (the lines after the shebang) and exits.
case "${1:-}" in
  -h|--help) sed -n '2,/^[^#]/{/^#/s/^# \{0,1\}//p}' "$0"; exit 0 ;;
esac

if [ -n "${IN_DEVCONTAINER:-}" ]; then
  ROOT=/workspace
  MODE=container
else
  ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
  if command -v wt-exec >/dev/null 2>&1 && ! docker info >/dev/null 2>&1; then
    MODE=pool
  else
    MODE=local
    # One compose project per worktree: folder name + hash of the full path.
    WT_ID="$(printf %s "$(basename "$ROOT")" | tr -c 'a-zA-Z0-9_-' '-' | tr 'A-Z' 'a-z' | cut -c1-30)-$(printf %s "$ROOT" | sha256sum | cut -c1-8)"
    export COMPOSE_PROJECT_NAME="$WT_ID"
    # Per-worktree localhost ports for the test host: 20000-29999 from the path hash, admin +10000.
    export CODYNC_SPOT_TESTHOST_PORT="$((20000 + 0x$(printf %s "$ROOT" | sha256sum | cut -c1-6) % 10000))"
    export CODYNC_SPOT_TESTHOST_ADMIN_PORT="$((CODYNC_SPOT_TESTHOST_PORT + 10000))"
    # The second test host (./dev/testhost --host 2): 40000-49999, admin 50000-59999.
    export CODYNC_SPOT_TESTHOST2_PORT="$((CODYNC_SPOT_TESTHOST_PORT + 20000))"
    export CODYNC_SPOT_TESTHOST2_ADMIN_PORT="$((CODYNC_SPOT_TESTHOST_PORT + 30000))"
    export CODYNC_SPOT_ROOT="$ROOT"
    export CODYNC_SPOT_UID="$(id -u)" CODYNC_SPOT_GID="$(id -g)"
    export CODYNC_SPOT_IMAGE_TAG="$(cat "$ROOT/.devcontainer/Dockerfile" | sha256sum | cut -c1-12)"
    COMPOSE=(docker compose -f "$ROOT/.devcontainer/compose.yaml" -f "$ROOT/.devcontainer/compose.local.yaml")
  fi
fi

# The Spot's adb address (its Tailscale IPv4 and port 5555) is private: it comes from the environment
# or the owner's untracked dev/spot.env (copy dev/spot.env.example). Only ./dev/adb, ./dev/screenshot,
# ./dev/install-spot and ./dev/doctor need it.
if [ -z "${SPOT_SERIAL:-}" ] && [ -f "$ROOT/dev/spot.env" ]; then
  SPOT_SERIAL="$(sed -n 's/^SPOT_SERIAL=//p' "$ROOT/dev/spot.env" | tail -1)"
fi
export SPOT_SERIAL="${SPOT_SERIAL:-}"   # exported: ./dev/shell commands use it
SPOT_LOCK=/locks/spot.lock

# Host only: make sure the shared volumes exist.
ensure_volumes() {
  for v in codync-spot-gradle codync-spot-adbkeys codync-spot-locks; do
    docker volume inspect "$v" >/dev/null 2>&1 || docker volume create "$v" >/dev/null
  done
}

# Host only: id of this worktree's running dev container ("" if none).
dev_container() { "${COMPOSE[@]}" ps -q dev 2>/dev/null || true; }

# Call at the top of a script: outside the container, re-run this script inside it.
in_container() {
  [ "$MODE" = container ] && return 0
  local rel="${PWD#"$ROOT"}"; [ "$rel" = "$PWD" ] && rel=""
  if [ "$MODE" = pool ]; then
    # wt-exec picks the worktree from T3CODE_WORKTREE_PATH; this script's own worktree, always.
    T3CODE_WORKTREE_PATH="$ROOT" exec wt-exec sh -c 'cd "$0" && exec "$@"' \
      "/workspace$rel" "/workspace/dev/$(basename "$0")" "$@"
  fi
  if [ -z "$(dev_container)" ]; then "$ROOT/dev/up" >&2; fi
  local tty=(); [ -t 0 ] && [ -t 1 ] && tty=(-t)
  exec docker exec -i "${tty[@]}" -w "/workspace$rel" "$(dev_container)" "/workspace/dev/$(basename "$0")" "$@"
}

# Inside the container: make sure adb is connected to the Spot.
need_spot() {
  [ -n "$SPOT_SERIAL" ] && return 0
  echo "[dev] The Spot's adb address isn't set: cp dev/spot.env.example dev/spot.env and fill in SPOT_SERIAL (owner only)." >&2
  exit 1
}

spot_connect() {
  local state="" i
  need_spot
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
    mountpoint -q /locks || echo "[dev] This sandbox can't reach the Spot (shared dev pool: no tailnet, by design). The owner installs from a machine on the tailnet." >&2
    return 1
  fi
}
