#!/bin/bash
# Throwaway test host: codync-host serve, plus the admin helper for ./dev/testhost.
set -euo pipefail
mkdir -p "$CODYNC_HOME"
# Keep a copy of the log for `./dev/testhost logs` from the dev container.
exec > >(tee -a "$CODYNC_HOME/host.log") 2>&1
python3 -u /opt/testhost-admin.py &
exec codync-host serve --bind 0.0.0.0 --port "${PORT:-19222}"
