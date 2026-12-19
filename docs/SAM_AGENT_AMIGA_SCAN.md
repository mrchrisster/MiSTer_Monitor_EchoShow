# For the SAM agent: Amiga launch check and repeated arcade rescans

From the MiSTer Monitor (Echo Show) session, 14 Dec 2026. Observed on the owner's MiSTer,
samd `main-977c6ca`. Two separate issues.

## 1. A failed Amiga launch is never noticed

On 13 Dec at 22:26:03 samd logged `playing Commodore Amiga: Carrier Command (OCS)[en]`.
The Amiga core loaded (`/tmp/CORENAME` = `Amiga`, via `_Computer/Amiga.mgl`) and
`games/Amiga/shared/ags_boot` held the title. But the Amiga stopped at the Kickstart 3.1
"insert disk" screen: it never found the AmigaVision hard drive, so AmigaVision never started.

- `games/Amiga/shared/ags_current` was not updated; it still said `Wings` from 14:24.
  For Wings, AmigaVision wrote it 4 s after the launch.
- `config/Amiga.cfg` (unchanged since 11 Dec) points to `games/Amiga/AmigaVision.hdf` and
  `AmigaVision-Saves.hdf`; both start with a valid `RDSK` header.
- Relaunching the same way the next morning (write `ags_boot`, `load_core
  /media/fat/_Computer/Amiga.mgl`) worked: `ags_current` was updated 13 s after the launch
  and the game started. So it is intermittent, with no cause found.
- samd did not skip it. The static-screen check never fires, because the floppy animation
  on the insert-disk screen keeps the picture changing.

Requested:
- After an Amiga (AmigaVision) launch, watch `games/Amiga/shared/ags_current`. If its mtime
  does not change within about 20 s, log it (`amiga: AmigaVision did not start <title>`),
  reload the core once with the same `ags_boot`, and if that also fails, skip to the next game.
- Add a test with a fake clock and fake files: started, failed then recovered, failed twice then skipped.

## 2. Each arcade folder change is scanned three times

samd rescans arcade games when `_Arcade` or `_Arcade/cores` changes. That trigger is right:
on 13 Dec new `LaserdiscGames_*.rbf` builds were copied into `_Arcade/cores` (about 11:04,
14:41, 20:31, and again 14 Dec 08:45). But every change is scanned three times, with the
same old and new values each time:

```
22:19:27 arcade: games changed (/media/fat/_Arcade/cores (was 1797178406990000000 131072, now 1797219077360000000 131072)); scanning
22:20:06 arcade: games changed (/media/fat/_Arcade/cores (was 1797178406990000000 131072, now 1797219077360000000 131072)); scanning
22:20:06 arcade: games changed (/media/fat/_Arcade/cores (was 1797178406990000000 131072, now 1797219077360000000 131072)); scanning
```

The same pattern appears at 11:51 and 12:29 on 13 Dec and 00:13 on 14 Dec. The new fingerprint
seems not to be saved after the first scan, and two callers then scan again at the same second.

Requested:
- Save the fingerprint once a scan succeeds, and let only one scan run at a time (concurrent
  callers wait for it and reuse its result).
- Consider ignoring `.rbf` changes in `_Arcade/cores` for the game list (only MRAs change
  what can be played), or at least not rescanning MRAs when only a core file changed.
- Add a test: one change leads to exactly one scan, even with two callers at once.

## Live check

`grep "arcade: games changed" /tmp/samd.log` should show one line per change. After an
Amiga launch, `ags_current` should be newer than `ags_boot`, or the log should name the retry or skip.
