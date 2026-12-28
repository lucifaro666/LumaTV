#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
APK="${1:-$ROOT/dist/luma-tv.apk}"
[ -f "$APK" ] || APK="$ROOT/luma-tv.apk"

if ! command -v adb >/dev/null 2>&1; then
  echo "Errore: adb non trovato. Installa Android platform-tools."
  exit 1
fi

read -r -p "Inserisci l'indirizzo IP della Fire Stick (es. 192.168.1.50): " IP
if [ -z "$IP" ]; then
  echo "IP non valido."
  exit 1
fi

echo "==> Connessione ADB a ${IP}:5555..."
adb connect "${IP}:5555"
read -r -p "Se appare il popup sulla TV, spunta 'Consenti sempre' e premi OK, poi premi INVIO qui... " _
adb -s "${IP}:5555" get-state

read -r -p "Vuoi eseguire il debloat sicuro (pubblicita', telemetria, OTA forzati, Matter)? [s/N]: " DO_DEBLOAT
if [[ "$DO_DEBLOAT" =~ ^[sSyY]$ ]]; then
  echo "==> Debloat sicuro in corso..."
  for pkg in \
    com.amazon.kso.blackbird \
    com.amazon.media.recommendations \
    com.amazon.sneakpeek \
    com.amazon.client.metrics.api \
    com.amazon.tv.fw.metrics \
    com.amazon.wirelessmetrics.service \
    com.amazon.hybridadidservice \
    com.amazon.tv.acr \
    com.amazon.neo.minerva \
    com.amazon.neo.minerva.logcat \
    com.amazon.dp.logger \
    com.amazon.shoptv.client \
    com.amazon.shoptv.firetv.client \
    com.amazon.gamehub \
    com.amazon.minitv.android.app \
    com.amazon.tmm.tutorial \
    com.amazon.storm.lightning.tutorial \
    com.amazon.tv.releasenotes \
    com.amazon.ceviche \
    com.amazon.stillwatching.activity \
    com.amazon.tv.easyupgrade \
    com.amazon.tv.matter \
    com.amazon.tv.mattercohost \
    com.amazon.whisperjoin.middleware.np \
    com.amazon.ods.kindleconnect \
    com.amazon.wifilocker \
    com.amazon.tv.ffsprovisioneeclient \
    com.amazon.tv.support \
    com.amazon.tv.developer.dataservice \
    com.amazon.comms.starktachyon \
    com.amazon.prism.android.service \
    com.amazon.spotify.mediabrowserservice \
    com.amazon.naatyam \
    com.amazon.spiderpork \
    com.amazon.aria \
    com.amazon.hedwig \
    com.amazon.recess \
    com.amazon.cardinal \
    com.amazon.d3 \
    com.amazon.tv.forcedotaupdater.v2 \
    com.amazon.tv.notificationcenter \
    com.amazon.systemnotices \
    com.amazon.uxnotification \
    com.amazon.firetv.troubleshooting \
    com.amazon.connectivitydiag \
    com.amazon.avsyncslider \
    com.amazon.ftv.profilepicker \
    com.android.printspooler \
    com.android.dreams.basic; do
    adb -s "${IP}:5555" shell pm disable-user --user 0 "$pkg" >/dev/null 2>&1 || true
  done
  echo "==> Disattivazione telemetria, annunci personalizzati e autoplay trailer..."
  adb -s "${IP}:5555" shell settings put secure USAGE_METRICS_UPLOAD_ENABLED 0 >/dev/null 2>&1 || true
  adb -s "${IP}:5555" shell settings put secure usage_metrics_marketing_enabled 0 >/dev/null 2>&1 || true
  adb -s "${IP}:5555" shell settings put secure advertisingIdApp:interestBasedAds:value 0 >/dev/null 2>&1 || true
  adb -s "${IP}:5555" shell settings put secure amz_limit_ad_tracking 1 >/dev/null 2>&1 || true
  adb -s "${IP}:5555" shell settings put secure limit_ad_tracking 1 >/dev/null 2>&1 || true
  adb -s "${IP}:5555" shell settings put secure non_amz_limit_ad_tracking 1 >/dev/null 2>&1 || true
  adb -s "${IP}:5555" shell settings put secure settingsApp:appUsageData:value 0 >/dev/null 2>&1 || true
  adb -s "${IP}:5555" shell settings put secure settingsApp:deviceUsageData:value 0 >/dev/null 2>&1 || true
  adb -s "${IP}:5555" shell settings put global com.amazon.tv.settings.featured_item_video_enabled 0 >/dev/null 2>&1 || true
  adb -s "${IP}:5555" shell settings put global com.amazon.tv.settings.featured_item_video_volume 0.0 >/dev/null 2>&1 || true
