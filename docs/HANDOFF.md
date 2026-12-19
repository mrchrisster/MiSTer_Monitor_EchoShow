# Handoff (state at 2026-12-19)

Read `CLAUDE.md` first (architecture, build, cover sources, conventions). This file is what happened
since, what is deployed where, and what is open. The older boot-to-monitor notes are in
`docs/HANDOFF_boot-to-monitor.md`.

## Where things are

| Thing | State |
|---|---|
| Repo | `main` = `origin/main` (volume `−`/`+`, favorite `★`, 3-section SAM bar, enlarged centered console logo). Only one branch exists. |
| Uncommitted | `AGENTS.md` (untracked): a stale copy of the old `CLAUDE.md`. Not written by us; delete or ignore. |
| Echo Show | `192.168.0.38:5555`, runs the 0.1.9 build with the 3-section SAM button bar (game, volume, favorite/ignore) and updated console logo sizing. |
| MiSTer | `192.168.0.110`, ssh as root. Monitor server on port 8081. `samd` built from `851d8721` (running locally as `main-local`, backed up to `samd.bak-bc4e247`; `MiSTer_SAM` `main` at `4ba701a2`). |
| Deployed adapter | `server/sam_control_samd.py` (with `volume_down`/`volume_up`/`favorite`) is on the MiSTer in `/media/fat/Scripts/.config/mister_monitor/`. Backups: `samd-adapter-backup-20261210-092819/` (`.before-m82`, `.before-commercial`, `.before-mute`, `.before-volume`). |
| GitHub release `v0.1.9` | Its APK was replaced on 2026-12-19 with the 17 Dec build. It does **not** have the mute/volume/favorite/ignore buttons or logo sizing update. Re-upload with `gh release upload v0.1.9 ../MiSTer-Monitor-EchoShow-v0.1.9.apk --clobber` after the user agrees (it is a public download). |
| SAM manual (other repo) | mrchrisster/MiSTer_SAM PR #308 merged: new Echo Show screenshots in `docs/manual/remote-control.md`. |

## Build and deploy (this Mac)

```bash
S=/opt/homebrew/share/android-commandlinetools
python3 build.py --jdk /opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home --platform $S/platforms/android-35 --build-tools $S/build-tools/35.0.0
adb connect 192.168.0.38:5555
adb -s 192.168.0.38:5555 install -r ../MiSTer-Monitor-EchoShow-v0.1.9.apk
adb -s 192.168.0.38:5555 shell am start -n org.mistermonitor.echo/.MonitorActivity
adb -s 192.168.0.38:5555 exec-out screencap -p > shot.png     # look at it; this is how everything was verified
python3 server/test_sam_control_samd.py                        # adapter tests (59 checks)
```

- `build.py` runs all host tests first. APK lands in `~/code/`, not in the repo. Reuse the existing signing key.
- adb to the Echo goes stale ("device not found", "No route to host") even though ping works: run
  `adb kill-server; adb start-server; adb connect 192.168.0.38:5555`.
