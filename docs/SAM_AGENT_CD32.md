# Prompt for the SAM agent: Amiga CD32 launching

Fix how samd launches Amiga CD32 games. Support both AmigaVision CD32 layouts, the legacy one and the
current one, and choose between them by what is installed on the MiSTer.

## The problem

Every CD32 launch fails. From `/tmp/samd.log` on the MiSTer (192.168.0.110):

```
13:38:01 amigacd32: launching /media/fat/games/AmigaCD32/Wild Cup Soccer (1994).chd: launch: /media/fat/_Console/Amiga CD32.mgl missing: core unavailable
13:38:02 session ended: error
13:38:02 SAM stopped (error): no game could be launched: no core has a playable game
```

samd only knows the legacy layout: one `_Console/Amiga CD32.mgl` plus a CHD. This MiSTer has the current
AmigaVision CD32 package (2026.05.20), which has no such file. Its readme says the old
`_Console/Amiga CD32.mgl` "is no longer needed, and in fact will not do anything useful if you start it".
Each failure also stops SAM entirely, and it restarts on CD32 a minute later and fails again.

## The two layouts

**Current (AmigaVision CD32 package, 2026.05.20; installed on this MiSTer):**
- One launcher per game: `_Console/_Amiga CD32 Games/<Name (Year)>.mgl` (129 files), e.g.
  ```xml
  <mistergamedescription>
  	<rbf>_computer/minimig</rbf>
  	<setname same_dir="1">CD32-Alfred Chicken (1993)</setname>
  </mistergamedescription>
  ```
- The MGL has no `<file>` element. The setname selects `config/CD32-<setname>.cfg`, a Minimig config that
  names the ROM, the HDFs and the disc, for example `../fat/games/AmigaCD32/Alfred Chicken (1993).chd`.
  Setnames are truncated (`CD32-Alien Breed - Towe (1994)`), so don't derive them; read them from the MGL.
- The CHD file name must equal the MGL name: `<Name (Year)>.mgl` ↔ `games/AmigaCD32/<Name (Year)>.chd`.
  The package's ReadMe.txt lists the 129 expected CHD names.
- Support files live in `games/AmigaCD32/`: `CD32.rom`, `CD32-1MB.rom`, `CD32.hdf`, `CD32-Saves.hdf`,
  `CD32Emu*.hdf`, `CD32No*.hdf`.
- USB and NAS variants of the package point the configs at `usb0/games/AmigaCD32` or
  `fat/cifs/games/AmigaCD32`. Find the games folder the usual SAM way rather than hard-coding `/media/fat`.
- Launch: load the game's MGL exactly as the MiSTer menu does (the same mechanism SAM uses for other MGLs).
  No keyboard input and no disc selection are needed; the config boots the game.

**Legacy (older AmigaVision CD32 setup):**
- One `_Console/Amiga CD32.mgl` that starts the Amiga core with the CD32 setup. The disc has to be chosen
  in the MiSTer menu's drives page, and the Amiga UI's Boot button pressed. Keep whatever samd does today
  for this case, unchanged.

## What to change

1. **Detection, per scan:** if `_Console/_Amiga CD32 Games/` exists and has `.mgl` files, use the current
   layout. Otherwise, if `_Console/Amiga CD32.mgl` exists, use the legacy layout. If neither exists,
   amigacd32 is unavailable: leave it out of the rotation quietly, with a single log line.
2. **Game list (current layout):** a game is playable only when both its MGL and its CHD exist. Pair
   them by file stem. On this MiSTer:
   - 13 expected CHDs are missing, so their MGLs must be skipped: Clou! (German), Clue!, Death Mask, Donk!,
     Gulp!, Oscar, Overkill, Pirates! Gold, Project-X, Road Avenger (AGA), TimeGal (AGA),
     Wing Commander (CD32 Enhanced), Worms.
   - 2 CHDs have no MGL, so they can't be launched this way: `Deep Core (1993).chd` and
     `Worms - Director's Cut (1995).chd`. Skip them and log them once.
   Keep the existing category filters and pathfilter (`amigacd32pathfilter`) working on the CHD names.
3. **Launch (current layout):** load the paired MGL. Don't write a temporary MGL with a `<file>` element,
   and don't touch the CD32 configs.
4. **Reported state:** report the CHD as the game: system `amigacd32` ("Amiga CD32"), game name from the
   CHD stem (e.g. `Alfred Chicken (1993)`), path `/media/fat/games/AmigaCD32/<Name (Year)>.chd`, in samd
   status and the SAM state file. The MiSTer Monitor and the Echo Show app find covers and details by
   that file name. If the MiSTer itself reports the MGL path, samd's path should still be the CHD.
5. **Next/Back/ignore** work on the CHD path, as for other systems.
6. **Failure handling:** a launch failure for one system must not stop SAM. Log it, mark that system
   unavailable for the session (or back off), and launch a game from another system.
7. **Core list:** `MiSTer_SAM.ini` has
   `corelist="amiga,arcade,fds,genesis,megacd,n64,neogeo,nes,saturn,s32x,sms,snes,tgfx16,tgfx16cd,psx"`,
   with no `amigacd32`, yet samd keeps picking amigacd32. Find out where samd's core list comes from, and
   make it follow the ini (or document why it doesn't).

## Tests

- Current layout: fixtures with a few MGLs and CHDs, including an MGL without a CHD, a CHD without an
  MGL, and a truncated setname. Check the playable list, the MGL chosen for a CHD, and the reported path.
- Legacy layout: only `_Console/Amiga CD32.mgl`, so the existing behaviour is unchanged.
- Neither layout: amigacd32 is skipped, and SAM keeps running with other systems.
- Both installed: the current layout wins.
- A launch error on one system leads to a game from another system, not "SAM stopped (error)".

## Live check

On the MiSTer: start SAM with only amigacd32 in the list, confirm that a CD32 game boots by itself (no
menu or Boot press), that `/tmp/samd.log` shows "playing Amiga CD32: …", and that samd status reports the
CHD path. Then check Next and Back.

Don't modify the AmigaVision files (`_Console/_Amiga CD32 Games`, `config/CD32-*`,
`games/AmigaCD32/*.hdf|*.rom`). The package's readme says upgrades are clean reinstalls.
