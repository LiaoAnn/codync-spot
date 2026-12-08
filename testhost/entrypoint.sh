#!/bin/sh
set -e
mkdir -p "$CODYNC_HOME"
exec codync-host serve --bind 127.0.0.1 --port "${PORT:-19222}"
