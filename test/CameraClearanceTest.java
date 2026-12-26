import java.lang.reflect.Field;
import java.lang.reflect.Method;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** The wheel and turns of the view never take the camera into the Sun, a planet or a moon. */
class CameraClearanceTest {
    private static final double DT = 1 / 60.0;
    private SolarSystemSimulation s;

    private static Field field(String name) throws Exception {
        Field f = SolarSystemSimulation.class.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    private Object call(String name, Class<?>[] types, Object... args) throws Exception {
        Method m = SolarSystemSimulation.class.getDeclaredMethod(name, types);
        m.setAccessible(true);
        return m.invoke(s, args);
    }

    private void view(double yaw, double pitch) throws Exception {
        call("setViewYaw", new Class<?>[]{double.class}, yaw);
        call("setViewPitch", new Class<?>[]{double.class}, pitch);
    }

    @BeforeEach void open() throws Exception {
        s = new SolarSystemSimulation();
        s.setSize(1600, 1000);
        field("simulationPaused").setBoolean(s, true);
        for (int i = 0; i < 60; i++) s.advanceFrame(DT);
    }

    private static double sunRadius() throws Exception { return field("SUN_RADIUS_M").getDouble(null); }

    private double[] eye() throws Exception {
        double d = (Double) call("computeCameraDistance", new Class<?>[0]);
        return (double[]) call("cameraFromSun", new Class<?>[]{double.class}, d);
    }

    /** The eye's height over the nearest surface of any body, in that body's radii. */
    private double clearance() throws Exception {
        double[] e = eye(), px = (double[]) field("planetX").get(s), py = (double[]) field("planetY").get(s), pz = (double[]) field("planetZ").get(s);
        double[][] moonRadius = (double[][]) field("MOON_RADIUS_M").get(null);
        double least = StarFlight.length(e) / sunRadius() - 1;
        for (int i = 0; i < SolarSystemSimulation.NAMES.length; i++) {
            double x = e[0] - px[i], y = e[1] - py[i], z = e[2] - pz[i];
            least = Math.min(least, Math.sqrt(x * x + y * y + z * z) / SolarSystemSimulation.RADIUS_M[i] - 1);
            for (int m = 0; m < SolarSystemSimulation.MOON_NAMES[i].length; m++) {
                double[] r = (double[]) call("moonRelPos", new Class<?>[]{int.class, int.class}, i, m);
                least = Math.min(least, StarFlight.length(new double[]{x - r[0], y - r[1], z - r[2]}) / moonRadius[i][m] - 1);
            }
        }
        return least;
    }

    private void frames(int n, String where) throws Exception {
        for (int k = 0; k < n; k++) {
            s.advanceFrame(DT);
            double c = clearance();
            assertTrue(c > 0.149, where + ": " + c + " radii");
        }
    }

    private void follow(int planet, int moon) throws Exception {
        field("cameraFocusIndex").setInt(s, planet);
        field("cameraFocusMoon").setInt(s, moon);
        s.followingPlanet = moon < 0;
        s.followingMoon = moon >= 0;
        if (moon < 0) { field("autoZoomEnabled").setBoolean(s, true); call("focusPlanetImmediate", new Class<?>[]{int.class}, planet); }
        else call("focusMoonImmediate", new Class<?>[]{int.class, int.class}, planet, moon);
        s.advanceFrame(DT);
    }

    @Test void theWheelStopsAboveTheSun() throws Exception {
        for (double pitch : new double[]{0, 1.2}) {
            view(0.7, pitch);
            for (int n = 0; n < 80; n++) {
                s.dollyBy(SolarSystemSimulation.WHEEL_STEP);
                frames(6, "the Sun");
            }
            frames(60, "the Sun");
            assertEquals(1 + SolarSystemSimulation.MIN_ALT_RADII, StarFlight.length(eye()) / sunRadius(), 0.02);
            s.dollyBy(1 / SolarSystemSimulation.WHEEL_STEP);         // and the first notch back moves it
            frames(30, "the Sun");
            assertEquals(1 + SolarSystemSimulation.MIN_ALT_RADII * SolarSystemSimulation.WHEEL_STEP, StarFlight.length(eye()) / sunRadius(), 0.02);
        }
    }

    @Test void theWheelStopsAboveEveryPlanetAndMoon() throws Exception {
        for (int i = 0; i < SolarSystemSimulation.NAMES.length; i++)
            for (int m = -1; m < SolarSystemSimulation.MOON_NAMES[i].length; m++) {
                String name = m < 0 ? SolarSystemSimulation.NAMES[i] : SolarSystemSimulation.MOON_NAMES[i][m];
                view(0.5 + i, 0.9);
                follow(i, m);
                for (int n = 0; n < 40; n++) { s.dollyBy(SolarSystemSimulation.WHEEL_STEP); frames(2, name); }
                frames(40, name);
            }
    }

    @Test void backingAwayFromAMoonGoesRoundItsPlanet() throws Exception {
        for (int i = 0; i < SolarSystemSimulation.NAMES.length; i++)
            for (int m = 0; m < Math.min(3, SolarSystemSimulation.MOON_NAMES[i].length); m++) {
                String name = SolarSystemSimulation.MOON_NAMES[i][m];
                // The view for which the planet is straight behind the camera.
                double[] r = (double[]) call("moonRelPos", new Class<?>[]{int.class, int.class}, i, m);
                double away = StarFlight.length(r);
                boolean up = r[2] < 0;                               // (the view is never from below)
                if (!up && r[2] / away > 0.2) continue;
                view(Math.atan2(-r[0], -r[1]), Math.min(1.5, Math.acos(Math.max(0, -r[2] / away))));
                follow(i, m);
                for (int n = 0; n < 60; n++) { s.dollyBy(1 / SolarSystemSimulation.WHEEL_STEP); frames(3, name + " out"); }
                frames(40, name + " out");
                for (int n = 0; n < 80; n++) { s.dollyBy(SolarSystemSimulation.WHEEL_STEP); frames(3, name + " in"); }
                frames(40, name + " in");
                // As far out as the planet, turned all the way round.
                s.dollyBy(1);
                s.currentZoom = s.zoomForEyeDistance(away);
                field("targetZoom").setDouble(s, s.currentZoom);
                for (double yaw = 0; yaw < 2 * Math.PI; yaw += 0.05) { view(yaw, 1.45); frames(1, name + " turning"); }
            }
    }
}
