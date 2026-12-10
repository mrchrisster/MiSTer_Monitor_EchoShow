# Amiga title table

`res/raw/amiga_titles.tsv` translates the game names SAM uses for the Amiga
(`/media/fat/games/Amiga/listings/games.txt`, e.g. `Graham Gooch WCC (OCS)[en]`) into a
display title (`Graham Gooch World Class Cricket`) and the exact box-art name in
libretro-thumbnails `Commodore_-_Amiga`. The app uses it for the shown title, the cover and the
Wikipedia search. SAM or the Monitor server can use the same file.

Columns: `SAM name<TAB>display title<TAB>libretro box-art name` (UTF-8, `#` lines are comments).

## Rebuilding

1. Copy `games.txt` from the MiSTer and convert it to UTF-8 (it is Latin-1):
   `iconv -f latin1 -t utf-8 games.txt | tr -d '\r' > games_u.txt`
2. Save the libretro list: the `Named_Boxarts` subtree from
   `https://api.github.com/repos/libretro-thumbnails/Commodore_-_Amiga/git/trees/master` → `amiga_box.json`.
3. Automatic matches with the app's own rules (compile with `src/.../ClientPolicy.java`):
   `java AutoTable amiga_box.json games_u.txt amiga_auto.tsv amiga_misses.txt`
4. Fuzzy candidates for the misses: `python amiga_fuzzy.py amiga_box.json amiga_misses.txt amiga_cand.tsv`
5. **Review** `amiga_cand.tsv` by hand (score ≥ 0.72 is used); put wrong pairs in `REJECT` in
   `amiga_table.py`, then: `python amiga_table.py amiga_auto.tsv amiga_cand.tsv res/raw/amiga_titles.tsv`

December 2026 build: 3,143 SAM names, 2,505 rows (2,406 automatic, 99 reviewed fuzzy pairs).
