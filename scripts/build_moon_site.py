"""
Builds the ground of a lunar landing site for MoonTerrain (run once; the result is committed).

    python -I scripts/build_moon_site.py <download dir>

From the download dir:
  nac/NAC_DTM_APOLLO17.TIF   LROC NAC stereo heights, 5 m per pixel (PDS LRO-L-LROC-5-RDR-V1.0).
  wide/wide.npy, corner.txt  SLDEM2015, 512 px/degree (59 m): the float tile's rows and columns
                             around the site. Fetched here by HTTP ranges (59 MB) if missing.

Writes assets/moon/surface/apollo17.ter.gz: square height grids centred on the landing site, in
an azimuthal equidistant projection (metres east and north along the sphere of 1737.4 km):
  5 m to 5 km       the NAC heights
  10 m to 18 km     the NAC heights, easing into SLDEM2015 where they end
  60 m to 105 km    SLDEM2015
Heights are measured, never exaggerated or made up. Needs numpy and scipy.
"""
import concurrent.futures as cf, gzip, math, os, re, site, struct, sys, time, urllib.request
sys.path.append(site.getusersitepackages())       # python -I leaves it out
import numpy as np
from scipy.ndimage import distance_transform_edt, map_coordinates, spline_filter

R = 1737400.0
LAT, LON = 20.19080, 30.77168                     # the lunar module, as ApolloReconstruction
OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'assets', 'moon', 'surface')
SLDEM = 'https://imbrium.mit.edu/DATA/SLDEM2015/TILES/FLOAT_IMG/SLDEM2015_512_00N_30N_000_045_FLOAT.IMG'
PPD, COLS = 512, 23040


def fetch_wide(folder):
    """The SLDEM2015 tile (0..30 N, 0..45 E) within 3.65 deg of latitude and 3.95 of longitude."""
    r0, r1 = int((30 - LAT - 3.65) * PPD), int((30 - LAT + 3.65) * PPD)
    c0, c1 = int((LON - 3.95) * PPD), int((LON + 3.95) * PPD)
    n = (c1 - c0) * 4

    def get(rows):
        rg = [((r * COLS + c0) * 4, (r * COLS + c0) * 4 + n - 1) for r in rows]
        q = urllib.request.Request(SLDEM, headers={
            'Range': 'bytes=' + ','.join('%d-%d' % x for x in rg), 'User-Agent': 'moon-site-builder'})
        for attempt in range(4):
            try:
                with urllib.request.urlopen(q, timeout=60) as f:
                    if f.status != 206:
                        raise IOError('expected 206 Partial Content, got %d' % f.status)
                    body, ctype = f.read(), f.headers['Content-Type']
                mark = b'--' + re.search(r'boundary="?([^";]+)', ctype).group(1).encode()
                out, p = {}, 0
                while len(out) < len(rg):
                    p = body.index(mark, p)
                    e = body.index(b'\r\n\r\n', p)
                    out[int(re.search(rb'bytes (\d+)-', body[p:e]).group(1))] = body[e + 4:e + 4 + n]
                    p = e + 4 + n
                return np.stack([np.frombuffer(out[a], '<f4') for a, _ in rg])
            except Exception:
                if attempt == 3:
                    raise
                time.sleep(2 * (attempt + 1))

    rows = list(range(r0, r1))
    with cf.ThreadPoolExecutor(4) as ex:
        a = np.concatenate(list(ex.map(get, [rows[i:i + 60] for i in range(0, len(rows), 60)])))
    os.makedirs(folder, exist_ok=True)
    np.save(folder + '/wide.npy', a)
    with open(folder + '/corner.txt', 'w') as f:
        f.write('%d %d\n' % (r0, c0))


def grid(half, step):
    """Latitude and longitude (rad) of the grid's nodes, north row first."""
    k = int(round(half / step))
    e, n = np.meshgrid(np.arange(-k, k + 1) * step, np.arange(k, -k - 1, -1) * step)
    rho = np.hypot(e, n)
    c, p0 = rho / R, math.radians(LAT)
    s = np.where(rho > 0, np.sin(c) / np.maximum(rho, 1e-9), 1 / R)
    lat = np.arcsin(np.cos(c) * math.sin(p0) + n * s * math.cos(p0))
    lon = math.radians(LON) + np.arctan2(e * s, math.cos(p0) * np.cos(c) - n * s * math.sin(p0))
    return lat, lon


