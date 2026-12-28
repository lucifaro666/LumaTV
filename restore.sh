#!/usr/bin/env bash
set -euo pipefail

read -r -p "Inserisci l'indirizzo IP della Fire Stick (es. 192.168.1.50): " IP
[ -n "$IP" ] || exit 1

adb connect "${IP}:5555"

echo "==> Disattivazione servizio Accessibilita' LumaTV..."
adb -s "${IP}:5555" shell settings delete secure enabled_accessibility_services >/dev/null 2>&1 || true
adb -s "${IP}:5555" shell settings put secure accessibility_enabled 0 >/dev/null 2>&1 || true

echo "==> Ripristino permessi background e animazioni..."
for pkg in com.amazon.tv.launcher com.amazon.bueller.photos com.amazon.device.software.ota com.amazon.diode com.amazon.adep com.aurora.store com.amazon.tv.ime; do
  adb -s "${IP}:5555" shell cmd appops set "$pkg" RUN_ANY_IN_BACKGROUND allow >/dev/null 2>&1 || true
  adb -s "${IP}:5555" shell cmd appops set "$pkg" RUN_IN_BACKGROUND allow >/dev/null 2>&1 || true
done
adb -s "${IP}:5555" shell pm enable com.android.printspooler >/dev/null 2>&1 || true
adb -s "${IP}:5555" shell pm enable com.android.dreams.basic >/dev/null 2>&1 || true
adb -s "${IP}:5555" shell settings put global window_animation_scale 1.0 >/dev/null 2>&1 || true
adb -s "${IP}:5555" shell settings put global transition_animation_scale 1.0 >/dev/null 2>&1 || true
adb -s "${IP}:5555" shell settings put global animator_duration_scale 1.0 >/dev/null 2>&1 || true
adb -s "${IP}:5555" shell settings delete secure USAGE_METRICS_UPLOAD_ENABLED >/dev/null 2>&1 || true
adb -s "${IP}:5555" shell settings delete secure usage_metrics_marketing_enabled >/dev/null 2>&1 || true
adb -s "${IP}:5555" shell settings delete secure advertisingIdApp:interestBasedAds:value >/dev/null 2>&1 || true
adb -s "${IP}:5555" shell settings delete secure amz_limit_ad_tracking >/dev/null 2>&1 || true
adb -s "${IP}:5555" shell settings delete secure limit_ad_tracking >/dev/null 2>&1 || true
adb -s "${IP}:5555" shell settings delete secure non_amz_limit_ad_tracking >/dev/null 2>&1 || true
adb -s "${IP}:5555" shell settings delete secure settingsApp:appUsageData:value >/dev/null 2>&1 || true
adb -s "${IP}:5555" shell settings delete secure settingsApp:deviceUsageData:value >/dev/null 2>&1 || true
adb -s "${IP}:5555" shell settings put global com.amazon.tv.settings.featured_item_video_enabled 1 >/dev/null 2>&1 || true
adb -s "${IP}:5555" shell settings put global com.amazon.tv.settings.featured_item_video_volume 1.0 >/dev/null 2>&1 || true
adb -s "${IP}:5555" shell settings put secure screensaver_enabled 1 >/dev/null 2>&1 || true
adb -s "${IP}:5555" shell settings put system screen_off_timeout 300000 >/dev/null 2>&1 || true

echo "==> Riattivazione di tutti i pacchetti Amazon disabilitati..."
for pkg in $(adb -s "${IP}:5555" shell pm list packages -d | sed 's/package://g' | tr -d '\r'); do
  if [[ "$pkg" == com.amazon.* ]]; then
    adb -s "${IP}:5555" shell pm enable "$pkg" >/dev/null 2>&1 || true
  fi
done
adb -s "${IP}:5555" shell ime enable com.amazon.tv.ime/.FireTVIME >/dev/null 2>&1 || true
adb -s "${IP}:5555" shell ime set com.amazon.tv.ime/.FireTVIME >/dev/null 2>&1 || true

echo "Ripristino completato! Riavvia la Fire Stick per applicare tutto."
