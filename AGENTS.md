# AGENTS.md — codync-spot

A custom Kotlin Android client for [Codync](https://github.com/leepokai/Codync), made for **one
Amazon Echo Spot** (round 480×480 screen). It connects straight to the owner's codync-hosts. The UI is
our own (bot list, one bot full screen, settings). The official Codync app is reference only.

Read this whole file before you start. Skills in `.agents/skills/` have step-by-step guides.

## 1. Golden rules

1. **Everything runs in the dev container.** Use `./dev/*`. Never install Java, Gradle, adb, the
   Android SDK, Node, Python packages or anything else on the host (WSL or Linux VM). No `sudo`.
   Need a new tool? Add it to `.devcontainer/Dockerfile` (pinned version + checksum + source comment).
2. **Never touch the real Codync hosts** `brain` (100.71.231.94) and `codync` (100.65.234.19):
   no connect, no pair, no SSH. Use the test host: `./dev/testhost`.
3. **One Spot, one user at a time.** Install / reboot / change settings only through
   `./dev/install-spot` or inside `flock /locks/spot.lock …` (see skill `spot-device`).
4. **Ask the owner first** before: changing `minSdk`/`targetSdk`, adding big dependencies,
   changing the device scripts in `device/rook/`, creating repos, changing host/VM settings (`.wslconfig`, VM resources).
5. **`./dev/check` must pass before every commit.** Fix code; don't silence rules without a reason
   written next to the suppression.
6. **Don't patch upstream Codync.** If upstream behaves oddly, write down what you saw and report it.

## 2. Commands

All work from the host *or* inside the container (they re-run themselves inside the container).

| What | Command |
|---|---|
| Check this host can run everything | `./dev/doctor` |
| Start this worktree's container | `./dev/up` (T3 runs it on worktree create) |
| Shell / one command in the container | `./dev/shell` / `./dev/shell '<cmd>'` |
| Build APK | `./dev/gradle :app:assembleDebug` |
| Unit tests | `./dev/gradle :app:testDebugUnitTest` |
| **Everything before commit** | `./dev/check` (detekt+ktlint, Android lint, tests, build) |
| Auto-fix formatting | `./dev/format` |
| Install + launch on Spot | `./dev/install-spot` |
| Screenshot of Spot | `./dev/screenshot [path.png]` — then look at the PNG |
| adb (read-only things) | `./dev/adb <args>` |
| Test Codync host | `./dev/testhost up / pair / approve <code> / fake-bot / token / logs / down` |
| Stop this worktree's containers | `./dev/down` |

Agents that use the `devcontainer-exec` skill: the container has label
`devcontainer.local_folder=<worktree path>`, user `dev`, workdir `/workspace`.

## 3. Environment facts

- `.devcontainer/compose.yaml`: service `dev` (JDK 21, Android SDK 37, build-tools 37.0.0, adb) and
  service `testhost` (codync-host v2.58.3 + upstream `fake_agent.py`, profile `testhost`).
- One compose project per worktree (`./dev/up` sets it). Parallel worktrees don't clash.
- Shared between worktrees (external Docker volumes): Gradle cache `codync-spot-gradle`,
  adb key `codync-spot-adbkeys` (already allowed on the Spot — **never delete**), lock `codync-spot-locks`.
- `dev` uses host networking (Docker bridge networking drops big downloads on WSL; host networking also
  means the container uses the host's Tailscale to reach the Spot).
  One adb server on port 5038 is shared by all worktrees.
- Test host is at `$CODYNC_TESTHOST_URL` inside the dev container (own localhost port per worktree).
- Versions are pinned: Gradle 9.6.0 (wrapper checksum), AGP 9.4.1 (built-in Kotlin), detekt 1.23.8.
  Same toolchain as upstream Codync v2.58.3 `apps/android`.
- Debug APKs are signed with `app/debug.keystore` (in git, debug only) so every worktree's build
  can replace the app on the Spot.

## 3b. Hosts: WSL today, maybe a Linux VM later

Nothing in `./dev/*` is WSL-specific. A new host needs only:
- **x86_64** Linux, Docker Engine + Compose v2, usable without `sudo`; `git`.
- **Tailscale on the host itself** (on WSL it comes from Windows). Without it the Spot can't be reached;
  building and tests still work.
- The repo on the Linux filesystem (not `/mnt/c`).

Run `./dev/doctor` first. On a new host the adb key is new, so the owner taps **Allow** on the Spot
once. The Gradle cache starts empty (first build is slow). The Spot lock is per host: don't install
from two hosts at the same time.

## 4. The device: Echo Spot (`rook`)

- LineageOS 18.1 = Android 11 = **API 30**. `minSdk 29`, `targetSdk 30`.
- **32-bit only** (`armeabi-v7a`). Any native library must ship armeabi-v7a; we only package that ABI.
- **~2 GB RAM**, slow CPU. Keep memory and work on the main thread small.
- **480×480 round screen**, density 160 (mdpi, 1dp = 1px). Corners are not visible. See skill `round-screen-ui`.
- No Google Play services (no Firebase/FCM, no Play Integrity). **Camera does not work** (no QR scan).
- ROM bugs: **built-in keyboard types numbers wrong** (avoid number entry; offer paste or +/- controls),
  **Bluetooth is unreliable**, **SELinux is permissive**.
- adb: always on at `100.126.98.121:5555`, tailnet only (setup in `device/rook/`). Key auth never expires.
- Screen stays on while plugged in (`stay_on_while_plugged_in=1`): with the screen off, Wi-Fi doesn't
  reconnect after boot. Don't change it. The panel can get burn-in: avoid static bright UI for hours.
- How the Spot was set up from stock, and how to redo it: `device/rook/RUNBOOK.md`. Only the owner runs it.
- Network: Tailscale `echo-spot` 100.126.98.121, LAN 192.168.100.9.

## 5. Code rules

- Kotlin only. Package `dev.codyncspot`. No Compose for now unless the owner agrees (APK size, RAM).
- Format: ktlint official style via detekt-formatting, 120 columns, trailing commas. `.editorconfig` holds it.
- Keep protocol/crypto/network code free of Android UI types so it can be unit tested on the JVM.
- Test protocol code against upstream vectors (`docs/reference/fixtures/remote-relay-vectors.json`)
  and end to end against `./dev/testhost`. See skill `codync-protocol`.
- No secrets in git. Pairing links, host tokens and keys stay out of commits, logs and screenshots.
- Small commits. Message: what changed and why. Run `./dev/check` first.

## 6. Done means

1. `./dev/check` passes.
2. If the UI changed: `./dev/install-spot`, `./dev/screenshot`, and you looked at the image.
3. If protocol code changed: unit tests with vectors + an end-to-end run against `./dev/testhost`.
4. Report what you did, how you checked it, and what is not done.