- The Echo takes up to ~20 s to show the first Arcade game after the app starts (the Arcade pack's list is large).
- Commits use `-c user.name="Christoph" -c user.email="chelms@gmail.com"` and end with the Co-Authored-By line.
- Pushing to GitHub works through `gh` (signed in). `git push origin main` is fine; the user asks for it explicitly each time.

Deploying the adapter to the MiSTer:

```bash
R=/media/fat/Scripts/.config/mister_monitor
ssh root@192.168.0.110 "cp $R/sam_control_samd.py $R/samd-adapter-backup-20261210-092819/sam_control_samd.py.before-<what>"
scp server/sam_control_samd.py root@192.168.0.110:$R/sam_control_samd.py
ssh root@192.168.0.110 '/media/fat/Scripts/MiSTer_Monitor.sh restart'
```

## Permissions to respect

- Edits on the MiSTer (adapter deploys, config) have each been approved by the user for that one command. Ask first,
  show the exact command, do not generalise an earlier approval.
- Do not remove the Echo's PIN/lock yourself. Do not install or change SAM. Do not patch the Monitor server
  (`mister_status_server.py`) without being asked. The SAM agent (a separate session or cloud agent) owns samd.
- Never write credentials; the user signs in to things themselves.
- `docs/SAM_AGENT_*.md` are prompts the user pastes to the SAM agent. This session could not reach that agent.

## What was done in this stretch (all on `main`)

- **Covers:** versioned fallback cache (`EXTRA_SOURCES`, now `"3"`); Wikipedia lead image as a late cover fallback
  (`ClientPolicy.wikiImageUrl`); Laserdisc and other arcade cores with an empty `game_system` map to the Arcade pack
  (`ClientPolicy.gameSystem`, from `is_arcade` or an `.mra` path); translation notes like " - Translated (Korea)" are dropped
  from titles (`dropTranslationNote`).
- **Logos:** 16 new system logos and mappings; Neo Geo, Game Boy, Vectrex lightened (they were invisible on dark);
  credits in `ARTWORK_CREDITS.txt` and `res/raw/artwork_credits.txt` (keep identical).
- **M82:** slot lights in the bottom row and a lineup screen (user's photo under "Nintendo M82", `res/drawable-nodpi/m82_unit.png`).
  The photo's origin/licence is not recorded in the credits; ask the user.
- **Commercials:** the details layout keeps its own commercial screen (`commercialDetails`); the remote's big animated
  SAM logo only shows in the centred layout, which only appears if all four detail fields are off (details is the default).
- **Adapter** (`server/sam_control_samd.py`, deployed): M82 lineup (`m82`), newer-samd commercials
  (`playing == "commercial"`, video under `/tmp/.SAM_tmp/SAMvideos`, plain system name, own `length`), `mute`/`unmute` commands
  and `muted` field, `volume_down`/`volume_up` commands (`{"cmd":"volume","core":"down"|"up"}`) and `volume` (0..7) field, and `favorite`.
  `server/README.md` has provenance and the AGPL-3.0 note.
- **SAM buttons & console logo:** Three spaced sections (44 px round buttons, 8 px inside sections, 32 px between sections):
  game controls (back, pause/resume, skip), volume controls (`−`, mute/unmute, `+`), and list actions (favorite `★`, ignore `⊘`).
  Favorite and ignore are disabled during commercials; ignore confirms first; `−`/`+` dim at 0/7 and toast `Volume N/7`; favorite toasts
  `Added to Favorites`. Console logo sits in a `204×41` slot (`right = 922`, 32 px after ignore), horizontally centered in the slot and
  vertically centered on `SAM_ROW_Y` (`446`).
- **MiSTer_SAM (`main` at `4ba701a2`):** Fixed live global mute/unmute during commercials (`playVideo` + `BeforeVideo` using `l.MuteMode()`
  and MiSTer global mute, verified live on MiSTer), persisted commercial `norepeat` to `/tmp/.SAM_played_videos.json` skipping exhausted
  systems until the full pool finishes, and mapped 52 new archive MP4s (`cdi_tvc.txt`, 39 Starcade arcade ads, 3 3DO ads, 2 Atari 2600 Star Wars ads).
- **MiSTer clock:** `/media/fat/linux/timezone` is now America/Whitehorse (old file saved as `timezone.bak-pst`).
- **Monitor uninstall mishap (2026-12-18):** the user ran `MiSTer_Monitor_uninstall` by accident, which removed the autostart
  line and stopped the server. `bash /media/fat/Scripts/MiSTer_Monitor.sh` (no argument) restored both.

## Open items

1. **Release APK** is behind (no mute/ignore). Ask before re-uploading.
2. **"Install on home Echo"**: the user asked for it; the only Echo known is 192.168.0.38 and it is already current. Ask what the
   home Echo's address is (adb port 5555 must be reachable from this Mac).
3. **SAM agent items** (prompts written, user was going to paste them):
   - `docs/SAM_AGENT_CD32.md`: CD32 launching (legacy `Amiga CD32.mgl` vs per-game MGLs).
   - `docs/SAM_AGENT_AMIGA_SCAN.md`: an Amiga launch stuck at "insert disk" (13 Dec, intermittent, no cause found; samd should
     watch `games/Amiga/shared/ags_current` and reload once) and each arcade folder change being scanned three times.
   - M82 game timer: Ice Hockey ran 25 s though `m82_game_timer=180`.
   - Write commercial state to `/tmp/SAM_state` (the adapter had to infer it).
4. **Cover choice:** Game Boy "Tetris (World)" shows the Japanese box from chipster's pack. Offered: prefer US/EU boxes for World
   releases. No answer yet.
5. **Unanswered offers:** bottom-row order for M82 (code uses "B"); an Amiga Wikipedia-name column in `res/raw/amiga_titles.tsv`.
6. **SAM manual screenshots:** menu screenshot is the old one; no commercial or M82 screenshot in the manual yet.
7. **Not seen live:** ignore button tap, a real MiSTer cold boot (see the boot handoff). Live mute/unmute during commercials was verified on hardware on 2026-12-19.
8. **Upstream risk:** a Monitor server update drops the local SAM hook (`sam` field in `/status/snapshot`). If the Echo shows no SAM
   badge, check `curl http://192.168.0.110:8081/status/snapshot` for `sam` and re-apply the three-line hook described in
   `docs/HANDOFF_boot-to-monitor.md`.

## Facts worth knowing

- samd socket: `/tmp/.SAM_tmp/samd.sock`, JSON `{"cmd":"status"}` via `socat`; log `/tmp/samd.log`. Commands include
  next, prev, play, ignore, pause, mute, unmute. Do not probe commands on the live MiSTer casually: `mute`/`unmute` really toggle.
- AmigaVision launches through `games/Amiga/shared/ags_boot` (title written by SAM) and reports back in `ags_current`.
- The MiSTer's `/media/fat/linux/user-startup.sh` gets rewritten by tools (Monitor setup, SAM, Plex launcher). Check it if a
  service stops after a reboot.
- Mac has no PIL/ImageMagick; logo edits were done with small Java programs and `rsvg-convert`. The Mac shell is zsh (no `timeout`).