fi

read -r -p "Vuoi disabilitare anche Music, Photos, Kids, Silk Browser e Live TV Amazon? [s/N]: " DO_AMZ_APPS
if [[ "$DO_AMZ_APPS" =~ ^[sSyY]$ ]]; then
  for pkg in \
    com.amazon.bueller.music \
    com.amazon.bueller.photos \
    com.amazon.tahoe \
    com.amazon.cloud9 \
    com.amazon.tv.livetv; do
    adb -s "${IP}:5555" shell pm disable-user --user 0 "$pkg" >/dev/null 2>&1 || true
  done
fi

read -r -p "Vuoi disabilitare Alexa, Whisperplay secondari e salvaschermo Amazon? [s/N]: " DO_ALEXA
if [[ "$DO_ALEXA" =~ ^[sSyY]$ ]]; then
  for pkg in \
    com.amazon.vizzini.ftvcds \
    com.amazon.alexamediaplayer.runtime.ftv \
    com.amazon.alexa.externalmediaplayer.fireos \
    com.amazon.alexa.datastore.app \
    com.amazon.alexadirectivebrokerservice \
    com.amazon.whad \
    com.amazon.wha.mediabrowserservice \
    com.amazon.whasettings \
    com.amazon.audiohome \
    com.amazon.tv.alexaalerts \
    com.amazon.tv.alexanotifications \
    com.amazon.firetv.androidskillconnectioncapability \
    com.amazon.whisperplay.contracts \
    com.amazon.whisperplay.service.install \
    com.amazon.cast.sink \
    com.amazon.dialservice \
    com.amazon.awvflingreceiver \
    com.amazon.ftv.screensaver; do
    adb -s "${IP}:5555" shell pm disable-user --user 0 "$pkg" >/dev/null 2>&1 || true
  done
  adb -s "${IP}:5555" shell settings put secure screensaver_enabled 0 >/dev/null 2>&1 || true
  adb -s "${IP}:5555" shell settings put system screen_off_timeout 1200000 >/dev/null 2>&1 || true
fi

echo "==> Limitazione in background del launcher Amazon e ottimizzazione animazioni..."
for pkg in com.amazon.tv.launcher com.amazon.bueller.photos com.amazon.device.software.ota com.amazon.diode com.amazon.adep com.aurora.store; do
  adb -s "${IP}:5555" shell cmd appops set "$pkg" RUN_ANY_IN_BACKGROUND ignore >/dev/null 2>&1 || true
  adb -s "${IP}:5555" shell cmd appops set "$pkg" RUN_IN_BACKGROUND ignore >/dev/null 2>&1 || true
done
adb -s "${IP}:5555" shell settings put global window_animation_scale 0.5 >/dev/null 2>&1 || true
adb -s "${IP}:5555" shell settings put global transition_animation_scale 0.5 >/dev/null 2>&1 || true
adb -s "${IP}:5555" shell settings put global animator_duration_scale 0.5 >/dev/null 2>&1 || true
adb -s "${IP}:5555" shell settings put global hdmi_control_enabled 1 >/dev/null 2>&1 || true
adb -s "${IP}:5555" shell settings put global hdmi_control_auto_device_off_enabled 1 >/dev/null 2>&1 || true

if [ -f "$APK" ]; then
  echo "==> Installazione di $APK..."
  adb -s "${IP}:5555" install -r "$APK"
  adb -s "${IP}:5555" shell cmd package compile -m speed-profile -f com.igor.firelauncher >/dev/null 2>&1 || true
  echo "==> Attivazione servizio Accessibilita' LumaTV..."
  adb -s "${IP}:5555" shell settings delete secure enabled_accessibility_services >/dev/null 2>&1 || true
  sleep 0.5
  adb -s "${IP}:5555" shell settings put secure enabled_accessibility_services com.igor.firelauncher/com.igor.firelauncher.HomeInterceptorService
  adb -s "${IP}:5555" shell settings put secure accessibility_enabled 1
  adb -s "${IP}:5555" shell am start -n com.igor.firelauncher/.MainActivity >/dev/null
  echo ""
  echo "Completato! LumaTV e' installata e aperta sulla tua Fire Stick."
else
  echo "Attenzione: APK non trovato ($APK). Scarica luma-tv.apk dalla pagina Releases o esegui ./build.sh."
fi
