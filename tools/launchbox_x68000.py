#!/usr/bin/env python3
"""Build res/raw/x68000_games.tsv (covers and details for MiSTer X68000 games) from LaunchBox.

The MiSTer launches X68000 games from MGL files named after the bare title. The
published packs don't cover the X68000 and libretro-thumbnails lacks many of the
games, so the app reads this table, keyed by the MGL name:

  MGL name, LaunchBox title, year, genre, developer, box image, box kind
  (box or fanart), title-screen image, description

Images stay on LaunchBox's server (https://images.launchbox-app.com/<file>); only
their file names are bundled. Which LaunchBox entry belongs to which MGL name is
reviewed by hand in tools/x68000_ids.tsv; this script only refreshes the data.

Usage:
  curl -L -o Metadata.zip https://gamesdb.launchbox-app.com/Metadata.zip
  python3 tools/launchbox_x68000.py Metadata.zip tools/x68000_ids.tsv res/raw/x68000_games.tsv
"""
import sys
import xml.etree.ElementTree as ET
import zipfile

PLATFORM = 'Sharp X68000'
# Japan first: X68000 games were sold there; other regions are mostly fan uploads.
REGION_ORDER = {'Japan': 0, '': 1, None: 1}


def pick(images, kind):
    found = sorted((im for im in images if im[0] == kind), key=lambda im: (REGION_ORDER.get(im[1], 2), im[2]))
    return found[0][2] if found else ''


def clean(text):
    return ' '.join((text or '').split())


def main(source, ids_file, target):
    wanted = []
    for line in open(ids_file, encoding='utf-8'):
        if line.startswith('#') or not line.strip():
            continue
        name, key = line.rstrip('\n').split('\t')[:2]
        if key:
            wanted.append((name, key))
    keys = {key for _, key in wanted}
    games, images = {}, {}
    with zipfile.ZipFile(source) as archive, archive.open('Metadata.xml') as xml:
        for _, e in ET.iterparse(xml, events=('end',)):
            if e.tag == 'Game':
                key = e.findtext('DatabaseID')
                if key in keys and e.findtext('Platform') == PLATFORM:
                    year = (e.findtext('ReleaseDate') or '')[:4] or (e.findtext('ReleaseYear') or '')
                    genre = (e.findtext('Genres') or '').split(';')[0]
                    games[key] = [clean(e.findtext('Name')), year, clean(genre),
                                  clean(e.findtext('Developer')), clean(e.findtext('Overview'))]
                e.clear()
            elif e.tag == 'GameImage':
                key = e.findtext('DatabaseID')
                if key in keys and e.findtext('FileName'):
                    images.setdefault(key, []).append((e.findtext('Type'), e.findtext('Region'), e.findtext('FileName')))
                e.clear()
    rows, missing = [], []
    for name, key in wanted:
        if key not in games:
            missing.append(name)
            continue
        title, year, genre, developer, description = games[key]
        found = images.get(key, [])
        box, kind = pick(found, 'Box - Front'), 'box'
        if not box:
            box, kind = pick(found, 'Fanart - Box - Front'), 'fanart'
        rows.append([name, title, year, genre, developer, box, kind if box else '',
                     pick(found, 'Screenshot - Game Title'), description])
    with open(target, 'w', encoding='utf-8', newline='\n') as out:
        out.write('# LaunchBox Games Database, Sharp X68000, keyed by MiSTer MGL name. Rebuild: tools/launchbox_x68000.py\n')
        out.write('# MGL name\tLaunchBox title\tyear\tgenre\tdeveloper\tbox image\tbox kind\ttitle-screen image\tdescription\n')
        for row in sorted(rows, key=lambda r: r[0].lower()):
            out.write('\t'.join(row) + '\n')
    print('%d games -> %s' % (len(rows), target))
    if missing:
        print('IDs not found in this export:', missing)


if __name__ == '__main__':
    main(*sys.argv[1:4])
