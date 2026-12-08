# Shared helpers for ./dev/* (sourced, not run).
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
IMAGE="codync-spot-android-build:$(sha256sum "$ROOT/docker/android-build.Dockerfile" | cut -c1-12)"
GRADLE_VOLUME="codync-spot-gradle"
# Unique per worktree: folder name + short hash of the full path.
WT_ID="$(printf %s "$(basename "$ROOT")" | tr -c 'a-zA-Z0-9_.-' '-' | cut -c1-30)-$(printf %s "$ROOT" | sha256sum | cut -c1-8)"
# One lock for the single Spot, shared by every worktree on this machine.
SPOT_LOCK="${XDG_RUNTIME_DIR:-/tmp}/codync-spot-device.lock"
# Network adb target. Override with SPOT_SERIAL=... if needed.
SPOT_SERIAL="${SPOT_SERIAL:-100.126.98.121:5555}"

ensure_image() {
  if ! docker image inspect "$IMAGE" >/dev/null 2>&1; then
    echo "[dev] building $IMAGE (first time only)…" >&2
    docker build --network host -t "$IMAGE" -f "$ROOT/docker/android-build.Dockerfile" "$ROOT/docker" >&2
  fi
}

# run_in_build <container-name-suffix> <cmd...>
run_in_build() {
  local suffix="$1"; shift
  ensure_image
  local tty=(); [ -t 0 ] && [ -t 1 ] && tty=(-it)
  docker run --rm "${tty[@]}" \
    --name "codync-spot-${suffix}-${WT_ID}-$$" \
    --network host \
    --user "$(id -u):$(id -g)" \
    -e HOME=/home/builder \
    -e GRADLE_USER_HOME=/gradle \
    -v "$GRADLE_VOLUME:/gradle" \
    -v codync-spot-adbkeys:/home/builder/.android \
    -v "$ROOT:$ROOT" -w "$PWD" \
    "$IMAGE" "$@"
}
