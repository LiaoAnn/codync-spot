# Spot: adb over Tailscale only

**Setting up a new Spot from stock?** Follow [RUNBOOK.md](RUNBOOK.md) (Windows + PowerShell, has 👤 steps for the owner).

Installed on the Spot on 2026-12-09 (files copied back from the device).

- On boot, `adb-tailnet.sh` adds firewall rules: TCP 5555 only from 100.64.0.0/10 and
  fd7a:115c:a1e0::/48 (Tailscale). **Only then** it turns on adb TCP 5555 (fail closed).
  It re-checks every 60 s.
- Tailscale is set as always-on VPN so it connects at boot:
  `settings put secure always_on_vpn_app com.tailscale.ipn`
- adb still needs key auth (`ro.adb.secure=1`).

## Re-install (after flashing/updating LineageOS — /system gets wiped)

In TWRP (adb sideload / shell):
```sh
mount -o rw,remount /system_root   # or mount it in TWRP "Mount" first
adb push adb-tailnet.sh /system_root/system/bin/adb-tailnet.sh
adb push adb-tailnet.rc /system_root/system/etc/init/adb-tailnet.rc
adb shell 'chown root:shell /system_root/system/bin/adb-tailnet.sh; chmod 755 /system_root/system/bin/adb-tailnet.sh
  chown root:root /system_root/system/etc/init/adb-tailnet.rc; chmod 644 /system_root/system/etc/init/adb-tailnet.rc
  chcon u:object_r:system_file:s0 /system_root/system/bin/adb-tailnet.sh /system_root/system/etc/init/adb-tailnet.rc'
mount -o ro,remount /system_root
```

## Remove

In TWRP delete the two files, then on Android:
`adb shell settings delete secure always_on_vpn_app`
