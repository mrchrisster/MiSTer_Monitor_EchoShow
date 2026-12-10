"""Builds amiga_titles.tsv: SAM Amiga name -> display title -> libretro box-art title.

Inputs: the app's automatic matches (amiga_auto.tsv) and the fuzzy candidates (amiga_cand.tsv),
of which only those reviewed by hand (score >= 0.72, not in REJECT) are kept.
"""
import re, sys

auto_path, cand_path, out_path = sys.argv[1:4]

# Reviewed by hand: wrong game (often a sequel landing on the first game) or unsure.
REJECT = {
    "Hunt for Red October II", "Rody & Mastico II", "Rody & Mastico III", "Fire & Forget II",
    "Black Dawn III", "Virtual Karting II", "Renegade III", "Predator", "Phalanx II",
    "Legend of the Sword", "World Class Soccer", "Wembley International Soccer",
    "Championship Manager 94", "Super Grand Prix", "Strip Poker", "Mini Golf Plus",
    "Sensible World of Moon Soccer", "Super Street Fighter II DX", "Flight Simulator II Hawaii",
    "Penthouse Hot Numbers", "Stunt Car Racer TNT", "Mayday Squad", "Fighter Bomber Advanced",
}
REVIEWED_FLOOR = 0.72

def clean(name):
    """SAM name without its (chipset) and [language] tags."""
    return re.sub(r'\s*[\(\[][^)\]]*[\)\]]', '', name).strip()

def display(libretro):
    """Readable title from a libretro name: tags dropped, article moved, '_' restored."""
    s = re.sub(r'\s*\([^)]*\)', '', libretro).strip()
    s = s.replace(' _ ', ' & ')
    s = re.sub(r'_$', '?', s)  # libretro writes "?" as "_": "Where in the World Is Carmen Sandiego_"
    s = re.sub(r'_ ', ': ', s)
    s = re.sub(r' 500$', '', s)  # "Pac-Man 500": the Amiga port's name, not part of the title
    m = re.match(r'^(.*?), (The|A|An|La|Le|Les|L\'|El|Die|Der|Das)( - .*|: .*)?$', s)
    if m:
        article = m.group(2)
        s = article + ('' if article.endswith("'") else ' ') + m.group(1) + (m.group(3) or '')
    return s

def words(s):
    s = s.lower().replace('&', ' and ')
    return set(re.sub(r"[^a-z0-9]+", ' ', s.replace("'", '')).split())

def choose_display(sam, libretro):
    """The libretro title when it covers every word of SAM's name (abbreviations aside), else SAM's own."""
    shown = display(libretro)
    extra = [w for w in clean(sam).split() if not re.fullmatch(r'[A-Z]{2,5}', w)]
    if words(' '.join(extra)) - words(shown) - {'the', 'a', 'an', 'and'}:
        return clean(sam)
    return shown

rows = {}
for line in open(auto_path, encoding='utf-8'):
    sam, lib = line.rstrip('\n').split('\t')
    rows[sam] = lib
reviewed = 0
for line in open(cand_path, encoding='utf-8'):
    score, sam, lib = line.rstrip('\n').split('\t')
    if float(score) < REVIEWED_FLOOR or clean(sam) in REJECT or sam in rows:
        continue
    rows[sam] = lib
    reviewed += 1

with open(out_path, 'w', encoding='utf-8', newline='\n') as f:
    f.write('# SAM Amiga game name\tdisplay title\tlibretro-thumbnails Commodore_-_Amiga box-art name\n')
    for sam in sorted(rows, key=str.lower):
        f.write(f'{sam}\t{choose_display(sam, rows[sam])}\t{rows[sam]}\n')
print(len(rows), 'rows;', reviewed, 'from reviewed fuzzy candidates')
