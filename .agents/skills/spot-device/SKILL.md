---
name: spot-device
description: Use when the owner installs, launches, screenshots, reboots or debugs the app on the real Echo Spot, or when adb to the Spot fails. Agents never touch the real device.
---

# Working with the Echo Spot

**Owner only.** Agents never install on, reboot, adb into or screenshot the real Spot (AGENTS.md rule 4).

There is ONE Spot. Other threads may be using it. Take the lock for anything that changes it.
Only from a machine on the tailnet: in the homelab's shared dev pool the Spot is out of reach (use
`./dev/round-shots` there, skill `round-screen-ui`).

Two apps: the release app `dev.codyncspot` runs main and is installed by the homelab's brain after
each merge (never uninstall it); `./dev/install-spot` installs the debug app `dev.codyncspot.dev`
("Spot Bot (dev)"). The commands below use the debug app; for the release app drop `.dev`.

## Install and look
```sh
./dev/install-spot              # builds, waits for lock, installs, wakes screen, launches
./dev/screenshot shot.png       # then open shot.png and actually look at it
```
The screenshot is 480×480 but the screen is the circle of radius 240: only the corners outside it are not visible.

## Other actions (hold the lock)
```sh
./dev/shell 'flock /locks/spot.lock adb -s "$SPOT_SERIAL" <command>'   # SPOT_SERIAL: dev/spot.env
```
Read-only things without the lock are fine: `./dev/adb logcat -d -t 200`, `./dev/adb shell dumpsys meminfo dev.codyncspot.dev`.

Logs from our app only:
```sh
./dev/adb logcat -d --pid=$(./dev/adb shell pidof dev.codyncspot.dev)
```

## When it fails
| Symptom | Fix |
|---|---|
| `unauthorized` | Ask the owner to tap **Allow** on the Spot. Never delete volume `codync-spot-adbkeys`. |
| `not found` / timeout | Spot offline or Tailscale down. Ask the owner; don't try LAN IP (blocked on purpose). |
| `INSTALL_FAILED_UPDATE_INCOMPATIBLE` | The debug app was signed with another key. Under the lock: `adb uninstall dev.codyncspot.dev`, then install. Never uninstall `dev.codyncspot` (the release app). |
| Waiting forever for lock | Another thread is installing. `SPOT_LOCK_WAIT` (seconds, default 600). |
| Screenshot shows lock screen | `adb shell "input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard"` |

Never: reboot without the lock, change system settings, touch `device/rook/` scripts on the device.

## Owner pairing (explicit intent extra, #18)

Agents do not execute this command and do not handle real links. From the owner's tailnet machine,
run `codync-host pair` on the target host, leave its terminal waiting, and copy its original encoded link.
Before pasting it, disable Bash history with `set +o history` (restore with `set -o history` afterward).
Do not save the link in chat, notes or files. From the repo root, replace only the placeholder:

```sh
./dev/shell 'flock --close -w 600 /locks/spot.lock ./dev/adb shell "am start -n dev.codyncspot/.pairing.PairingActivity --es pairing_link \"<配對連結>\""'
```

This uses the existing adb wrapper under the same device lock as installs; never overlap them.
Outer single quotes protect the local shell; the escaped double quotes reach the device shell and
keep `&` inside the extra. Use the unmodified URL-encoded CLI link: no unencoded quotes, backticks,
dollar signs or newlines. For the debug app use
`dev.codyncspot.dev/dev.codyncspot.pairing.PairingActivity` instead; the Activity class remains in dev.codyncspot.
Compare the six digits on Spot with the host CLI and approve there (`y`, or
`codync-host access approve <6 位數>`; pending requests: `codync-host access list`).
Repeat for the second host; links expire after ten minutes and are one-time.
If unreachable check tailnet; ask the owner to pass ACL work to Bob. No real-host agent access.
