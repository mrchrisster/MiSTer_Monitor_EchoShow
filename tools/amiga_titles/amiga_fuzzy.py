"""Best libretro Amiga title for each SAM name the app's matcher misses, with a score."""
import difflib, json, re, sys

titles = [x['path'][:-4] for x in json.load(open(sys.argv[1], encoding='utf-8'))['tree'] if x['path'].endswith('.png')]
misses = [l.rstrip('\n') for l in open(sys.argv[2], encoding='utf-8') if l.strip()]

ROMAN = {'ii': '2', 'iii': '3', 'iv': '4', 'v': '5', 'vi': '6', 'vii': '7', 'viii': '8', 'ix': '9'}

def key(s):
    s = s.lower()
    s = re.sub(r'\s*[\(\[][^)\]]*[\)\]]', '', s)
    s = s.replace('&', ' and ').replace("'", '').replace('’', '')
    s = re.sub(r', (the|a|an)\b', '', s)
    s = re.sub(r'[^a-z0-9]+', ' ', s).strip()
    s = re.sub(r'^(the|a|an) ', '', s)
    return ' '.join(ROMAN.get(w, w) for w in s.split())

def lang(name):
    m = re.search(r'\[([a-z-]+)\]\s*$', name)
    return m.group(1) if m else ''

def region_pref(title, language):
    # Prefer the release matching the SAM version's language, then Europe/World, then untagged.
    t = title.lower()
    want = {'fr': 'france', 'de': 'germany', 'it': 'italy', 'es': 'spain'}.get(language.split('-')[0], '')
    if want and want in t: return 0
    if '(' not in t: return 1
    if 'europe' in t or 'world' in t: return 2
    return 3

by_key = {}
for t in titles:
    by_key.setdefault(key(t), []).append(t)
keys = list(by_key)

out = []
for name in misses:
    q = key(name)
    if not q:
        continue
    best, score = None, 0.0
    qs = set(q.split())
    for k in keys:
        ks = set(k.split())
        overlap = len(qs & ks) / max(len(qs | ks), 1)
        if overlap < 0.3 and not (k.startswith(q[:6]) or q.startswith(k[:6])):
            continue
        r = 0.6 * difflib.SequenceMatcher(None, q, k).ratio() + 0.4 * overlap
        if r > score:
            best, score = k, r
    if best:
        pick = sorted(by_key[best], key=lambda t: (region_pref(t, lang(name)), len(t)))[0]
        out.append((round(score, 3), name, pick))

out.sort(reverse=True)
with open(sys.argv[3], 'w', encoding='utf-8') as f:
    for s, n, p in out:
        f.write(f'{s}\t{n}\t{p}\n')
print(len(out), 'candidates;', sum(1 for s, _, _ in out if s >= 0.8), '>=0.8;', sum(1 for s, _, _ in out if 0.65 <= s < 0.8), '0.65-0.8')
