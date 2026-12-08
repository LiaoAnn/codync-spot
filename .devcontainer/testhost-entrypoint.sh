#!/bin/sh
set -e
mkdir -p "$CODYNC_HOME"
exec codync-host serve --bind 0.0.0.0 --port "${PORT:-19222}"
