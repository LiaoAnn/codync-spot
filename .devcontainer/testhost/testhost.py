"""Throwaway Codync test host of this worktree (compose services `testhost` and `testhost2`, one
host each, independent). Never a real host.

Runs in a pinned public Python image with this folder mounted read-only, so the sandbox needs no
image build for it. At start it downloads codync-host v2.58.3 and upstream fake_agent.py (sha256
checked on every start; the files are cached in the `testhost-cache` volume), starts
`codync-host serve` with its data on a tmpfs, and serves a small admin API for ./dev/testhost:
codync-host's own CLI (pair, access approve) and its control API answer only on the host's loopback,
and the dev container can't `docker exec` into this container (on the shared dev pool there is no
Docker in reach). The admin API is reachable only inside this worktree's compose network:

  GET  /health          200 once the host answers
  POST /start           start the host (a fresh, empty one) if it isn't running
  POST /stop            stop the host (the admin API keeps running)
  POST /restart         stop, wipe and start: a new empty host
  GET  /token           the host's local API token (throwaway, tmpfs)
  POST /pair            codync-host pair --json
  POST /approve/<code>  codync-host access approve <code>
  POST /fake-bot        create a bot running upstream fake_agent.py
  GET  /logs            the last 200 lines of the host's log (with this helper's access log)

The access log names only the route, never the request line: `/approve/<code>` carries the 6 digits a
pairing client shows, so it is logged as `/approve/<redacted>`.
"""
import contextlib
import hashlib
import json
import os
import re
import shutil
import subprocess
import sys
import tarfile
import tempfile
import threading
import time
import urllib.error
import urllib.request
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

# Source: https://github.com/leepokai/Codync/releases/tag/v2.58.3 (Apache-2.0).
# sha256 = the "digest" GitHub shows for the asset (checked 2026-12-09).
VERSION = "v2.58.3"
HOST_URL = f"https://github.com/leepokai/Codync/releases/download/{VERSION}/codync-host-linux-x86_64.tar.gz"
HOST_SHA256 = "68a1ca86ad6a68e91c2eb05934266446dd2a666e6389c073fecadcafbe7a0122"
# host/tests/fake_agent.py at the same tag.
FAKE_URL = f"https://raw.githubusercontent.com/leepokai/Codync/{VERSION}/host/tests/fake_agent.py"
FAKE_SHA256 = "47c566e1af08b02a40cdb8e878d9b629301497a02cf1d56b590c489767f01ce2"
CACHE = "/cache"
OPT = "/opt/codync"
FAKE_AGENT = "/opt/fake_agent.py"
BIN = os.path.join(OPT, "codync-host")

HOME = os.environ["CODYNC_HOME"]
PORT = int(os.environ.get("PORT", "19222"))
API = f"http://127.0.0.1:{PORT}"
CLOUD = os.environ.get("CODYNC_TESTHOST_CLOUD", "off")
# With the cloud off, point the host's cloud and relay at a closed local port, so it never registers
# a new computer with the Codync cloud (api.codync.dev) for every worktree.
NO_CLOUD = {"CODYNC_CLOUD_URL": "http://127.0.0.1:9", "CODYNC_RELAY_URL": "http://127.0.0.1:9"}


def sha256_of(path):
    """The file's sha256, or None when it doesn't exist (the other test host may be replacing it)."""
    try:
        with open(path, "rb") as f:
            return hashlib.sha256(f.read()).hexdigest()
    except FileNotFoundError:
        return None


def fetch(url, sha256):
    """A cached download whose sha256 is checked every time (the cache volume is writable). Both test
    hosts share the cache and may download at the same time: each writes its own temp file, checks it,
    and renames it into place atomically, so a reader only ever sees a whole, checked file."""
    path = os.path.join(CACHE, f"{sha256}-{os.path.basename(url)}")
    if sha256_of(path) == sha256:
        return path
    # Temp files of downloads that were killed (container stopped mid-download) older than an hour.
    for name in os.listdir(CACHE):
        part = os.path.join(CACHE, name)
        if name.endswith(".part") and time.time() - os.path.getmtime(part) > 3600:
            with contextlib.suppress(FileNotFoundError):
                os.remove(part)
    print(f"[testhost] downloading {url}", flush=True)
    fd, tmp = tempfile.mkstemp(dir=CACHE, suffix=".part")
    try:
        with os.fdopen(fd, "wb") as f, urllib.request.urlopen(url, timeout=120) as r:
            shutil.copyfileobj(r, f)
        if sha256_of(tmp) != sha256:
            raise SystemExit(f"[testhost] sha256 mismatch for {url}")
        os.replace(tmp, path)
    finally:
        with contextlib.suppress(FileNotFoundError):
            os.remove(tmp)
    return path


def install():
    with tarfile.open(fetch(HOST_URL, HOST_SHA256)) as tar:
        tar.extractall("/opt", filter="data")
    if os.path.exists(OPT):
        shutil.rmtree(OPT)
    os.replace("/opt/codync-host-linux-x86_64", OPT)
    os.chmod(BIN, 0o755)
    shutil.copy(fetch(FAKE_URL, FAKE_SHA256), FAKE_AGENT)


def token():
    with open(os.path.join(HOME, "token")) as f:
        return f.read().strip()


def api(method, path, body=None):
    req = urllib.request.Request(
        API + path,
        method=method,
        data=None if body is None else json.dumps(body).encode(),
        headers={"Authorization": f"Bearer {token()}", "Content-Type": "application/json"},
    )
    with urllib.request.urlopen(req, timeout=20) as r:
        return r.status, r.read()


