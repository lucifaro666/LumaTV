#!/usr/bin/env bash
set -euo pipefail

read -r -p "Inserisci l'indirizzo IP della Fire Stick (es. 192.168.1.50): " IP
[ -n "$IP" ] || exit 1

adb connect "${IP}:5555"

echo "==> Disattivazione servizio Accessibilita' LumaTV..."
adb -s "${IP}:5555" shell settings delete secure enabled_accessibility_services >/dev/null 2>&1 || true
adb -s "${IP}:5555" shell settings put secure accessibility_enabled 0 >/dev/null 2>&1 || true

echo "==> Ripristino permessi background launcher Amazon..."
adb -s "${IP}:5555" shell cmd appops set com.amazon.tv.launcher RUN_ANY_IN_BACKGROUND allow >/dev/null 2>&1 || true
adb -s "${IP}:5555" shell cmd appops set com.amazon.tv.launcher RUN_IN_BACKGROUND allow >/dev/null 2>&1 || true

echo "==> Riattivazione di tutti i pacchetti Amazon disabilitati..."
for pkg in $(adb -s "${IP}:5555" shell pm list packages -d | sed 's/package://g' | tr -d '\r'); do
  if [[ "$pkg" == com.amazon.* ]]; then
    adb -s "${IP}:5555" shell pm enable "$pkg" >/dev/null 2>&1 || true
  fi
done

echo "Ripristino completato! Riavvia la Fire Stick per applicare tutto."
