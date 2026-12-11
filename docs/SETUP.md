# Setting up a new MiSTer + Echo Show

This guide takes a MiSTer and an Echo Show 5 (1st gen, LineageOS 18.1) from nothing to a
"now playing" screen that comes up by itself whenever the MiSTer is switched on. It was written
from a real setup on December 9, 2026; the [Troubleshooting](#troubleshooting) section lists the
problems that came up then.

Replace `<ECHO_SHOW_IP>` and `<MISTER_IP>` with your own addresses. The `adb` and `ssh`
commands are the same in PowerShell (Windows) and in a macOS/Linux terminal.

## What you need

- A MiSTer with Update All, on the same network as the Echo Show.
- An Echo Show 5 (1st gen) already running LineageOS, with **no PIN, pattern or password** as its
  screen lock.
- A computer with **adb** (Android platform-tools):
  - macOS: `brew install --cask android-platform-tools`
  - Windows: install the Android SDK Platform-Tools and add the folder to `PATH`.
- The APK from the [latest release](https://github.com/mrchrisster/MiSTer_Monitor_EchoShow/releases/latest).

## 1. MiSTer: install and start the server

1. In Update All, open **Settings → Tools & Scripts**, enable **MiSTer Monitor**, save, and run the update.
2. **Run `MiSTer_Monitor` once from the MiSTer's Scripts menu.** Update All only downloads the server;
   this first run starts it, adds an auto-start line to `/media/fat/linux/user-startup.sh`, and sets
   `log_file_entry=1` in `MiSTer.ini`. Over SSH, the same thing is:

   ```bash
   ssh root@<MISTER_IP> 'bash /media/fat/Scripts/MiSTer_Monitor.sh'
   ```

3. Check that it answers. You should get JSON with `"core"` and `"game"`:

   ```bash
   curl http://<MISTER_IP>:8081/status/snapshot
   ```

If `log_file_entry=1` was not in `MiSTer.ini` before step 2, reboot the MiSTer once so game
changes are reported.

## 2. Echo Show: turn on network ADB

On the Echo Show:

1. **Settings → About tablet**, tap **Build number** seven times to unlock Developer options.
2. **Settings → System → Developer options**: turn on **Android debugging** and **ADB over network**.
   Note the IP address it shows.

On the computer:

```bash
adb connect <ECHO_SHOW_IP>:5555
```

The Echo shows **Allow USB debugging?** Tick **Always allow from this computer** and tap **Allow**.
`adb devices` should now list the Echo as `device`, not `unauthorized`.

Keep network ADB on across reboots (LineageOS turns it off at boot) and stop Android forgetting
this computer after seven days:

```bash
adb -s <ECHO_SHOW_IP>:5555 shell setprop persist.adb.tcp.port 5555
adb -s <ECHO_SHOW_IP>:5555 shell settings put global adb_enabled 1
adb -s <ECHO_SHOW_IP>:5555 shell settings put global adb_allowed_connection_time 0
```

Any device on your network can then reach ADB on port 5555, but only authorized computers can use it.

## 3. Install the app

```bash
adb -s <ECHO_SHOW_IP>:5555 install -r MiSTer-Monitor-EchoShow-v0.1.9.apk
```

If this fails with `INSTALL_FAILED_UPDATE_INCOMPATIBLE`, an older copy signed with a different key
is installed; see [Troubleshooting](#troubleshooting).

## 4. Make it open by itself after boot

Allow the app to show over other apps (Android needs this to start it from the boot receiver),
make it the Home app, and turn the lock screen off:

```bash
adb -s <ECHO_SHOW_IP>:5555 shell appops set org.mistermonitor.echo SYSTEM_ALERT_WINDOW allow
adb -s <ECHO_SHOW_IP>:5555 shell cmd role add-role-holder android.app.role.HOME org.mistermonitor.echo
adb -s <ECHO_SHOW_IP>:5555 shell locksettings set-disabled true
```

**Turn the lock screen off even if it is only "swipe to unlock".** On this LineageOS build the
swipe lock reports itself as *secure* although no credential is set, so the app treats it like a PIN
and stays behind it. `locksettings set-disabled` only works when no PIN, pattern or password is set;
check with `adb shell locksettings verify`, which should say `Lock credential verified successfully`.
It takes effect at the next boot.

## 5. Set the time zone

A Wi-Fi-only Echo cannot detect its time zone, so set it by hand. The offline standby clock uses it.
Use your own zone name (for example `America/Toronto` or `Europe/Berlin`):

```bash
adb -s <ECHO_SHOW_IP>:5555 shell settings put global auto_time_zone 0
adb -s <ECHO_SHOW_IP>:5555 shell cmd alarm set-timezone America/Whitehorse
```

Network time stays on, so the clock itself keeps syncing.

## 6. Start it and choose the layout

```bash
adb -s <ECHO_SHOW_IP>:5555 shell am start -n org.mistermonitor.echo/.MonitorActivity
```

On a fresh install the app finds the server by itself (UDP discovery); there is no address to enter.
It opens in the details layout (cover on the left, year, genre, developer and description on the
right). To change that, tap the screen once, open the three-dot menu → **Settings**, and choose
**Cover centered** or turn individual details off.

Builds up to and including the v0.1.9 release open in the centered layout instead; choose
**Cover left · game details on the right** in Settings and tap **Save**.

## 7. Check it

1. Reboot the Echo: `adb -s <ECHO_SHOW_IP>:5555 reboot`. After about a minute it should show the
   dashboard with no lock screen, and `adb connect <ECHO_SHOW_IP>:5555` should work without a new prompt.
2. Reboot the MiSTer. Within about a minute `curl http://<MISTER_IP>:8081/status/snapshot`
   should answer again, and the Echo should show the current game.

Optional: give both devices a DHCP reservation on your router so their addresses don't change.

## Troubleshooting

**The Echo isn't at the IP you expected.** Addresses change unless reserved. Find it by scanning
for the ADB port, for example on macOS:

```bash
for i in $(seq 1 254); do (nc -z -G 1 192.168.0.$i 5555 2>/dev/null && echo 192.168.0.$i) & done; wait
```

**`adb connect` says "No route to host", or the Echo shows as `offline`, but it answers ping.**
The computer's adb background server is stuck (seen on macOS after sleep or a network change).
Network ADB on the Echo is still on: check with `nc -z <ECHO_SHOW_IP> 5555`. Restart adb:

```bash
adb kill-server
```

Then `adb connect` again. The Echo needs no change. **Wireless debugging** in Developer options is a
different feature (pairing code, random port), not needed here; turning it on or off doesn't matter.

**Port 8081 is closed on the MiSTer.** The server was installed but never started: run the script
once (step 1.2). If it still doesn't answer, start it by hand to see the error:

```bash
ssh root@<MISTER_IP> 'cd /media/fat/Scripts/.config/mister_monitor && timeout 8 python3 mister_status_server.py 2>&1 | tail -20'
```

**The Echo shows the clock lock screen after boot.** Step 4's `locksettings set-disabled true`
hasn't been applied, or a PIN is set. If the screen shows a clock but `dumpsys window` reports
`mFocusedApp=…MonitorActivity`, the app is running behind the lock screen.

**`INSTALL_FAILED_UPDATE_INCOMPATIBLE`.** The installed copy was signed with a different key.
Releases are signed with the development key whose SHA-256 starts `8D:CF:99:1B` and ends `AA:69`.
Check a file with `keytool -printcert -jarfile <apk>`. The only fix is to uninstall first, which deletes
the app's settings and artwork cache; then repeat steps 3, 4 and 6:

```bash
adb -s <ECHO_SHOW_IP>:5555 uninstall org.mistermonitor.echo
```

Building from source without `.build/development.p12` creates exactly this problem: `build.py`
quietly generates a new key when that file is missing. Copy the original key into `.build/` before building.