def main(src):
    if not os.path.exists(src + '/wide/wide.npy'):
        fetch_wide(src + '/wide')
    wide = np.load(src + '/wide/wide.npy') * 1000.0
    r0, c0 = map(int, open(src + '/wide/corner.txt').read().split())

    coeff = spline_filter(wide, order=3, output=np.float32, mode='nearest')

    def sldem(lat, lon):
        return map_coordinates(coeff, [(30 - np.degrees(lat)) * PPD - 0.5 - r0, np.degrees(lon) * PPD - 0.5 - c0],
                               order=3, mode='nearest', output=np.float32, prefilter=False)

    # The NAC heights: equirectangular, true to scale at 20 N, longitudes from 180.
    W, H, X0, Y0, PX, K = 9985, 11600, -4276880.0, 645990.0, 5.0, math.cos(math.radians(20))
    raw = np.ndarray((H, W), '<f4', np.memmap(src + '/nac/NAC_DTM_APOLLO17.TIF', 'u1', 'r'), 93471)

    def nac_px(lat, lon):
        return (Y0 - lat * R) / PX - 0.5, ((lon - math.pi) * R * K - X0) / PX - 0.5

    lat, lon = grid(5000, 5)
    y, x = nac_px(lat, lon)
    a, b = int(y.min()) - 8, int(x.min()) - 8
    crop = np.array(raw[a:int(y.max()) + 9, b:int(x.max()) + 9])
    if (crop < -1e6).any():
        raise SystemExit('the NAC heights have gaps within 5 km')
    fine = map_coordinates(crop, [y - a, x - b], order=3, output=np.float32)
    shift = float(np.median(fine[::10, ::10] - sldem(lat[::10, ::10], lon[::10, ::10])))
    print('NAC minus SLDEM2015 within 5 km: median %.2f m, spread (1 sigma) %.2f m' % (
        shift, float(np.std(fine[::10, ::10] - sldem(lat[::10, ::10], lon[::10, ::10])))))

    # 10 m: means of 2 x 2 NAC pixels, where all are measured; weight 0 at a gap to 1 at 1.5 km from it.
    q = np.array(raw[:H // 2 * 2, :W // 2 * 2]).reshape(H // 2, 2, W // 2, 2)
    ok = (q > -1e6).all(axis=(1, 3))
    mean = np.where(ok, q.mean(axis=(1, 3), dtype=np.float64), 0)
    with cf.ThreadPoolExecutor(3) as ex:
        near = ex.submit(distance_transform_edt, ~ok, return_distances=False, return_indices=True)
        gap = ex.submit(distance_transform_edt, np.pad(ok, 1))
        outer = ex.submit(lambda: sldem(*grid(105000, 60)))
        ii, gap, outer = near.result(), gap.result(), outer.result()
    mean = mean[ii[0], ii[1]]                      # beyond the edges: the nearest height, at weight 0
    w = np.clip((gap[1:-1, 1:-1] - 3) * 10 / 1500, 0, 1)
    w = w * w * (3 - 2 * w)
    lat, lon = grid(18000, 10)
    y, x = nac_px(lat, lon)
    yx = [(y + 0.5) / 2 - 0.5, (x + 0.5) / 2 - 0.5]
    ww = np.clip(map_coordinates(w, yx, order=1, cval=0), 0, 1)
    with cf.ThreadPoolExecutor(2) as ex:
        far = ex.submit(sldem, lat, lon)
        nac = ex.submit(map_coordinates, mean.astype(np.float32), yx, order=3, mode='nearest')
        far, nac = far.result(), nac.result()
    mid = far + ww * (nac - far)

    os.makedirs(OUT, exist_ok=True)
    path = OUT + '/apollo17.ter.gz'
    with open(path, 'wb') as raw_out, gzip.GzipFile('', 'wb', 6, raw_out, mtime=0) as f:
        f.write(struct.pack('>4sddi', b'TER1', LAT, LON, 3))
        for z, step in ((fine, 5.0), (mid, 10.0), (outer, 60.0)):
            lo, hi = float(z.min()), float(z.max())
            unit = (hi - lo) / 65535
            v = np.rint((z - lo) / unit).astype(np.int64)
            d = np.diff(v, axis=1, prepend=0).astype(np.uint16)       # differences along each row, mod 65536
            f.write(struct.pack('>iddd', z.shape[0], step, lo, unit))
            f.write((d >> 8).astype(np.uint8).tobytes())
            f.write((d & 255).astype(np.uint8).tobytes())
            print('%5.0f m grid: %d x %d, %.1f .. %.1f m, unit %.3f m' % (step, *z.shape, lo, hi, unit))
    print('%s: %.1f MB' % (os.path.normpath(path), os.path.getsize(path) / 1e6))


if __name__ == '__main__':
    main(sys.argv[1])
