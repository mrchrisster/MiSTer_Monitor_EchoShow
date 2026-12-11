# MiSTer Monitor server files (MiSTer side)

These are copies of the files deployed on the test MiSTer, in
`/media/fat/Scripts/.config/mister_monitor/`. They connect chipster6502's MiSTer Monitor server
(https://github.com/chipster6502/MiSTer_monitor) to SAM's samd daemon, so the Echo Show can show
SAM's state and send it commands. See `../SAM_CONTROL_API.txt` for the API.

**License: AGPL-3.0-or-later**, like the Monitor server they extend. This is not the MIT license of the
Android client in the rest of this repository.

| File | What it is |
| --- | --- |
| `mister_status_server.py` | chipster6502's server (version 2.11.1), Copyright (C) 2025-2026 chipster6502. **Modified:** one line in the SAM command check compares the request's `game_path` with `sam.target` when the server provides it (so games without a file, such as Amiga, can be controlled). |
| `sam_status.py` | SAM state reader. **Modified:** accepts SAM's `commercials` mode and maps unknown modes to `attract` instead of failing. |
| `sam_control.py` | Picks the SAM control adapter. |
| `sam_control_samd.py` | Adapter for samd (`/tmp/.SAM_tmp/samd.sock`): commands, pause/resume, TV commercials, the `target` field and the M82 lineup. |
| `sam_control_legacy.py` | Adapter for the older script-based SAM. |
| `sam_control_networks.json.example` | Example list of networks allowed to send commands. |
| `test_sam_control_samd.py` | Tests for the samd adapter: `python3 test_sam_control_samd.py`. |

The original, unmodified server files are kept on the MiSTer in
`samd-adapter-backup-20261210-092819/`.
