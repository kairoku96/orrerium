/** The landing site's ground, loaded once for all the tests: a copy for each would not fit in their memory. */
final class MoonSite {
    static final MoonTerrain GROUND = load();

    private static MoonTerrain load() {
        try { return MoonTerrain.load("apollo17"); }
        catch (Exception e) { throw new IllegalStateException(e); }
    }
}
