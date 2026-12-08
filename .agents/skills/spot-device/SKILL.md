---
name: spot-device
description: Use when installing, launching, screenshotting, rebooting or debugging the app on the Echo Spot, or when adb to the Spot fails.
---

# Working with the Echo Spot

There is ONE Spot. Other threads may be using it. Take the lock for anything that changes it.

## Install and look
```sh
./dev/install-spot              # builds, waits for lock, installs, wakes screen, launches
./dev/screenshot shot.png       # then open shot.png and actually look at it
```
The screenshot is 480×480 but the screen is a circle: anything outside the inner circle is not visible.

## Other actions (hold the lock)
```sh
./dev/shell 'flock /locks/spot.lock adb -s 100.126.98.121:5555 <command>'
```
Read-only things without the lock are fine: `./dev/adb logcat -d -t 200`, `./dev/adb shell dumpsys meminfo dev.codyncspot`.

Logs from our app only:
```sh
./dev/adb logcat -d --pid=$(./dev/adb shell pidof dev.codyncspot)
```

## When it fails
| Symptom | Fix |
|---|---|
| `unauthorized` | Ask the owner to tap **Allow** on the Spot. Never delete volume `codync-spot-adbkeys`. |
| `not found` / timeout | Spot offline or Tailscale down. Ask the owner; don't try LAN IP (blocked on purpose). |
| `INSTALL_FAILED_UPDATE_INCOMPATIBLE` | Someone signed with another key. Under the lock: `adb uninstall dev.codyncspot`, then install. |
| Waiting forever for lock | Another thread is installing. `SPOT_LOCK_WAIT` (seconds, default 600). |
| Screenshot shows lock screen | `adb shell "input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard"` |

Never: reboot without the lock, change system settings, touch `device/rook/` scripts on the device.
