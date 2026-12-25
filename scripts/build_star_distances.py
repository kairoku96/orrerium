"""
Gives the app's stars their distances, for views from outside the Solar System (run once; the
result is committed).

    python scripts/build_star_distances.py <athyg_32_reduced_m10.csv.gz>

The input is AT-HYG 3.2 (D. Nash, github.com/astronexus/ATHYG-Database, data/subsets), CC BY-SA 4.0:
Tycho-2 stars with distances from Gaia DR3 and, for the brightest, Hipparcos, and every star it
knows within 100 light-years.

It writes assets/sky/star_distances.bin.gz (CC BY-SA 4.0 as well), all big-endian:
  int n, n floats    distance (pc) of each star of bsc5.csv, in its order; 0 where none is measured
  int n, n floats    the same for stars.bin.gz
  int n, n records   the stars within 100 light-years that neither file holds: ra, dec (double, rad),
                     distance (float, pc), V and B-V (short, thousandths)
  int bytes, UTF-8   those stars' names, one a line, empty where there is none

Matching. A bright star is matched by its HR number; any other by place: the nearest entry within 2",
else, as the companion of a double star listed as one, the nearest within 30" (an unrelated star is
that near for one in 600). Before the second, a star that moves fast is looked for as far off as it
goes in ten years, at its own brightness: the catalogues give places at different dates. A distance that would make a star brighter than M = -9, more than any
star is, is a failed measurement and is left out. Two stars within 60" whose distances agree to 10%
are taken as a pair, and get the brighter one's: the difference is error, and would set them
light-years apart.

Needs numpy and scipy.
"""
import csv, gzip, os, struct, sys
import numpy as np
from scipy.spatial import cKDTree

SKY = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'assets', 'sky')
AS = np.radians(1 / 3600)
NEAR_PC = 100 / 3.261563777


def unit(ra, de):
    return np.c_[np.cos(de) * np.cos(ra), np.cos(de) * np.sin(ra), np.sin(de)]


def pairs(u, d, v):
    """Give each close pair the brighter star's distance."""
    changed = 0
    for i, j in sorted(cKDTree(u).query_pairs(60 * AS)):
        if d[i] > 0 and d[j] > 0 and d[i] != d[j] and abs(d[i] - d[j]) < 0.1 * min(d[i], d[j]):
            a, b = (i, j) if v[i] <= v[j] else (j, i)
            d[b] = d[a]
            changed += 1
    return changed


def main(path):
    with gzip.open(path, 'rt', encoding='utf-8') as f:
        cat = [x for x in csv.DictReader(f) if x['proper'] != 'Sol']
    num = lambda k: np.array([float(x[k]) if x[k] else np.nan for x in cat])
    ra, de, d, v, bv = num('ra') * np.pi / 12, np.radians(num('dec')), num('dist'), num('mag'), num('ci')
    failed = ~(d > 0) | (v - 5 * np.log10(np.where(d > 0, d, 1) / 10) < -9)
    d[failed] = 0
    u = unit(ra, de)
    tree = cKDTree(u)
    used = np.zeros(len(cat), bool)
    moves = np.nan_to_num(np.hypot(num('pm_ra'), num('pm_dec'))) / 1000      # arcsec a year
    fast = np.where((moves > 0.2) & (d > 0))[0]
    fast_tree = cKDTree(u[fast])

    def match(w, mag):
        k, j = tree.query(w)
        # the nearest that has a distance, where the very nearest has none
        k2, j2 = tree.query(w, k=3)
        out = np.zeros(len(w))
        for i in range(len(w)):
            if k[i] < 2 * AS:
                used[j[i]] = True
            else:
                f = [q for q in fast[fast_tree.query_ball_point(w[i], 120 * AS)]
                     if abs(v[q] - mag[i]) < 0.3 and np.linalg.norm(u[q] - w[i]) < (10 * moves[q] + 2) * AS]
                if f:
                    q = min(f, key=lambda q: abs(v[q] - mag[i]))
                    used[q] = True
                    out[i] = d[q]
                    continue
            for a, b in zip(k2[i], j2[i]):
                if a < 30 * AS and d[b] > 0:
                    out[i] = d[b]
                    break
        return out

    # The Bright Star Catalogue.
    rows = [l.split(',') for l in open(os.path.join(SKY, 'bsc5.csv'), encoding='utf-8') if l[0] != '#' and l.strip()]
    bu = unit(np.radians([float(r[1]) for r in rows]), np.radians([float(r[2]) for r in rows]))
    b_v = np.array([float(r[3]) for r in rows])
    bright = match(bu, b_v)
    by_hr = {}
    for i, x in enumerate(cat):
        if x['hr'] and int(x['hr']) not in by_hr:
            by_hr[int(x['hr'])] = i
    for i, r in enumerate(rows):
        j = by_hr.get(int(r[0]))
        if j is not None:
            used[j] = True
            if d[j] > 0:
                bright[i] = d[j]

    # The fainter points.
    raw = gzip.open(os.path.join(SKY, 'stars.bin.gz')).read()
    t = np.frombuffer(raw[4:], dtype=[('ra', '>f4'), ('de', '>f4'), ('v', '>i2'), ('bv', '>i2')])
    tu = unit(t['ra'].astype(float), t['de'].astype(float))
    faint = match(tu, t['v'] / 1000)

    # Near stars that neither holds.
    x = np.where((d > 0) & (d < NEAR_PC) & ~used)[0]
    x = x[np.argsort(v[x])]
    print(len(x), 'near stars added, V', v[x].min(), 'to', v[x].max())

    allu, alld = np.r_[bu, tu, u[x]], np.r_[bright, faint, d[x]]
    print(pairs(allu, alld, np.r_[b_v, t['v'] / 1000, v[x]]), 'companions given their star\'s distance')
    bright, faint, near = np.split(alld, [len(bright), len(bright) + len(faint)])
    for what, a in (('bright', bright), ('faint', faint)):
        print(what, len(a), 'without a distance', (a == 0).sum())
    print('bright ones without:', [r[7] or r[8] or r[0] for r, a, m in zip(rows, bright, b_v) if a == 0 and m < 4.5])

    colour = np.where(np.isnan(bv), 1.5, bv)         # unknown: a red dwarf, as nearly all of these are
    print(np.isnan(bv[x]).sum(), 'near stars without a colour')
    names = [cat[i]['proper'] or cat[i]['gl'] for i in x]
    text = '\n'.join(names).encode('utf-8')
    rec = np.zeros(len(x), dtype=[('ra', '>f8'), ('de', '>f8'), ('d', '>f4'), ('v', '>i2'), ('bv', '>i2')])
    rec['ra'], rec['de'], rec['d'] = ra[x], de[x], near
    rec['v'], rec['bv'] = np.round(v[x] * 1000), np.round(np.clip(colour[x], -0.5, 3) * 1000)
    out = os.path.join(SKY, 'star_distances.bin.gz')
    with open(out, 'wb') as f, gzip.GzipFile('', 'wb', 9, f, mtime=0) as z:
        for a in (bright, faint):
            z.write(struct.pack('>i', len(a)) + a.astype('>f4').tobytes())
        z.write(struct.pack('>i', len(x)) + rec.tobytes() + struct.pack('>i', len(text)) + text)
    print(out, os.path.getsize(out), 'bytes')


main(sys.argv[1])
