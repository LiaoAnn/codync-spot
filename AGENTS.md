# AGENTS.md — codync-spot

Custom Kotlin Codync client for one Amazon Echo Spot. Read this before you do anything.

## Build / test / install (all in Docker)

| What | Command |
|---|---|
| First time in a worktree | `./dev/setup` |
| Build APK | `./dev/gradle :app:assembleDebug` |
| Unit tests | `./dev/gradle :app:testDebugUnitTest` |
| Lint | `./dev/gradle :app:lintDebug` |
| Install + launch on Spot | `./dev/install-spot` (takes the Spot lock) |
| adb | `./dev/adb <args>` |
| Screenshot | `./dev/screenshot [out.png]` |
| Test Codync host | `./dev/testhost up / pair / fake-bot / approve <code> / logs / down` |

- Build image tag = hash of `docker/android-build.Dockerfile`. Change the file → new image is built automatically.
- Gradle cache: shared Docker volume `codync-spot-gradle`. Each worktree builds in its own folder, so parallel builds are fine.
- adb runs in one shared container `codync-spot-adb-server`, server port **5038** (Windows adb may hold 5037).
  Its key is in volume `codync-spot-adbkeys` and is already allowed on the Spot. Don't delete that volume,
  or someone has to tap "Allow" on the Spot again. (Auth timeout is off: `adb_allowed_connection_time=0`.)
- The Spot always has adb on `100.126.98.121:5555`, **tailnet only** (see `device/rook/`). `./dev/install-spot` connects by itself.
- Versions: Gradle 9.6.0, AGP 9.4.1 (built-in Kotlin), JDK 21, compileSdk 37, build-tools 37.0.0 — same as upstream Codync v2.58.3.
- `minSdk 29`, `targetSdk 30`. Do not change without asking the owner first.

## Never do this

- Do **not** install Java, Gradle, adb, Android SDK or other toolchains on the WSL host. Use the containers. No `sudo apt install`.
- Do **not** connect to, pair with, or SSH into the real Codync hosts `brain` (100.71.231.94) or `codync` (100.65.234.19). Use `./dev/testhost` only.
- Do **not** install to the Spot at the same time as another thread. Always go through `./dev/install-spot` (it uses `flock`). If you use `./dev/adb install` by hand, wrap it: `flock "${XDG_RUNTIME_DIR:-/tmp}/codync-spot-device.lock" ./dev/adb ...`.
- Do **not** create or push a GitHub repo, or edit `.wslconfig`, without asking.
- Do **not** patch upstream Codync code; report problems instead.

## Protocol references (upstream, tag v2.58.3)

- https://github.com/leepokai/Codync — `docs/reference/remote-relay.md`, vectors `docs/reference/fixtures/remote-relay-vectors.json`
- Official Android app `apps/android/core` (crypto, pairing, RPC, transport) — reference only.
- Test host: not in an account, so a new phone must be approved: `./dev/testhost approve <6 digits>` within 90 s.
  It registers with Codync's public relay (`api.codync.dev`) like any host. Its data is in tmpfs; `down` wipes it.

## The device: Echo Spot (`rook`)

- LineageOS 18.1 = Android 11 = **API 30**.
- **32-bit only** (`armeabi-v7a`). Any native lib must ship armeabi-v7a.
- **~2 GB RAM**. Keep memory use small.
- **480×480 round screen**, density 160 (mdpi). Corners are cut off — keep content in the inner circle.
- No Google Play services. **Camera doesn't work** (no QR scanning; pair by pasting/typing the link).
- ROM bugs: **built-in keyboard has a bug typing numbers**, **Bluetooth is unreliable**, **SELinux is permissive**.
- Do not reboot the Spot or change its settings while another thread holds the lock.
- Network: Tailscale `echo-spot` 100.126.98.121, LAN 192.168.100.9.
