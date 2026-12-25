# LumaTV

Launcher ultra-leggero per **Amazon Fire TV Stick** (testato su **Fire OS 7.7.1.8 / Android 9**, modello `AFTSS`) con **TV Live integrata (ExoPlayer 2.19.1)**, guida **EPG italiana**, sfondi dinamici e **Continua a guardare** per **Jellyfin** e **Stremio**.

> **APK finale: ~2,2 MB** — zero pubblicità, zero servizi inutili in background.

---

## Compatibilità

L'APK è compilato con `minSdkVersion 22` (Android 5.1) e `targetSdkVersion 28` (Android 9).

| Dispositivo / Sistema | Stato | Note |
|---|---|---|
| **Fire TV Stick HD / Lite 1ª gen (`AFTSS` / `sheldon`) — Fire OS 7.7.1.8** | Testato | Tutte le funzioni verificate |
| **Altre Fire TV con Fire OS 7 (Android 9)** *(Stick 3ª gen, 4K Max 1ª gen, Cube 2ª gen, TV Fire OS 7)* | Atteso compatibile *(non testato)* | Stessa piattaforma OS/Settings/Accessibilità |
| **Fire OS 6 (Android 7.1)** *(es. Stick 4K 1ª gen)* | Parziale *(non testato)* | App e ExoPlayer ok; alcuni pacchetti debloat/`appops` possono variare |
| **Fire OS 5 (Android 5.1)** | Parziale *(non testato)* | APK installabile, ma mancano le scorciatoie `com.amazon.tv.settings.v2` |
| **Fire OS 8 (Android 11+)** | Da verificare | Restrizioni più rigide su boot, Accessibilità e debloat |
| **Android TV / Google TV** *(non Fire OS)* | Parziale *(non testato)* | Launcher/TV ok (usa anche `WatchNextPrograms`); **non** eseguire `install.sh` |
| **Fire TV con Vega OS** | Non compatibile | Sistema non Android (non supporta APK) |

---

## Funzionalità principali

- **Home pulita in stile TV moderna**:
  - Griglia simmetrica a **6 colonne** con banner ufficiali Android TV full-bleed `16:9` (le app extra vanno automaticamente in 2ª riga).
  - Si riempie automaticamente con **tutte le app installate** sulla Fire Stick.
  - Logo **LumaTV**, orologio e data compatti su una sola riga.
- **Sfondi dinamici ultra-leggeri (`RGB_565`, ~4 MB)**:
  - **Picsum (foto Unsplash)** attivo subito senza API key.
  - Supporto opzionale **Unsplash API** (con propria Access Key e tema personalizzato).
  - Intervallo regolabile (`Off / 30s / 60s / 2 min / 5 min`) e rilascio automatico della RAM quando esci dalla Home.
- **TV Live integrata (ExoPlayer 2.19.1)**:
  - Supporta HLS MPEG-TS, **HLS v6 CMAF/fMP4** (Discovery, Real Time, Nove, Giallo, DMAX, ecc.), **DASH `.mpd`** e `User-Agent` automatico (`forceUserAgent=...` per canali Rai).
  - Lista italiana integrata **ordinata secondo numerazione LCN digitale terrestre** (`1 Rai 1`, `2 Rai 2`, ...), personalizzabile con qualsiasi URL M3U/M3U8.
  - **Riprende automaticamente dall'ultimo canale guardato** a schermo intero.
  - **Banner OSD** con risoluzione video, fps, codec audio/lingua + **EPG XMLTV** (titolo, orario e breve descrizione del programma in onda).
- **Continua a guardare**:
  - **Jellyfin** (`12.x` via `Authorization: MediaBrowser Token="..."`): legge *Resume* e *NextUp*, mostra barra di avanzamento e apre **direttamente l'episodio/film** (`StartupActivity` + `ItemId`).
  - **Stremio** (`api.strem.io`): inserisci Email+Password (solo per ottenere `authKey` — la password **non** viene salvata) oppure `authKey` per sincronizzare automaticamente film e serie in sospeso.
  - Supporto nativo Android TV `WatchNextPrograms` (su box Android TV/Google TV standard).
