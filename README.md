# MiSTer Monitor for Echo Show

Version 0.1.9 is an independent Android display client for chipster6502's MiSTer Monitor server. Intended device: Echo Show 5 first generation running LineageOS / Android 11. Minimum supported Android version: 8.0. No root or Google Play Services required; a ScreenScraper account is optional.

## What's new in 0.1.9

- **Boots straight into the dashboard.** A boot receiver opens the app after Android starts, and a swipe-only lock screen is dismissed automatically (a PIN or pattern is never bypassed). See *Start automatically after boot*.
- **Detailed layout redesign.** Title and details line up with the top of the cover; release year, genre and developer share one line under the title, leaving more room for the description. The bottom row holds the countdown bar (under the cover), the Super Attract Mode logo, the remaining time, and the console logo in the bottom-right corner.
- **More cover sources.** When neither the published pack nor the MiSTer has a cover, the app tries libretro-thumbnails (about 40 systems, matched by ROM file name), then ScreenScraper if you enter an account in Settings.
- **No-cover plate.** Games without any cover show a tinted plate with the system's logo (or name) and the game's region.
- **Philips CD-i logo** added (from the Batocera Carbon theme fork, CC BY-NC-SA).
- **TV commercials.** When SAM plays a commercial (SAM video mode) a *TV COMMERCIAL* tag appears and the bar turns orange.
- Pack descriptions decode HTML entities such as `&quot;`.

## SAM controls

Tap the SAM logo for the approved two-by-two touch panel: Next game, Play this
game, Pause/Resume, and Ignore this game. Ignore asks for confirmation. The badge
also stays visible in artwork-only mode. The corner menu includes Attract mode
controls so the panel remains accessible without a visible SAM badge.

Actual commands require server and SAM support described in SAM_CONTROL_API.txt.
The currently available status-only server does not implement that endpoint.
Buttons stay disabled until the server explicitly advertises supported actions;
the panel explains missing support. A successful HTTP acknowledgement is required;
the client never pretends that a local pause controlled SAM. Paused state and
resumed timing come from fresh snapshots. Commands are sent once, without automatic
retry. The server must reject stale selections and deduplicate request IDs.

Validation: existing policy, UDP discovery, pack catalog and SAM timing tests pass;
11 new capability/paused-timing checks pass; native Java compilation and APK v2/v3
signature verification pass. No physical-device UI or live command API validation
has been possible for this release. No remote server modification is bundled.

## Setup

Setup has two parts: the MiSTer Monitor **server** on the MiSTer, and this app on the Echo Show. The app is only a display: it shows nothing until the server is running.

### 1. MiSTer: install and start the server

1. In *Update All*, enable **MiSTer Monitor** (**Settings → Tools & Scripts**, Update All 2.10 or newer), or install it from *MiSTer Companion*'s **Install Center**. Optionally enable the artwork packs under **Settings → Extra Content → Game Artwork DBs**. Run the update.
2. **Then run `MiSTer_Monitor` once from the MiSTer's Scripts menu.** Downloading the files is not enough. Running the script turns on auto-start at boot, sets `log_file_entry=1` in `MiSTer.ini` (without it the server can't see which game is loaded), and starts the server. Running it again later is safe and restarts the server.
3. Check the server from any computer on the same network: open `http://<MISTER_IP>:8081/status/snapshot` in a browser. It should show a short JSON reply with `core` and `game`. If the page doesn't load, the server isn't running; see *Troubleshooting* below.

See the server's own guide for details: https://github.com/chipster6502/MiSTer_monitor/blob/main/docs/installation.md

### 2. Echo Show: install the app

1. Copy `MiSTer-Monitor-EchoShow-v0.1.9.apk` to the Echo Show, open it in a file manager, and allow that file manager to install unknown apps if Android asks.
2. Open **MiSTer Monitor**. On a fresh install, it discovers the server on your local network; there is no default IP address.
3. Use **Settings** to change the IP or port. Keep the Echo Show and MiSTer on the same network.
4. Tap the screen once to reveal the options button. While it is visible, tap the artwork to fill the screen, or tap the details to read the full description. Tap again to leave artwork-only mode.

### 3. Echo Show: make it a dedicated display

