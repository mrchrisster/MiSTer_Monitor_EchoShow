# MiSTer Monitor for Echo Show

Android display client for chipster6502's MiSTer Monitor server
(https://github.com/chipster6502/MiSTer_monitor). It turns an Echo Show 5 into a
"now playing" screen for a MiSTer FPGA. GitHub: mrchrisster/MiSTer_Monitor_EchoShow.

See `docs/HANDOFF.md` for the history of the current work and the open task list.

## Target device

- Echo Show 5 (1st gen) running LineageOS, Android 11 (API 30). minSdk 26, targetSdk 30.
- Landscape, small touchscreen. No Google Play Services, no root.
- **Powered from the MiSTer**: it boots when the MiSTer is switched on and loses power when
  the MiSTer is switched off. There is no "Echo on, MiSTer off" state.
- Installed by sideloading over network ADB. The owner works on Windows (PowerShell).

## Layout

- `src/org/mistermonitor/echo/MonitorActivity.java`: almost all of the app. One Activity that draws
  a custom `Dashboard` View on a virtual 960×480 canvas, scaled to fit.
  Pages: Now playing (0), System (1), Achievements (2). Corner three-dot menu opens navigation.
- `src/org/mistermonitor/echo/ClientPolicy.java`: pure-Java rules (address normalization, cache
  names, stale-artwork check, retry delays, title cleanup, system-logo mapping). Host-tested.
- `src/org/mistermonitor/echo/BootReceiver.java`: opens the app after boot (boot-to-monitor work, see HANDOFF).
- `ServerDiscovery`, `PackCatalog`, `SamStatus`, `SamControls`, `SamControlHttp`: discovery, artwork packs and
  attract-mode (SAM) controls; see `SAM_CONTROL_API.txt`.
- `tests/*Test.java`: plain `main()` tests, no JUnit (ClientPolicy, ServerDiscovery, PackCatalog, SamStatus, SamControls).
- `res/drawable-nodpi/system_*.png`: 44 system logos (Carbon theme; CD-i, X68000, 3DO and others from the Batocera Carbon fork, CC BY-NC-SA; see ARTWORK_CREDITS.txt).
- `build.py`: builds the APK **without Gradle**: javac/ECJ → aapt2 → D8 → zipalign → apksigner.

## Build

Originally JDK 17 + Platform 30. On this PC it builds with JDK 21, Platform 35 and Build Tools 35.0.0
(targetSdk stays 30; build.py sets it at link time):

```powershell
python build.py --jdk "C:\Program Files\Microsoft\jdk-21.0.13.21-hotspot" --platform "$env:LOCALAPPDATA\Android\Sdk\platforms\android-35" --build-tools "$env:LOCALAPPDATA\Android\Sdk\build-tools\35.0.0"
```

- Runs host tests first, then builds. Output APK is written to the **parent** folder of the repo
  (`../MiSTer-Monitor-EchoShow-v0.1.9.apk`; the version is hard-coded in build.py).
- Signing key: `.build/development.p12` (password `android`, gitignored). **Keep reusing the same key.**
  Master copy: `%USERPROFILE%\Documents\Codex\2026-09-29\ple\work\android-build\development.p12`
  (cert SHA-256 `8dcf991b…aa69`, the same key that signed the existing v0.1.8 APK).
  A new key means uninstalling the app on the device first, which wipes its settings and cache.
- If javac can't read the SDK on Windows, add `--ecj C:\path\to\ecj-3.37.0.jar`.

### Source of truth
This folder is the git working copy (branch history from GitHub). It started from the **v0.1.8** source in the newest local working copy
(`%USERPROFILE%\Documents\Codex\2026-09-29\ple\outputs\echo-show-monitor`). GitHub is behind: it lacks
`ServerDiscovery`, the SAM code and several tests, so don't rebuild from a GitHub checkout.

## Install / run on device

```powershell
adb connect <ECHO_SHOW_IP>:5555
adb -s <ECHO_SHOW_IP>:5555 install -r ..\MiSTer-Monitor-EchoShow-v0.1.9.apk
adb -s <ECHO_SHOW_IP>:5555 shell am start -n org.mistermonitor.echo/.MonitorActivity
adb -s <ECHO_SHOW_IP>:5555 logcat -s AndroidRuntime ActivityTaskManager
```

## Server API used (HTTP, default port 8081, LAN-only, cleartext)

- `GET /status/snapshot` (polled every 2 s): `seq`, `core`, `core_raw`, `game`, `game_path`, `game_system`, `server_version`.
  `seq` + identity(server, core, game, path) decide whether the current game changed.
- `GET /media/artwork`: image for the *current* game; 404 = no image in the MiSTer artwork pack.
  After downloading, the snapshot is re-read and the image is dropped if the game changed.
- Every 10 s: `/status/system` (`cpu_usage`, `memory_usage`, `uptime_seconds`), `/status/storage`
  (`sd_card.free_gb`), `/status/network` (`interface`, `ip_address`), `/status/retroachievements`
  (`enabled`, `game_matched`, `total`, `unlocked`, `points_earned`, `unlocked_hardcore`,
  `unlocks_tracked`, `event_counter`, `last_unlock_title`, `game_title`).
- **Never call `/status/rom/details`**: it hashes large CHDs and is very slow on the MiSTer.

UDP discovery (README, v0.1.5): broadcast `MMON_DISCOVER_V1` to UDP 51234 (global and per-interface
subnet broadcast); accept `MMON_SERVER_V1:<port>` replies, using the reply's source IPv4. About 2.4 s
per search, retried every 15 s; a chooser if several servers answer; the result is remembered. Empty address in
Settings = discovery mode; an unreachable saved address triggers rediscovery after 60 s.

## Cover sources (tried in order)

1. chipster6502's published pack on GitHub (`PackCatalog`; also year/genre/developer/description).
2. The MiSTer's installed artwork, `GET /media/artwork`.
3. libretro-thumbnails `Named_Boxarts`, named after the ROM file (`ClientPolicy.libretroCoverUrl`; ~40 systems, not arcade).
   DOS (ao486) names are free-form titles: the app fetches the repo's `Named_Boxarts` list via the GitHub
   tree API (cached a week) and matches the MGL name with `ClientPolicy.bestLibretroTitle` (317/356 on the owner's set).
   X68000: after libretro, LaunchBox box art from the bundled `res/raw/x68000_games.tsv` (keyed by MGL name,
   matches reviewed in `tools/x68000_ids.tsv`, rebuilt with `tools/launchbox_x68000.py`); its title screen is the last fallback.
4. ScreenScraper, only when all four Settings fields are filled (dev ID/password + user account):
   `jeuInfos` with the snapshot's `rom_details` (crc32/md5/sha1/size, `ss_romnom`), then `jeuRecherche`
   on `search_name`, accepted only when a returned name matches (`ClientPolicy.sameTitle`); never for
   `container_image`. System IDs follow Skyscraper's `platforms_idmap.csv`.
5. When the details came from Wikipedia: the article's lead image (box art or arcade flyer; `ClientPolicy.wikiImageUrl`).
   Arcade games the server gives no `game_system` (the Laserdisc cores) count as Arcade (`ClientPolicy.gameSystem`).
6. Otherwise a tinted system plate, showing the bundled system logo when there is one.

Game details: the pack's gameinfo/synopsis; for X68000 games, the bundled LaunchBox table ("(LaunchBox)");
otherwise, when the pack has none, the game's English Wikipedia
article (search + REST summary, accepted by `ClientPolicy.wikiAccepts`, shown with "(Wikipedia)", CC BY-SA).

## Behaviour to preserve

- `FLAG_KEEP_SCREEN_ON` while visible. Standby: after 3 min offline (setting "standby", default on) it dims
  to 4% brightness with a clock; it recovers automatically when the server answers; a touch wakes it for 30 s.
- Workers stop in `onPause` and restart in `onResume`, using a `generation` counter to discard stale callbacks.
  Any new background work must respect `active(epoch)`.
- Artwork cache: SHA-256 names in `getCacheDir()`, about 100 MB LRU trim, temp file then rename.
- The Activity is both LAUNCHER and HOME (singleTask). Back never exits while it is the Home app.

## Conventions

- Android framework + Java 8 language level only. **No libraries, no Gradle, no AndroidX.**
- Keep pure logic in `ClientPolicy` and add a check to `ClientPolicyTest` for it.
- Hand-drawn UI in 960×480 virtual coordinates; touch targets are mapped back through `scale`/`ox`/`oy`.
- Version: manifest `versionCode`/`versionName`, `MonitorActivity.VERSION` (Settings title and User-Agent),
  and the APK name in build.py. Bump them together on the next release (plus the `versionCode` and the APK name in build.py).
- Logos are CC BY-NC-SA and separate from the MIT code license. Don't add commercial-use claims.
