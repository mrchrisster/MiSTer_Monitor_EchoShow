# Handoff: boot straight into MiSTer Monitor

Context carried over from a Claude chat on 2026-12-07.

## Goal

When the MiSTer is switched on, the Echo Show (powered from the MiSTer) should boot **straight into
MiSTer Monitor** and stay on, with no lock-screen swipe and no manual app launch. While the MiSTer is
on but idle, the screen should stay responsive and pick the game up again on its own.

## What happens today

1. MiSTer powers on, then the Echo Show boots and shows the Android logo.
2. The swipe-up lock screen appears and has to be swiped.
3. The normal launcher shows, and MiSTer Monitor has to be opened by hand.

Already tried and **did not work**: the in-app menu → *Choose Home app* → MiSTer Monitor.
The choice apparently doesn't stick (or the lock screen still comes first).

## Analysis

- While it's visible, the app already keeps the screen on (`FLAG_KEEP_SCREEN_ON`) and keeps polling.
  An idle MiSTer still answers, so the screen stays on. If the server drops out, the app dims after 3 min
  and recovers within about 2 s of the server returning. Nothing more is needed for the "idle" case.
- The real gaps are (a) the keyguard at boot and (b) the app not being launched at boot.
- Once the app isn't in front, it stops polling (`onPause`) and can't wake the screen. That's an accepted limitation.

## Changes made (ported to v0.1.8 on 2026-12-07; built, not yet tested on the device)

`docs/patches/boot-to-monitor.patch` was written against the older GitHub source and doesn't apply to
v0.1.8. The same changes have been applied by hand to the source in this folder. Host tests pass and the
APK builds (`..\MiSTer-Monitor-EchoShow-v0.1.8.apk`, same signing key as the installed app). The version
hasn't been bumped yet.

1. `MonitorActivity.showOverLockScreen()`, called in `onCreate` and `onResume`:
   API 27+: `setShowWhenLocked(true)`, `setTurnScreenOn(true)`, and
   `KeyguardManager.requestDismissKeyguard()` only when the keyguard is **not secure**.
   Older: `FLAG_SHOW_WHEN_LOCKED | FLAG_DISMISS_KEYGUARD | FLAG_TURN_SCREEN_ON`.
   A PIN or pattern lock is deliberately not bypassed.
2. New `BootReceiver` (BOOT_COMPLETED + QUICKBOOT_POWERON) starts `MonitorActivity` with NEW_TASK.
3. Manifest: `RECEIVE_BOOT_COMPLETED` and `SYSTEM_ALERT_WINDOW` permissions; the receiver is registered.
   Android 10+ blocks activity starts from the background unless the app holds "Display over other
   apps", so grant it once after install:
   `adb shell appops set org.mistermonitor.echo SYSTEM_ALERT_WINDOW allow`

## Device-side steps to try (no rebuild needed)

```powershell
# Force the Home role, then check it
adb -s <ECHO_SHOW_IP>:5555 shell cmd role add-role-holder android.app.role.HOME org.mistermonitor.echo
adb -s <ECHO_SHOW_IP>:5555 shell cmd role get-role-holders android.app.role.HOME

# If the stock launcher still wins: find it and disable it (undo with: pm enable <pkg>)
adb -s <ECHO_SHOW_IP>:5555 shell pm list packages | findstr -i "launcher trebuchet"
adb -s <ECHO_SHOW_IP>:5555 shell pm disable-user --user 0 <launcher-package>

# Check the lock type: it must be None or Swipe (a PIN or pattern can't be skipped)
adb -s <ECHO_SHOW_IP>:5555 shell locksettings get-disabled
```

Also on the device: **Settings → Security → Screen lock → None**.

## Next steps

- [x] Find `ServerDiscovery.java`: it's in the local v0.1.8 copy, now in this folder.
- [x] Port the patch to v0.1.8 and build with the existing signing key.
- [x] Installed over the current app on the Echo (192.168.100.140), 2026-12-07.
- [x] Granted SYSTEM_ALERT_WINDOW via appops and the Home role. The lock is swipe-only (no credential), so
      the screen lock setting was left as it is.
- [x] Test: after `adb reboot` the Echo landed on MiSTer Monitor with no touch (2026-12-07).
      ADB now survives reboots (set 2026-12-09): `setprop persist.adb.tcp.port 5555`, `settings put global adb_enabled 1`,
      and `settings put global adb_allowed_connection_time 0` (the PC's "Always allow" key never expires).
      Verified: after a reboot ADB is back on 5555 within about 30 s, already authorized.
- [ ] Optional confirmation: a real MiSTer power cycle (cold boot rather than a reboot).
- [ ] Test: MiSTer idle in its menu for 10+ min, and the screen should stay on.
- [x] Bumped to 0.1.9 (versionCode 10), README documents the boot setup, committed on a branch (not pushed).

## MiSTer-side SAM hook (re-applied 2026-12-09)

The upstream Monitor server update to 2.12.0 (24 Nov) dropped the local SAM extension, so snapshots had
no `sam` field and the app showed no SAM badge. The three-line hook (import `sam_status.read_sam_status`,
add `sam` to `get_state_snapshot()`, keep `sam` + `timestamp` in the `unchanged` reply) was patched into
the installed 2.12.0 file rather than replacing it with the older local copy.
Backup: `/media/fat/Scripts/.MiSTer_SAM/monitor-2.12.0-backup-20261209-091733/`.
Rollback: copy its `mister_status_server.py` back to `/media/fat/Scripts/.config/mister_monitor/` and run
`bash /media/fat/Scripts/mister_monitor.sh restart`. **Any future upstream Monitor update will drop the
hook again**; re-apply the same three changes.

## Repo state notes

- GitHub HEAD at the time of the chat: `861ab61` (2026-09-30, "Update README.md"). It's behind the local
  v0.1.8 source: no discovery, SAM controls or artwork credits.
- This folder is now a git working copy on top of GitHub `main` (`861ab61`); the 0.1.9 work is on a local branch.
