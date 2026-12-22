"""Builds app/src/main/assets/cover_index.tsv: which picture in the libretro-thumbnails collection belongs to
which disc. Text only: no artwork is read, stored or shipped.
Usage: make_cover_index.py <thumbnails repo clone (no checkout needed)> <redump .dat from libretro-database>
Line: picture name <TAB> product codes <TAB> other names of the same picture <TAB> size:crc of first tracks"""
import collections, os, re, subprocess, sys, unicodedata
repo, dat = sys.argv[1:3]
git = lambda *a: subprocess.run(['git', '-C', repo, *a], capture_output=True, check=True).stdout
P = 'Named_Boxarts/'
files, links = set(), {}
for e in git('ls-tree', '-r', '-z', 'HEAD', P).split(b'\0'):
    if not e: continue
    meta, path = e.split(b'\t', 1); mode, _, blob = meta.split()
    name = path.decode()[len(P):]
    if not name.endswith('.png'): continue
    if mode == b'120000': links[name[:-4]] = blob.decode()
    else: files.add(name[:-4])
if links:   # the link targets are small text blobs
    out = subprocess.run(['git', '-C', repo, 'cat-file', '--batch'], input='\n'.join(links.values()).encode(), capture_output=True, check=True).stdout
    pos, target = 0, {}
    for n, b in links.items():
        eol = out.index(b'\n', pos); size = int(out[pos:eol].split()[2])
        target[n] = os.path.basename(out[eol + 1:eol + 1 + size].decode())[:-4]; pos = eol + size + 2
    links = target
def real(n):
    for _ in range(5):
        if n in files: return n
        n = links.get(n)
        if n is None: return None
san = lambda n: re.sub(r'[&*/:`<>?\\|"]', '_', n)
nodisc = lambda n: re.sub(r' \(Disc \w+( of \d+)?\)', '', n)
REG = ('USA', 'Europe', 'Japan', 'Korea', 'Brazil', 'France', 'Germany', 'Spain', 'Italy')
def key(n):
    n = re.sub(r'\(.*?\)|\[.*?\]', ' ', n); n = re.sub(r'^(.*?), The\b', r'\1', n)
    n = ''.join(c for c in unicodedata.normalize('NFD', n.lower()) if not unicodedata.combining(c)).replace("'", '').replace('&', ' and ').replace('_', ' and ')
    return ''.join(t for t in re.split(r'[^a-z0-9]+', n) if t != 'the')
regs = lambda n: {r for r in REG if re.search(r'\([^)]*\b' + r + r'\b', n)}
bykey = collections.defaultdict(list)
for n in sorted(files | set(links)): bykey[key(n)].append(n)
def picture(name):
    for c in (san(name), san(nodisc(name))):
        if real(c): return real(c)
    c = [x for x in bykey.get(key(name), []) if regs(x) & regs(name)]
    return real(min(c, key=lambda x: (x.count('('), x))) if c else None
def codes(s):   # 'T-4305G', 'MK81307-50', disc suffix '81307-0' -> as printed in the disc header, letters and digits only
    out = set()
    for v in {s, re.sub(r'-\d$', '', s)}:
        v = re.sub(r'[^A-Z0-9]', '', v.upper()); v = v[2:] if v.startswith('MK') else v
        if len(v) >= 4: out.add(v)
    return out
t = open(dat, encoding='utf8').read()
ser, crc, alias = collections.defaultdict(set), collections.defaultdict(set), collections.defaultdict(set)
total = matched = 0
for g in re.findall(r'\ngame \(\n(.*?)\n\)', t, re.S):
    name = re.search(r'name "(.*?)"', g)[1]; total += 1
    pic = picture(name)
    if not pic: continue
    matched += 1
    s = re.search(r'\n?\tserial "(.*?)"', g); ser[pic] |= codes(s[1]) if s else set()
    m = re.search(r'\(Track 0?1\)\.bin" size (\d+) crc (\w{8})', g) or re.search(r'\.bin" size (\d+) crc (\w{8})', g)
    if m: crc[pic].add(m[1] + ':' + m[2].upper())
    if san(name) != pic: alias[pic].add(san(name))
for n in links:
    r = real(n)
    if r: alias[r].add(n)
root = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'app', 'src', 'main', 'assets', 'cover_index.tsv')
with open(root, 'w', encoding='utf8', newline='\n') as o:
    for n in sorted(files):
        o.write('\t'.join([n, ','.join(sorted(ser[n])), '|'.join(sorted(alias[n])), ','.join(sorted(crc[n]))]) + '\n')
print(len(files), 'pictures,', matched, 'of', total, 'listed discs matched,', os.path.getsize(root) // 1024, 'KB')
