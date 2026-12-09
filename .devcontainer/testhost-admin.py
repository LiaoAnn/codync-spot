"""Admin helper of the throwaway test host (service `testhost`), for ./dev/testhost.

codync-host's own CLI (pair, access approve) and its control API answer only on the host's loopback,
and the dev container can't `docker exec` into this container (on the shared dev pool there is no
Docker in reach). So this tiny HTTP server, reachable only inside this worktree's compose network,
runs a fixed set of commands here:

  GET  /health          200 once the host answers
  GET  /token           the host's local API token (throwaway, tmpfs)
  POST /pair            codync-host pair --json
  POST /approve/<code>  codync-host access approve <code>
  POST /fake-bot        create a bot running upstream fake_agent.py
  GET  /bots            the host's bot list (GET /api/bots)
  GET  /logs            the last 200 lines of the host's log

Never point this at a real host: it only ever talks to 127.0.0.1 in this container.
"""
import json
import os
import re
import subprocess
import threading
import time
import urllib.error
import urllib.request
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

HOME = os.environ.get("CODYNC_HOME", "/data")
PORT = int(os.environ.get("PORT", "19222"))
API = f"http://127.0.0.1:{PORT}"
CLOUD = os.environ.get("CODYNC_TESTHOST_CLOUD", "off")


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
    code, out = run("codync-host", "cloud", flag, "--port", str(PORT))
    print(f"[testhost-admin] cloud {flag}: exit {'ok' if code == 200 else 'failed'}: {out.decode().strip()}", flush=True)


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
                return self.reply(*run("codync-host", "pair", "--json", "--port", str(PORT)))
            m = re.fullmatch(r"/approve/([A-Za-z0-9-]{1,64})", self.path)
            if m:
                return self.reply(*run("codync-host", "access", "approve", m.group(1)))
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
        print("[testhost-admin] " + fmt % args, flush=True)


if __name__ == "__main__":
    threading.Thread(target=set_cloud, daemon=True).start()
    ThreadingHTTPServer(("0.0.0.0", 19223), Handler).serve_forever()