def run(*cmd):
    try:
        p = subprocess.run(cmd, capture_output=True, text=True, timeout=60)
    except subprocess.TimeoutExpired:
        # Not the exception's text: it holds the command line (an approve's check code).
        return 500, b"timed out\n"
    return (200 if p.returncode == 0 else 500), (p.stdout + p.stderr).encode()


def ready():
    try:
        api("POST", "/api/hello", {})
        return True
    except Exception:
        return False


# The routes the access log may name; anything else is `<unknown-route>`.
ROUTES = {"/health", "/token", "/logs", "/start", "/stop", "/restart", "/pair", "/fake-bot"}


def route_label(path):
    """What the access log says for a request path: never a pairing check code, a query or an unknown path."""
    path = (path or "").split("?", 1)[0]
    if path == "/approve" or path.startswith("/approve/"):
        return "/approve/<redacted>"
    return path if path in ROUTES else "<unknown-route>"


def access_log(line):
    """One access-log line to stdout and to the host's log, which `./dev/testhost logs` shows."""
    print(line, flush=True)
    with contextlib.suppress(OSError):
        with open(os.path.join(HOME, "host.log"), "a") as f:
            f.write(line + "\n")


class Handler(BaseHTTPRequestHandler):
    def reply(self, code, body, ctype="text/plain; charset=utf-8"):
        self.send_response(code)
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):
        try:
            if self.path == "/health":
                return self.reply(200 if ready() else 503, b"ok\n" if ready() else b"starting\n")
            if self.path == "/token":
                return self.reply(200, (token() + "\n").encode())
            if self.path == "/logs":
                with open(os.path.join(HOME, "host.log"), "rb") as f:
                    lines = [ln for ln in f.read().splitlines() if b"keep the machine awake" not in ln]
                return self.reply(200, b"\n".join(lines[-200:]) + b"\n")
            return self.reply(404, b"unknown\n")
        except Exception as e:  # noqa: BLE001 - report every failure to the caller
            return self.reply(500, f"{type(e).__name__}: {e}\n".encode())

    def do_POST(self):
        try:
            if self.path == "/start":
                return self.reply(200, b"started\n" if start_host() else b"already running\n")
            if self.path == "/stop":
                return self.reply(200, b"stopped\n" if stop_host() else b"not running\n")
            if self.path == "/restart":
                stop_host()
                start_host()
                return self.reply(200, b"restarted (empty host)\n")
            if self.path == "/pair":
                return self.reply(*run(BIN, "pair", "--json", "--port", str(PORT)))
            m = re.fullmatch(r"/approve/([A-Za-z0-9-]{1,64})", self.path)
            if m:
                return self.reply(*run(BIN, "access", "approve", m.group(1)))
            if self.path == "/fake-bot":
                code, body = api("POST", "/api/createBot", {
                    "name": "Fake", "backend": "custom", "cwd": HOME,
                    "command": "python3 -X utf8 -u /opt/fake_agent.py",
                })
                return self.reply(code, body, "application/json")
            return self.reply(404, b"unknown\n")
        except urllib.error.HTTPError as e:
            return self.reply(e.code, e.read())
        except Exception as e:  # noqa: BLE001
            return self.reply(500, f"{type(e).__name__}: {e}\n".encode())

    def log_request(self, code="-", size="-"):
        code = getattr(code, "value", code)
        access_log(f"[testhost] {self.command} {route_label(self.path)} {code}")

    def log_message(self, fmt, *args):
        # Never fmt % args: they hold the raw request line (with a check code on /approve).
        command = getattr(self, "command", None) or "-"
        access_log(f"[testhost] {command} {route_label(getattr(self, 'path', None))} error")


HOST = {"proc": None}
HOST_LOCK = threading.Lock()


def start_host():
    """Start codync-host serve on a fresh, empty CODYNC_HOME (a no-op when it already runs)."""
    with HOST_LOCK:
        if HOST["proc"] and HOST["proc"].poll() is None:
            return False
        wipe_home()
        os.makedirs(HOME, exist_ok=True)
        env = dict(os.environ, **({} if CLOUD == "on" else NO_CLOUD))
        proc = subprocess.Popen([BIN, "serve", "--bind", "0.0.0.0", "--port", str(PORT)],
                                stdout=subprocess.PIPE, stderr=subprocess.STDOUT, env=env)
        HOST["proc"] = proc
        threading.Thread(target=pump, args=(proc,), daemon=True).start()
        return True


def wipe_home():
    """Every start is a new, empty host: remove HOME, which must be a folder of our own with no mount
    inside (the shared dev pool mounts read-only data folders into every container, under /data)."""
    home = os.path.realpath(HOME)
    with open("/proc/self/mounts") as f:
        mounts = [line.split()[1] for line in f]
    if any(m == home or m.startswith(home + "/") for m in mounts):
        raise SystemExit(f"[testhost] refusing to wipe {home}: a mount point is inside it")
    if os.path.isdir(home):
        shutil.rmtree(home)


def stop_host():
    with HOST_LOCK:
        proc = HOST["proc"]
        if not proc or proc.poll() is not None:
            return False
        proc.terminate()
        try:
            proc.wait(timeout=15)
        except subprocess.TimeoutExpired:
            proc.kill()
            proc.wait()
        return True


def pump(proc):
    """The host's output to stdout and to HOME/host.log."""
    with open(os.path.join(HOME, "host.log"), "ab", buffering=0) as log:
        for line in proc.stdout:
            sys.stdout.buffer.write(line)
            sys.stdout.flush()
            log.write(line)


if __name__ == "__main__":
    install()
    start_host()
    ThreadingHTTPServer(("0.0.0.0", 19223), Handler).serve_forever()
