"""Throwaway Codync test host of this worktree (compose service `testhost`). Never a real host.

Runs in a pinned public Python image with this folder mounted read-only, so the sandbox needs no
image build for it. At start it downloads codync-host v2.58.3 and upstream fake_agent.py (sha256
checked on every start; the files are cached in the `testhost-cache` volume), starts
`codync-host serve` with its data on a tmpfs, and serves a small admin API for ./dev/testhost:
codync-host's own CLI (pair, access approve) and its control API answer only on the host's loopback,
and the dev container can't `docker exec` into this container (on the shared dev pool there is no
Docker in reach). The admin API is reachable only inside this worktree's compose network:

  GET  /health          200 once the host answers
  GET  /token           the host's local API token (throwaway, tmpfs)
  POST /pair            codync-host pair --json
  POST /approve/<code>  codync-host access approve <code>
  POST /fake-bot        create a bot running upstream fake_agent.py
  GET  /bots            the host's bot list (GET /api/bots)
  GET  /logs            the last 200 lines of the host's log
"""
import hashlib
import json
import os
import re
import shutil
import subprocess
import sys
import tarfile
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

HOME = os.environ.get("CODYNC_HOME", "/data")
PORT = int(os.environ.get("PORT", "19222"))
API = f"http://127.0.0.1:{PORT}"
CLOUD = os.environ.get("CODYNC_TESTHOST_CLOUD", "off")


def fetch(url, sha256):
    """A cached download whose sha256 is checked every time (the cache volume is writable)."""
    path = os.path.join(CACHE, f"{sha256}-{os.path.basename(url)}")
    for attempt in range(2):
        if os.path.exists(path):
            with open(path, "rb") as f:
                if hashlib.sha256(f.read()).hexdigest() == sha256:
                    return path
            os.remove(path)
        if attempt:
            break
        print(f"[testhost] downloading {url}", flush=True)
        tmp = path + ".part"
        with urllib.request.urlopen(url, timeout=120) as r, open(tmp, "wb") as f:
            shutil.copyfileobj(r, f)
        os.replace(tmp, path)
    raise SystemExit(f"[testhost] sha256 mismatch for {url}")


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
    p = subprocess.run(cmd, capture_output=True, text=True, timeout=60)
    return (200 if p.returncode == 0 else 500), (p.stdout + p.stderr).encode()


def ready():
    try:
        api("GET", "/api/bots")
        return True
    except Exception:
        return False


def set_cloud():
    """Apply CODYNC_TESTHOST_CLOUD once the host is up (default off: no cloud registration)."""
    for _ in range(120):
        if ready():
            break
        time.sleep(1)
    flag = "--enable" if CLOUD == "on" else "--disable"
    code, out = run(BIN, "cloud", flag, "--port", str(PORT))
    print(f"[testhost] cloud {flag}: exit {'ok' if code == 200 else 'failed'}: {out.decode().strip()}", flush=True)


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
            if self.path == "/bots":
                code, body = api("GET", "/api/bots")
                return self.reply(code, body, "application/json")
            if self.path == "/logs":
                with open(os.path.join(HOME, "host.log"), "rb") as f:
                    lines = [ln for ln in f.read().splitlines() if b"keep the machine awake" not in ln]
                return self.reply(200, b"\n".join(lines[-200:]) + b"\n")
            return self.reply(404, b"unknown\n")
        except Exception as e:  # noqa: BLE001 - report every failure to the caller
            return self.reply(500, f"{type(e).__name__}: {e}\n".encode())

    def do_POST(self):
        try:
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

    def log_message(self, fmt, *args):
        print("[testhost] " + fmt % args, flush=True)


def serve():
    """codync-host serve, its output to stdout and to HOME/host.log; exits the container with it."""
    os.makedirs(HOME, exist_ok=True)
    proc = subprocess.Popen([BIN, "serve", "--bind", "0.0.0.0", "--port", str(PORT)],
                            stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
    with open(os.path.join(HOME, "host.log"), "ab", buffering=0) as log:
        for line in proc.stdout:
            sys.stdout.buffer.write(line)
            sys.stdout.flush()
            log.write(line)
    os._exit(proc.wait() or 1)


if __name__ == "__main__":
    install()
    threading.Thread(target=serve, daemon=True).start()
    threading.Thread(target=set_cloud, daemon=True).start()
    ThreadingHTTPServer(("0.0.0.0", 19223), Handler).serve_forever()