- **Screen lock: None or Swipe.** In Android Settings → Security → Screen lock. The app shows over a swipe lock and dismisses it by itself, but a PIN, pattern or password stays up until someone unlocks it, and the app pauses while it is covered.
- **Open after boot and as Home app:** see *Start automatically after boot* below (two ADB commands, or **Choose Home app** in the app's menu).
- Power the Echo from the MiSTer's USB if you want it to switch on and off with the MiSTer.

### Troubleshooting

| What you see | Check |
| --- | --- |
| The app keeps searching or shows offline | Open `http://<MISTER_IP>:8081/status/snapshot` from a PC. No answer means the server isn't running: run `MiSTer_Monitor` from the MiSTer's Scripts menu. If it stops again after a reboot, run it once more so it re-enables auto-start. |
| The server answers, but the app doesn't find it | UDP discovery needs both devices on the same network without guest Wi-Fi isolation or VLANs between them. Enter the MiSTer's IP in the app's Settings instead. |
| The game title shows, but nothing changes when you load games | `log_file_entry=1` is missing from `MiSTer.ini`: run `MiSTer_Monitor` from the Scripts menu again. |
| After a reboot the Echo shows its lock screen or launcher instead of the app | The app can't open itself at boot without two permissions: run the two commands under *Start automatically after boot*. A swipe lock is dismissed by the app; a PIN, pattern or password is not, so set the screen lock to None or Swipe. |
| No covers for some games | Enable the artwork packs in Update All. The app also tries online sources; see *Artwork and slow lookups*. |
| No SAM badge or countdown | These need an extra hook in the Monitor server that isn't part of the upstream server or of this repo yet. Everything else works without it. A Monitor update also removes the hook. |
| Nothing answers on the MiSTer at all (no SSH, no FTP, no port 8081), but it still answers ping | The MiSTer's Linux side is stuck. Switch the MiSTer off and on. |

### Install over ADB

With network ADB enabled and the device authorized (replace `<ECHO_SHOW_IP>` with the display's current IP):

```powershell
adb connect <ECHO_SHOW_IP>:5555
adb -s <ECHO_SHOW_IP>:5555 install -r MiSTer-Monitor-EchoShow-v0.1.9.apk
adb -s <ECHO_SHOW_IP>:5555 shell am start -n org.mistermonitor.echo/.MonitorActivity
```

The APK uses a development signing certificate. Keep the original build's `.build/development.p12` if you build updates that should install over it. A build using a different signing key requires uninstalling the old app first, which clears its settings and artwork cache. This is a sideloaded prototype, not a Play Store release.

## Display options

The main page centers uncropped artwork above the game title, against a dark blurred copy of the cover. Long titles wrap and reduce the cover height as needed. Trailing English articles (The, A, An) move to the front for display without changing artwork matching. A system logo appears at the upper left in the centered layout, or in the bottom-right corner of the details layout; cores without a bundled logo show their name. There is no MiSTer Monitor logo, header or tab bar. Tap once to reveal the top-right three-dot button, which opens Now playing, System, Achievements, Settings and Artwork only and hides after eight seconds. With the button visible, tap the artwork for an uncropped artwork-only view; tap again to restore the title.

Settings offer exactly two layouts: centered cover with title underneath, or cover on the left with game details on the right. Release year, genre, developer and game description can each be selected independently. Selecting any detail automatically uses the left layout; turning all details off uses the centered layout. Selecting the game-details layout enables all four fields as a starting point. There is no separate left-cover/title-only layout. Tap the details area to read the full description in a dialog.

The cover-style selector chooses **3D box art** or **2D cover** from the published MiSTer artwork repositories. The first lookup needs Internet access, but downloaded images and catalogs are cached. Cover styles have separate cache keys. If a game cannot be matched or the selected style cannot be downloaded, the app falls back to its installed MiSTer cover; this cover may be a different style. The current artwork source is shown in Settings. The app does not generate 3D artwork or modify the MiSTer's installed style.

## Start automatically after boot

Since 0.1.9 the app opens itself after boot. Android 10+ only allows this when the app may display over other apps, so grant that once after installing, and make it the Home app:

```powershell
adb -s <ECHO_SHOW_IP>:5555 shell appops set org.mistermonitor.echo SYSTEM_ALERT_WINDOW allow
adb -s <ECHO_SHOW_IP>:5555 shell cmd role add-role-holder android.app.role.HOME org.mistermonitor.echo
```

Turn the lock screen off (`adb shell locksettings set-disabled true`, which only works with no PIN, pattern or password set). On LineageOS 18.1 even a swipe-only lock reports itself as secure, so the app stays behind it. The app never bypasses a PIN, pattern or password.

For a complete first-time setup of a new MiSTer and Echo Show, see [docs/SETUP.md](docs/SETUP.md).

To keep network ADB on across reboots on LineageOS (it switches itself off at boot), and to stop Android forgetting the authorized PC after seven days:

```powershell
adb -s <ECHO_SHOW_IP>:5555 shell setprop persist.adb.tcp.port 5555
adb -s <ECHO_SHOW_IP>:5555 shell settings put global adb_enabled 1
adb -s <ECHO_SHOW_IP>:5555 shell settings put global adb_allowed_connection_time 0
```

Any device on your network can then reach ADB on port 5555, but only authorized computers can use it.

The app can also be selected as Android's default Home app by hand. In the app, open the three-dot menu, choose **Choose Home app**, and select **MiSTer Monitor**. Android will open it after boot (after unlocking if a lock screen is configured) and whenever Home is pressed. Selecting a Home app is a separate step from installing the APK.

The three-dot menu also includes **Android settings**, so you can change the Home app back to your regular launcher. Back returns to Now playing and does not close the app while it is the Home app. This is a launcher option, not a locked kiosk.

## Features

- Automatic UDP server discovery on fresh installs, with manual address fallback.

- Landscape fullscreen dashboard with current game and system.
- Optional release year, genre, developer and English description from published packs.
- Two-second status polling and automatic reconnection.
- Covers from the published packs, the MiSTer's installed pack, libretro-thumbnails, and optionally ScreenScraper, loaded asynchronously.
- Aspect-ratio-preserving artwork display and fullscreen artwork mode.
- Local artwork cache, limited to approximately 100 MB; Android may evict cache files.
- Stale artwork rejected when a game changes during download.
- CPU, memory, SD free space, uptime and network details, refreshed approximately every ten seconds.
- Optional RetroAchievements summary and unlock popup, using credentials already configured on the MiSTer. This client does not record achievements. Trophy browsing is not implemented yet.
- After three minutes offline, a dimmed clock uses the Android system's time and timezone. Touch wakes the dashboard; the MiSTer returning online restores normal brightness.

The app keeps the screen awake while it is visible, including standby. It does not power the panel off, wake a sleeping Android device, or bypass a secure Android lock screen. It opens after boot and, as the default Home app, when Home is pressed. Exiting or switching apps stops polling. The standby setting can be disabled.

## Server discovery

The client broadcasts `MMON_DISCOVER_V1` to UDP port 51234, both globally and to active interfaces' subnet broadcast addresses. It accepts `MMON_SERVER_V1:<port>` replies and uses the reply's source IPv4 address and advertised HTTP port. A search lasts approximately 2.4 seconds and retries every 15 seconds when no server is found. One server is selected automatically; multiple distinct servers prompt a chooser. The chosen address is remembered. HTTP snapshot polling still validates the server's response.

In Settings, leave the address empty and Save to enable discovery. Entering an address switches to manual mode. Existing saved addresses are preserved when updating from earlier versions. In discovery mode, an unreachable saved address triggers rediscovery after 60 seconds; manual addresses are not replaced automatically. Searches stop when the app leaves the foreground.

UDP discovery requires a shared broadcast network. Guest Wi-Fi isolation, VLAN boundaries and firewall rules can block it; use a manual hostname or IP in those cases. No server modification or account is required.

## Artwork and slow lookups

Install artwork packs through Update All's **Extra Content → Game Artwork DBs** for systems you use. `/media/artwork` returns 404 when it cannot find a pack image. A large CHD may make hash-based lookup slow on the MiSTer. This app displays the title immediately, limits artwork retries, and never explicitly calls the expensive `/status/rom/details` endpoint.

The client also downloads published pack catalogs (`gameinfo.tsv`, `index.tsv`, and `synopsis_en.tsv`) directly over HTTPS. It resolves exact names and known disc variants before attempting a unique normalized title. Ambiguous regional matches are skipped instead of guessed. Catalog files refresh after seven days when fetched again; an older cached file remains usable when offline. Metadata is not available for every game. The source pack's values are displayed without treating them as independently verified facts. No direct ScreenScraper account lookup is performed.

If neither has a cover, the app tries libretro-thumbnails' `Named_Boxarts` for the system, named after the ROM file (No-Intro/Redump names), for about 40 consoles, handhelds and computers. Arcade is excluded because libretro names arcade images after MAME descriptions.

### ScreenScraper (optional)

Enter a ScreenScraper developer ID and password plus your ScreenScraper username and password in Settings to use it as the last cover source. ScreenScraper requires every app to use its own developer credentials; request them on the screenscraper.fr forum. The app first looks up the exact ROM (the checksums, file name and size the server already sends in each snapshot), then a title search whose result is only accepted when a game name matches. Compilation images flagged by the server are never text-searched. Results are cached like other covers, and lookups only happen when every other source has failed, to save your daily quota. Credentials stay in the app's private settings.

If no cover is found anywhere, a tinted plate shows the system's logo (or name) and the game's region tag. Clearing the artwork cache also clears downloaded catalogs. Selecting a metadata field keeps the details layout even when metadata is unavailable, with a clear missing-match message.

## Build from source

This source uses only Android framework classes and Java. Install a JDK (17 or 21) and the official Android SDK **Build Tools 35.0.0** plus **Platform 30** (Platform 35 also works; targetSdk stays 30). Then run:

```powershell
python build.py --jdk "C:\path\to\jdk-17" --platform "C:\path\to\sdk\platforms\android-30" --build-tools "C:\path\to\sdk\build-tools\35.0.0"
```

The script runs host-side policy tests, compiles resources and Java, converts bytecode with D8, zip-aligns, signs, and verifies the APK. Output is written beside this source folder. It does not require Android Studio or Gradle. Linux/macOS builds can use corresponding official SDK tools with the same script.

If Windows sandbox filesystem restrictions prevent javac from reading SDK archives, pass `--ecj C:\path\to\ecj-3.37.0.jar` to use the Eclipse Java compiler instead. The supplied APK was compiled with ECJ 3.37.0.

## Validation

The supplied APK compiled successfully, passed 31 client-policy checks and 16 pack-catalog checks plus local UDP integration checks (request/reply, invalid responses, duplicates, multiple servers, timeout and cancellation), and passed APK v2/v3 signature verification. Catalog checks cover disc aliases, metadata joins, ambiguous regions, malformed input and style URL selection. A live test against the published PSX catalog resolved the Japanese Devil Children compilation and successfully decoded both its 680 x 680 2D cover and 474 x 600 3D cover. Native rendering and discovery on the Echo Show still require physical-device verification; the approved browser mockups were checked separately.

A live LAN test using the same Java discovery implementation successfully found the existing MiSTer Monitor server without a configured server IP.

Build and signing validation can be performed on a computer. Actual rendering, touchscreen operation, brightness behavior and long-running stability require installation on the Echo Show. The interface is custom drawn for touchscreen use; full accessibility navigation is not implemented in this prototype.

Suggested device checks:

1. Load a game: title appears promptly; artwork appears if the MiSTer pack contains it.
2. Switch games during an artwork request: the previous cover must not appear on the new game.
3. Open System and confirm values against the MiSTer API.
4. Disconnect the MiSTer: the client shows offline and dims after three minutes; reconnect it and confirm recovery.
5. Change the configured address, then restore it; verify that cached state from another server does not appear.
6. Close and reopen the app; confirm settings persist.

## Attribution

This is original Android client code communicating with the documented HTTP API. No ESP32 firmware or Python server source is bundled. The upstream server remains installed and updated separately:

https://github.com/chipster6502/MiSTer_monitor

This client source is provided under the MIT license in `LICENSE`.

System-logo attribution is listed in `ARTWORK_CREDITS.txt`, also accessible through the app's **Artwork credits** menu. Carbon artwork is CC BY-NC-SA; converted PNGs are distributed under CC BY-NC-SA 4.0 and remain separate from the MIT source license. The original upstream notice, whose heading names 2.0 while its body names 4.0, is preserved in `res/raw/carbon_notice.txt`. The bundled artwork carries NonCommercial and ShareAlike conditions; an MIT code license does not remove them.



## SAM status display

The centered layout has the console logo upper left and the SAM logo with the remaining time upper right. In the details layout the bottom row holds a countdown bar running under the cover, the Super Attract Mode logo left-aligned with the text, the remaining time centred between the two logos (teal in the last ten seconds), and the console logo in the bottom-right corner. Tap the SAM logo or time to open the SAM controls.

Optional snapshot.sam is read on every poll, independently of game seq. Active SAM with next_game_at shows a countdown anchored to snapshot.timestamp and Android elapsedRealtime, so matching device/server clocks are not required. Repeated identical samples do not restart it; changed deadlines are authoritative. Expired timers show zero while SAM remains active. Active with no finite deadline shows just the logo; inactive, absent, or disconnected status hides both. The progress bar uses `sam.gametimer` as the total. SAM indicators need the local SAM extension on the Monitor server (`sam_status.py` plus a small snapshot hook); an upstream Monitor update removes that hook, and older servers simply show no SAM indicators.

Validation for 0.1.9: 58 client-policy checks, UDP discovery, 16 pack-catalog checks, 15 SAM timing and 11 SAM control checks; Android compilation and APK signature verification. Boot-to-dashboard, the detailed layout, the CD-i plate, libretro fallback and SAM countdown were checked on an Echo Show 5 running LineageOS 18.1. ScreenScraper lookups have not been tested against a live account yet.
