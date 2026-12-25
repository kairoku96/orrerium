"""
The planets known around other stars within 1,000 light-years, and their stars' sizes (run once;
the result is committed).

    python scripts/build_planet_systems.py <pscomppars.csv>

The input is the Planetary Systems Composite Parameters table of the NASA Exoplanet Archive
(exoplanetarchive.ipac.caltech.edu, doi 10.26133/NEA13), with these columns:
pl_name hostname ra dec sy_dist sy_vmag st_teff st_rad st_mass pl_orbper pl_orbsmax pl_orbeccen
pl_orbincl pl_orblper pl_orbtper pl_tranmid pl_rade pl_radeerr1 disc_year.

It writes assets/sky/planets.csv, with an empty field for what is not measured:
  S,index,ra,dec,distance_pc,V,Teff_K,radius_Rsun,name     a star, and its planets after it:
  P,name,period_d,a_AU,e,inclination_deg,omega_deg,transit_BJD,periastron_BJD,radius_Rearth,1 if that is measured (else from its mass),year
The index is the star's number in StarSpace.Places (bsc5.csv, stars.bin.gz, then the near stars of
star_distances.bin.gz, each in its order), or -1 for one that none of them holds.

A star is the archive's when it is within 2', or 5' if nearer than
10 parsecs (it may have moved since the catalogue's date), its
distance agrees to 8% and its brightness to a magnitude and a half (or within
15 parsecs, where the archive has a few old distances, its brightness alone to 0.3), or when it is
within 5" and its brightness agrees to 0.7. One without a distance takes the archive's. Of several, the nearest in
place. A missing orbit size comes from the period and the star's mass (Kepler's third law).

Needs numpy and scipy.
"""
import csv, gzip, os, struct, sys
import numpy as np
from scipy.spatial import cKDTree

SKY = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'assets', 'sky')
MOST_PC = 1000 / 3.261563777


def unit(ra, de):
    return np.c_[np.cos(de) * np.cos(ra), np.cos(de) * np.sin(ra), np.sin(de)]


def stars():
    """Unit vector, distance and V of the app's stars, in StarSpace.Places' order."""
    rows = [l.split(',') for l in open(os.path.join(SKY, 'bsc5.csv'), encoding='utf-8') if l[0] != '#' and l.strip()]
    t = np.frombuffer(gzip.open(os.path.join(SKY, 'stars.bin.gz')).read()[4:], dtype=[('ra', '>f4'), ('de', '>f4'), ('v', '>i2'), ('bv', '>i2')])
    raw, at, parts = gzip.open(os.path.join(SKY, 'star_distances.bin.gz')).read(), 0, []
    for kind in ('>f4', '>f4', [('ra', '>f8'), ('de', '>f8'), ('d', '>f4'), ('v', '>i2'), ('bv', '>i2')]):
        n = struct.unpack_from('>i', raw, at)[0]
        parts.append(np.frombuffer(raw, dtype=kind, count=n, offset=at + 4))
        at += 4 + parts[-1].nbytes
    b, f, near = parts
    return (np.r_[unit(np.radians([float(r[1]) for r in rows]), np.radians([float(r[2]) for r in rows])),
                  unit(t['ra'].astype(float), t['de'].astype(float)), unit(near['ra'], near['de'])],
            np.r_[b, f, near['d']].astype(float), np.r_[[float(r[3]) for r in rows], t['v'] / 1000, near['v'] / 1000])


def short(x, digits=6):
    return '' if x == '' else '%.*g' % (digits, float(x))


def main(path):
    with open(path, encoding='utf-8', newline='') as f:
        table = list(csv.DictReader(l for l in f if l[0] != '#'))
    u, d, v = stars()
    tree = cKDTree(u)
    hosts = {}
    for r in table:
        if r['sy_dist'] and float(r['sy_dist']) < MOST_PC and r['sy_vmag'] and r['st_rad'] and r['st_teff'] and r['pl_orbper']:
            if r['pl_orbsmax'] or r['st_mass']:
                hosts.setdefault(r['hostname'], []).append(r)
    out, held, planets, taken = [], 0, 0, {}
    for name in sorted(hosts, key=lambda n: float(hosts[n][0]['sy_dist'])):
        ps = sorted(hosts[name], key=lambda r: float(r['pl_orbper']))
        s = ps[0]
        w, dist, mag = unit(np.radians([float(s['ra'])]), np.radians([float(s['dec'])]))[0], float(s['sy_dist']), float(s['sy_vmag'])
        near = [i for i in tree.query_ball_point(w, np.radians((5 if dist < 10 else 2) / 60)) if (abs(d[i] / dist - 1) < 0.08 and abs(v[i] - mag) < 1.5 or max(dist, d[i]) < 15 and abs(v[i] - mag) < 0.3
                or np.linalg.norm(u[i] - w) < np.radians(5 / 3600) and abs(v[i] - mag) < 0.7) and i not in taken]
        i = min(near, key=lambda i: np.linalg.norm(u[i] - w), default=-1)
        if i >= 0:
            taken[i] = name
            held += 1
        out.append(','.join(['S', str(i), s['ra'], s['dec'], short(dist), short(mag), short(s['st_teff']), short(s['st_rad']), name.replace(',', ' ')]))
        for r in ps:
            p = float(r['pl_orbper'])
            a = r['pl_orbsmax'] or (float(r['st_mass']) * (p / 365.25) ** 2) ** (1 / 3)
            out.append(','.join(['P', r['pl_name'].replace(',', ' '), short(p, 10), short(a), short(r['pl_orbeccen']), short(r['pl_orbincl']), short(r['pl_orblper']),
                                 short(r['pl_tranmid'], 12), short(r['pl_orbtper'], 12), short(r['pl_rade'], 4), '1' if r['pl_radeerr1'] else '0', r['disc_year']]))
            planets += 1
    with open(os.path.join(SKY, 'planets.csv'), 'w', encoding='utf-8', newline='\n') as f:
        f.write('# Planets of other stars within 1,000 light-years, from the NASA Exoplanet Archive (doi 10.26133/NEA13), by scripts/build_planet_systems.py, which says what each field is.\n')
        f.write('\n'.join(out) + '\n')
    print(len(hosts), 'stars,', held, 'of them already in the sky;', planets, 'planets')


main(sys.argv[1])
