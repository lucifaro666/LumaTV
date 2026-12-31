<div align="center">

# LumaTV

**Ultra-lightweight Fire TV Stick & Android TV / Google TV launcher + Live TV (Tuner / ExoPlayer) + Jellyfin & Stremio Continue Watching**

*No root • No Gradle • No ads • R8-shrunk to **~674 KB***

![APK Size](https://img.shields.io/badge/APK-674%20KB-2563EB?style=flat-square)
![Platform](https://img.shields.io/badge/Fire%20OS%207%20%7C%20Android%20TV-Android%209%2B-0EA5E9?style=flat-square)
![Build](https://img.shields.io/badge/Build-aapt2%20%2B%20R8%20(No%20Gradle)-10B981?style=flat-square)
![License](https://img.shields.io/badge/License-MIT-slate?style=flat-square)

| **Fire OS 7 (Fire TV Stick)** | **Android TV 12 (Sony BRAVIA)** |
| :---: | :---: |
| ![LumaTV Home Fire OS](screenshots/home.png?raw=true&v=4) | ![LumaTV Home Android TV](screenshots/home-androidtv.png?raw=true&v=2) |
| ![LumaTV Fire OS Live TV Demo](screenshots/demo.gif?raw=true&v=2) | ![LumaTV Android TV Demo](screenshots/demo-androidtv.gif?raw=true&v=1) |
| *Home + Built-in Live TV (ExoPlayer + EPG)* | *Gaussian Glow + HDMI Inputs + Android TV Settings* |

</div>

---

## Real-world Benchmark (Fire TV Stick `AFTSS` / 900 MB RAM)

| Metric | Stock Fire OS 7 | With LumaTV + Debloat | Improvement |
|---|---:|---:|---:|
| **Free storage (`/data`)** | 1.0 GB (79% used) | **2.6 GB (46% used)** | **+1.6 GB freed** |
| **Available RAM** | ~243 MB | **~325+ MB** | **+80+ MB** |
| **Disabled Amazon packages** | 1 | **74+** | Reversible via `restore.sh` |
| **Launcher APK size** | — | **674 KB** *(R8-shrunk)* | Includes ExoPlayer + EPG + IPTV + Tuner/HDMI |

---

## Features

- **Clean TV-native Home screen**:
  - Symmetric **6-column full-bleed `16:9` banner grid** (auto-populates with all installed apps and official Android TV banners; extra apps wrap cleanly to row 2+).
  - Compact single-line header with **LumaTV** vector logo, clock, date, lightweight **weather** (`open-meteo.com`, no API key, refreshed every 30 min) and a one-click **Power (`⏻`)** standby button (with HDMI-CEC support).
  - **Dynamic wallpapers** (`1280×720 RGB_565`, ~1.8 MB, released in `onStop()` / `onTrimMemory()`): works out of the box with **Picsum (Unsplash)** or optional **Unsplash API** with custom key & theme. Adjustable interval (`Off / 30s / 60s / 2m / 5m`, default **5 min**).
  - **Adaptive Fire OS & Android TV / Google TV UI**: automatically detects the platform, hides Amazon-only controls on Android TV, switches Settings shortcuts to native Android TV intents, and shows an **HDMI / External Inputs** quick picker on Smart TVs (`TvInputManager`).
  - **Built-in Ambient Clock Screensaver & Home Auto-Standby**: pure-black burn-in-safe drifting clock (`Off / 2m / 5m / 10m`) plus configurable Home auto-standby (`10 / 20 / 30 / 60 min / Never`).
- **Built-in Live TV (Auto Hardware Tuner / ExoPlayer 2.19.1)**:
  - **Auto hardware TV tuner detection**: on Smart TVs with a built-in DTT/Sat tuner (e.g. Sony BRAVIA), **TV Live** launches the native TV tuner automatically; on Fire Stick / streaming boxes it opens the built-in **ExoPlayer** IPTV player (selectable manually via *Settings → Sorgente TV Live*).
  - **Navigable EPG timeline**: press **Right** while the OSD banner is open to browse up to 8 upcoming programs (12h) with full descriptions, and **Left** to return to the live show.
  - Tuned **`DefaultLoadControl`** (8 MB buffer cap, `2.5s–12s` live buffer) for faster channel zapping and low RAM on 900 MB sticks + **in-memory M3U & 20-min EPG cache**.
  - **Sleep Timer** (`Off / 15 / 30 / 60 / 90 min`): press `Play/Pause` inside Live TV (or set a default in Settings); shows countdown in the OSD banner and cleanly exits so the TV can sleep.
  - Plays classic HLS MPEG-TS, **HLS v6 CMAF/fMP4**, **DASH `.mpd`**, and redirect-based streams (`forceUserAgent` + forced `APPLICATION_M3U8` MIME type).
  - Ships with a deduplicated Italian DTT **LCN-ordered** playlist (`1 Rai 1`, `2 Rai 2`, ...), or paste any custom M3U/M3U8 URL.
  - **Resumes the last watched channel** fullscreen on reopen + keeps screen awake (`FLAG_KEEP_SCREEN_ON`).
  - **Favorites** (long-press `OK` to pin channels at the top in yellow) + **quick search** (`MENU` or `Right`).
  - **Rich OSD banner**: video resolution, fps, audio codec/channels/language + streaming XMLTV **EPG** (current program, progress bar, short description, and **Next up**).
- **Continue Watching**:
  - **Jellyfin (`12.x`)**: authenticates with `Authorization: MediaBrowser Token="..."`, loads *Resume* + *NextUp* with 16:9 backdrops and progress bar, and **deep-links directly into the episode/movie** (`StartupActivity` + `ItemId`).
  - **Stremio**: connect via `Email + Password` (exchanged once for `authKey` — password is **never stored**) or paste `authKey` directly to sync your library automatically.
  - **Android TV `WatchNextPrograms`**: supported natively on standard Android TV / Google TV devices.
- **LumaTV Settings & Optimization**:
  - One-tap **Free RAM** (kills background processes, trims cache, releases wallpaper bitmap).
  - **Reorder & Show/Hide Home apps** directly from LumaTV Settings (custom slot ordering persisted automatically).
  - **Direct Fire TV settings shortcuts** (`Wi-Fi`, `Display & Sounds`, `Remote & Bluetooth`, `Apps`, `My Fire TV`, `Accessibility`) bypassing Amazon's launcher.
  - Built-in **RAM & Storage** status popup and **Open Amazon Home (5 min)** fallback.
- **Rootless Fire OS 7 integration**:
  - `BootReceiver` launches LumaTV automatically on boot.
  - `HomeInterceptorService` (Accessibility) covers Amazon's Home with a dark `LumaTV` splash during Android 9's 5 s `APP_SWITCH_DELAY_TIME` and snaps back to LumaTV (long-press Home still opens Quick Settings).
  - Remote remapping on Fire TV Stick Lite: **TV** button → Live TV, **Mic** button (when Alexa is disabled) → instant jump to LumaTV Home.

---

## Compatibility

Compiled with `minSdkVersion 22` (Android 5.1) and `targetSdkVersion 28` (Android 9).

| Device / OS | Status | Notes |
|---|---|---|
| **Fire TV Stick HD / Lite 1st gen (`AFTSS` / `sheldon`) — Fire OS 7.7.1.8** | Tested | All features verified |
| **Other Fire OS 7 devices (Android 9)** *(Stick 3rd gen, 4K Max 1st gen, Cube 2nd gen)* | Expected compatible *(untested)* | Same OS/Settings/Accessibility stack |
| **Fire OS 6 (Android 7.1)** *(e.g. Stick 4K 1st gen)* | Partial *(untested)* | App & ExoPlayer work; some debloat/`appops` commands may differ |
| **Fire OS 5 (Android 5.1)** | Partial *(untested)* | APK installs; `com.amazon.tv.settings.v2` shortcuts differ |
| **Fire OS 8 (Android 11+)** | Untested | Stricter restrictions on boot, Accessibility & debloat |
| **Android TV / Google TV** *(tested on Sony BRAVIA Android TV 12)* | Tested | Native UI, auto hardware TV tuner & **HDMI Inputs** picker; install `luma-tv.apk` only (**do not** run `install.sh`) |
| **Fire TV with Vega OS** | Not compatible | Non-Android OS (no APK support) |

---

## Quick Install (no build required)

1. Download `luma-tv.apk` from **Releases** together with `install.sh` (Linux/macOS) or `install.bat` (Windows).
2. Enable **ADB Debugging** on your Fire Stick (*Settings → My Fire TV → Developer Options*).
3. Run the installer:
   - **Linux / macOS**:
     ```bash
     chmod +x install.sh
     ./install.sh
     ```
   - **Windows**: double-click `install.bat`.

To revert all disabled Amazon packages and Accessibility:
```bash
chmod +x restore.sh
./restore.sh
```

---

## Build from Source (no Gradle!)

Requires **Java JDK**, **Python 3**, and **Android SDK** (`build-tools` + `platforms`).

```bash
export ANDROID_HOME="$HOME/Android/Sdk"
chmod +x build.sh
./build.sh
```

`build.sh` downloads the minimal **ExoPlayer 2.19.1** JARs automatically and outputs `dist/luma-tv.apk`.

---

<details>
<summary><b>🇮🇹 Versione Italiana (clicca per espandere)</b></summary>

### Cos'è LumaTV
Launcher ultra-leggero (**`674 KB`** con shrinking R8, senza root e senza Gradle) per **Amazon Fire TV Stick** e **Android TV / Google TV** (testato su Sony BRAVIA) con rilevamento automatico **Tuner TV / Ingressi HDMI**, **TV Live integrata (ExoPlayer 2.19.1 + EPG navigabile)**, sfondi dinamici, salvaschermo orologio, standby automatico Home, meteo e **Continua a guardare** per **Jellyfin** e **Stremio**.

### Risultati reali su Fire TV Stick (`AFTSS` / 900 MB RAM)
- **Spazio libero (`/data`)**: da **`1,0 GB`** (79% usato) → **`2,6 GB`** (46% usato) — **`+1,6 GB` recuperati**.
- **RAM disponibile**: da **`~243 MB`** → **`~325+ MB`**.
- **Pacchetti Amazon disabilitati**: **`74+`** *(tutti reversibili con `restore.sh`)*.

### Installazione rapida
- **Su Fire TV Stick (Fire OS 7)**:
  1. Scarica `luma-tv.apk` dalla pagina **Releases** insieme a `install.sh` (Linux/macOS) o `install.bat` (Windows).
  2. Attiva **Debug ADB** sulla Fire Stick (*Impostazioni → La mia Fire TV → Opzioni sviluppatore*).
  3. Esegui `./install.sh` (o doppio clic su `install.bat`) e inserisci l'IP della Fire Stick.
- **Su Android TV / Google TV (es. Sony BRAVIA)**:
  - Installa solo `luma-tv.apk` (via ADB o file manager): LumaTV si adatta automaticamente a Android TV, attiva il pulsante **Ingressi** HDMI e apre il **Tuner TV nativo** sulla tile *TV Live*. *(Non eseguire `install.sh` su Android TV.)*

### Controlli TV Live (modalità IPTV integrata)
- **Su / Giù**: zapping tra i canali (dopo la ricerca il filtro si azzera da solo così Su/Giù scorre l'intera lista).
- **Destra / Info**: apre il banner OSD (risoluzione, fps, audio, EPG); premi ancora **Destra** per scorrere i programmi successivi (fino a 8 programmi / 12 ore) e **Sinistra** per tornare al programma in onda.
- **OK / Sinistra** *(a banner chiuso o sul live)*: apre la lista canali sul canale corrente.
- **MENU / Cerca**: apre la lista con focus già nella ricerca (anche da lista aperta).
- **Tieni premuto OK** su un canale: aggiungi/rimuovi dai **Preferiti (`★`)**.
- **Play / Pausa**: apre lo **Sleep Timer** (`15 / 30 / 60 / 90 min`) con conto alla rovescia nel banner OSD.

### Configurazione dopo l'installazione
Apri **Impostazioni** in alto a destra su LumaTV per configurare: **Ingressi HDMI** (su Smart TV), **Sorgente TV Live** (`Auto / Tuner TV / IPTV`), **Ordina app nella Home**, mostra/nascondi app, **Salvaschermo orologio** (anti burn-in su fondo nero), **Standby automatico Home** (`10 / 20 / 30 / 60 min / Mai`), **Sleep Timer predefinito TV**, sfondi dinamici, **Jellyfin** (URL server + API Key), **Stremio** (Email+Password usate una sola volta per ottenere `authKey`, mai salvate), lista M3U, meteo e **Libera RAM**.

</details>

---

## Disclaimer

- LumaTV does **not** host or distribute copyrighted content. It is solely a launcher and media player for free/public streams or user-provided playlists.
- All debloating performed by `install.sh` / `install.bat` uses `pm disable-user --user 0` and is completely reversible via `restore.sh`.