- **Menu Impostazioni LumaTV**:
  - Collegamenti **diretti** a `Wi-Fi e Rete`, `Schermo e Audio`, `Telecomando e Bluetooth`, `Applicazioni`, `La mia Fire TV`, `Accessibilità` (senza passare dal launcher Amazon).
  - Monitor **Stato RAM e Spazio**, gestione liste M3U, sfondi, Jellyfin, Stremio e opzione **Apri Home Amazon (5 min)**.
- **Integrazione Fire OS 7 (senza root)**:
  - `BootReceiver`: avvia LumaTV automaticamente al boot.
  - `HomeInterceptorService` (Accessibilità): intercetta `HomeActivity_vNext` con schermata scura anti-flash (`LumaTV`) durante il ritardo nativo di 5 s di Android 9; pressione lunga su Home continua ad aprire le Impostazioni rapide Fire TV.
  - Rimappatura tasti telecomando Fire TV Stick Lite: tasto **TV** → apre **TV Live**, tasto **Microfono** (se Alexa è disabilitata) → torna istantaneamente alla Home di **LumaTV**.

---

## Installazione rapida (senza compilare)

1. Scarica dalla pagina **Releases** `luma-tv.apk` insieme a `install.sh` (Linux/macOS) oppure `install.bat` (Windows).
2. Sulla Fire Stick attiva **Debug ADB** (*Impostazioni → La mia Fire TV → Opzioni sviluppatore*).
3. Esegui lo script e segui le istruzioni a schermo (ti chiederà IP della Fire Stick e quali blocchi Amazon disabilitare):
   - **Linux / macOS**:
     ```bash
     chmod +x install.sh
     ./install.sh
     ```
   - **Windows**: doppio clic su `install.bat`.

Per ripristinare tutto allo stato originale:
```bash
chmod +x restore.sh
./restore.sh
```

> **Nota sulla firma dell'APK**: se compili con `./build.sh` verrà generata una tua `debug.keystore` locale; in caso di aggiornamento da un APK firmato con un'altra chiave, disinstalla prima la versione precedente con `adb uninstall com.igor.firelauncher`.

---

## Compilazione da sorgenti

Requisiti: **Java JDK**, **Python 3** e **Android SDK** (`build-tools` + `platforms`, nessun Gradle richiesto).

```bash
export ANDROID_HOME="$HOME/Android/Sdk"
chmod +x build.sh
./build.sh
```

Lo script scarica automaticamente le librerie minime di **ExoPlayer 2.19.1** e genera `dist/luma-tv.apk`.

---

## Configurazione dopo l'installazione

Apri **Impostazioni** in alto a destra su LumaTV per configurare:
- **Sfondi dinamici** (intervallo, sorgente `Picsum` o `Unsplash API` con chiave e tema)
- **Continua a guardare (Jellyfin)**: URL server + API Key (nessuna credenziale è inclusa nel codice!)
- **Continua a guardare (Stremio)**: Email + Password (scambiata per `authKey`, mai memorizzata) oppure `authKey`
- **Lista TV M3U**: usa `builtin://italy` per la lista LCN integrata oppure inserisci il tuo URL HTTP/HTTPS

---

## Comandi per pubblicare su GitHub

```bash
git init -b main
git add .
git commit -m "Initial release: LumaTV"
git remote add origin https://github.com/<tuo-utente>/LumaTV.git
git push -u origin main
```

---

## Disclaimer

- LumaTV **non ospita né trasmette** contenuti protetti da copyright: funge esclusivamente da launcher e player per flussi gratuiti/pubblici o playlist M3U inserite dall'utente.
- Tutto il debloat eseguito da `install.sh` / `install.bat` usa `pm disable-user --user 0` ed è reversibile con `restore.sh`.
