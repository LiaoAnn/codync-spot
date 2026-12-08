#!/system/bin/sh
# adb-tailnet: open adb on TCP 5555, reachable only from the Tailscale tailnet.
# Fail closed: adbd only gets the TCP port after both firewall rules are in place.
PORT=5555
log() { /system/bin/log -t adb-tailnet "$*"; }

add_rules() {
  for i in 1 2 3 4 5 6 7 8 9 10; do
    /system/bin/iptables -w -C INPUT -p tcp --dport $PORT ! -s 100.64.0.0/10 -j DROP 2>/dev/null || \
      /system/bin/iptables -w -I INPUT 1 -p tcp --dport $PORT ! -s 100.64.0.0/10 -j DROP
    /system/bin/ip6tables -w -C INPUT -p tcp --dport $PORT ! -s fd7a:115c:a1e0::/48 -j DROP 2>/dev/null || \
      /system/bin/ip6tables -w -I INPUT 1 -p tcp --dport $PORT ! -s fd7a:115c:a1e0::/48 -j DROP
    if /system/bin/iptables -w -C INPUT -p tcp --dport $PORT ! -s 100.64.0.0/10 -j DROP 2>/dev/null && \
       /system/bin/ip6tables -w -C INPUT -p tcp --dport $PORT ! -s fd7a:115c:a1e0::/48 -j DROP 2>/dev/null; then
      return 0
    fi
    sleep 3
  done
  return 1
}

if add_rules; then
  log "firewall rules in place, enabling adb on tcp:$PORT"
  setprop service.adb.tcp.port $PORT
  setprop ctl.restart adbd
else
  log "FAILED to add firewall rules; leaving adb TCP disabled"
  setprop service.adb.tcp.port 0
fi

# Re-check every 60s in case something flushes INPUT; close the port if rules vanish and can't be restored.
while true; do
  sleep 60
  if ! add_rules; then
    log "rules missing and not restorable; disabling adb tcp"
    setprop service.adb.tcp.port 0
    setprop ctl.restart adbd
  fi
done