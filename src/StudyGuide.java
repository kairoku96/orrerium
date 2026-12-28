import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What AST101 students study from, beside the lessons themselves: what each lesson teaches them
 * to do ({@link #goals}), the course's words ({@link #TERMS}), and which questions an exam review
 * asks ({@link #examQuestions}).
 */
final class StudyGuide {
    private StudyGuide() { }

    // ---------------------------------------------------------------- goals

    /** What a student can do after a lesson (by its place in {@link LessonStudio#buildLessons}), or none. */
    static List<String> goals(int lesson) {
        return switch (lesson) {
            case LessonStudio.ANGULAR -> List.of(
                    "Explain how the small Moon can cover the huge Sun",
                    "Tell a total eclipse from an annular one",
                    "Measure sizes in the sky with your hand");
            case LessonStudio.SCALE -> List.of(
                    "Say how long light takes to cross the Solar System",
                    "Explain why looking far away is looking back in time",
                    "Picture how empty the Solar System is");
            case LessonStudio.SKY -> List.of(
                    "Tell someone where to look, using two angles",
                    "Find your latitude from the pole star");
            case LessonStudio.MOON -> List.of(
                    "Work out the Moon's phase from where it is",
                    "Explain why we always see the same side of it",
                    "Say when eclipses happen, and why they are rare");
            case LessonStudio.ORBITS -> List.of(
                    "Describe an orbit's shape with one number",
                    "Say where a planet moves fastest, and why",
                    "Explain why distance doesn't cause the seasons");
            case LessonStudio.RETROGRADE -> List.of(
                    "Explain why Mars sometimes seems to go backward",
                    "Use Venus's phases to show that it orbits the Sun");
            case LessonStudio.PARALLAX -> List.of(
                    "Explain how we measure the distance to a star",
                    "Compare two stars' distances from their shifts");
            case LessonStudio.WEIGH -> List.of(
                    "Say which of two planets has the longer year",
                    "Explain what keeps a planet in its orbit",
                    "Explain how an orbit tells us a mass");
            case LessonStudio.LIGHT -> List.of(
                    "Tell a star's luminosity from how bright it looks",
                    "Work out how sunlight weakens with distance");
            case LessonStudio.BLACKBODY -> List.of(
                    "Read a star's temperature from its colour",
                    "Explain why Venus is hotter than Mercury",
                    "Say where a planet could have liquid water");
            case LessonStudio.MAGNITUDE -> List.of(
                    "Explain why atoms absorb only certain colours",
                    "Tell what a star is made of from its lines",
                    "Say how the lines show a star's temperature");
            case LessonStudio.TELESCOPE -> List.of(
                    "Compare how much light two telescopes catch",
                    "Say what decides how much detail they can see",
                    "Explain why we put telescopes in space");
            case LessonStudio.JUPITER_MOONS -> List.of(
                    "Say which of Jupiter's moons goes around fastest",
                    "Explain what a resonance is");
            case LessonStudio.KIRKWOOD -> List.of(
                    "Explain why the asteroid belt has gaps",
                    "Work out an asteroid's year from Jupiter's");
            case LessonStudio.TIDES -> List.of(
                    "Explain why most beaches get two high tides a day",
                    "Say when the biggest and smallest tides come",
                    "Explain how tides lock a moon's spin");
            case LessonStudio.RINGS -> List.of(
                    "Explain how we know Saturn's rings aren't solid",
                    "Say how a moon can keep a gap open");
            case LessonStudio.COMETS -> List.of(
                    "Say when a comet grows a tail, and why",
                    "Work out which way its tail points",
                    "Explain why meteor showers come back each year");
            case LessonStudio.FORMATION -> List.of(
                    "Describe the pattern in the planets' orbits",
                    "Explain how a cloud became a flat disc",
                    "Say why giant planets formed far from the Sun");
            case LessonStudio.STAR -> List.of(
                    "Describe the Sun from its surface to its core",
                    "Explain what stops a star from collapsing",
                    "Say what powers the Sun and how the energy gets out");
            case LessonStudio.INTERIORS -> List.of(
                    "Use density to say what a planet is made of",
                    "Explain why iron is in the middle",
                    "Say how earthquakes show a liquid core");
            case LessonStudio.WOBBLE -> List.of(
                    "Explain why a star with a planet wobbles",
                    "Describe two ways to find a planet we can't see",
                    "Compare planets' sizes from the light they block");
            default -> List.of();
        };
    }

    // ---------------------------------------------------------------- the glossary

    /**
     * One of the course's words. {@code forms} are the ways the lessons write it; {@code plain} says
     * whether it is also picked out where a lesson uses it unmarked (not a word with an everyday
     * meaning, such as "seeing" or "focus").
     */
    record Term(String name, String meaning, boolean plain, List<String> forms) { }

    private static Term term(String name, String meaning, String... more) { return make(name, meaning, true, more); }
    private static Term everyday(String name, String meaning, String... more) { return make(name, meaning, false, more); }
    private static Term make(String name, String meaning, boolean plain, String... more) {
        List<String> f = new ArrayList<>(List.of(name));
        f.addAll(Arrays.asList(more));
        return new Term(name, meaning, plain, List.copyOf(f));
    }

    /** In alphabetical order. */
    static final List<Term> TERMS = List.of(
            term("absorption line", "A dark line in a star's light, at a colour that atoms in its gas have taken out.", "absorption lines"),
            term("adaptive optics", "A mirror that bends hundreds of times a second to undo the blur from moving air."),
            term("altitude", "How high something is above the horizon, as an angle: 0° at the horizon, 90° straight overhead."),
            term("angular size", "How big something looks, measured as an angle. It depends on both its real size and its distance."),
            term("annular eclipse", "A solar eclipse when the Moon is too far away to cover the whole Sun, so a bright ring is left.", "annular eclipses"),
            term("aphelion", "The point of an orbit farthest from the Sun."),
            term("apogee", "The point of the Moon's orbit farthest from Earth."),
            term("arcsecond", "A tiny angle: 1/3,600 of a degree. A coin about 5 km away looks this wide.", "arcseconds"),
            term("asteroid belt", "The region between Mars and Jupiter where most of the known asteroids orbit the Sun."),
            term("astronomical unit", "The average distance from Earth to the Sun, about 150 million km. Its short name is AU.", "astronomical units", "AU"),
            term("azimuth", "Which way to face, as an angle from north through east: north 0°, east 90°, south 180°, west 270°."),
            term("Cassini Division", "The widest gap in Saturn's rings, kept open by the repeated tugs of the moon Mimas."),
            term("centre of mass", "The balance point of two bodies in orbit. Both circle it, and the heavier one is closer to it."),
            term("circumpolar", "Said of a star that never sets where you are, because it is close to the pole of the sky."),
            term("coma", "The glowing cloud of gas and dust around the solid centre of a comet."),
            term("comet", "A lump of ice and dust that orbits the Sun. Near the Sun its ice turns to gas, and it grows a tail.", "comets"),
            term("convection", "Hot material rising and cool material sinking, which carries heat upward."),
            term("convection zone", "The outer part of the Sun, where hot gas rises, cools and sinks again."),
            everyday("core", "The innermost part of a star or planet, where it is hottest and densest."),
            everyday("crust", "The thin, solid outer layer of a rocky planet or moon."),
            term("density", "How much mass is packed into each bit of space. Water has 1 gram in each cubic centimetre."),
            term("differentiation", "The sorting of a melted planet into layers: heavy iron sinks and lighter rock floats up."),
            term("diffraction limit", "The finest detail a perfect telescope can see, set by light spreading out at the edge of its mirror."),
            term("Doppler effect", "The change in a wave when its source moves. Light shifts toward blue as a star comes closer and toward red as it moves away."),
            term("earthshine", "Sunlight that bounces off Earth and faintly lights the dark part of the Moon."),
            term("eccentricity", "How stretched an orbit is. 0 is a perfect circle, and close to 1 is very long and thin."),
            term("eclipse season", "A few weeks, about twice a year, when the Moon's tilted orbit crosses the Sun line, so eclipses can happen.", "eclipse seasons"),
            term("ellipse", "A stretched circle. The orbits of the planets are ellipses.", "ellipses"),
            term("first quarter", "The Moon's phase about a week after new moon, a quarter of the way round. Half of its face is lit."),
            everyday("flux", "How much light lands on each square metre. It gets weaker as you move away from the star."),
            everyday("focus", "One of two special points inside an ellipse. The Sun is at one focus of every planet's orbit.", "foci"),
            term("frost line", "The distance from a young star past which water froze to ice. The Sun's was between Mars and Jupiter."),
            term("full moon", "The phase when the Moon is on the far side of Earth from the Sun, and we see its whole lit face."),
            term("greenhouse effect", "The way a planet's air lets sunlight in but slows the heat going back out, which keeps it warmer."),
            term("habitable zone", "The distances from a star where a planet like Earth could have liquid water.", "habitable zones"),
            term("hydrostatic equilibrium", "The balance inside a star or planet between gravity pulling in and pressure pushing out."),
            everyday("ices", "Water, ammonia and methane. Astronomers call them ices even when they are hot and fluid, deep in a planet."),
            term("inverse-square law", "Light weakens with the square of the distance: twice as far, one quarter as bright."),
            term("Kepler's first law", "The orbit of a planet is an ellipse, with the Sun at one focus."),
            term("Kepler's second law", "A planet moves faster when it is closer to the Sun: it sweeps out equal areas in equal times."),
            term("Kepler's third law", "The farther a planet is from the Sun, the longer its year."),
            term("Kirkwood gaps", "Distances from the Sun with hardly any asteroids, because Jupiter's repeated tugs cleared them out."),
            term("latitude", "How far north or south of the equator you are, from 0° at the equator to 90° at a pole."),
            term("libration", "A slow rocking of the Moon's face as we see it, which lets us peek a little around its edges."),
            term("light-year", "The distance light travels in one year: about 9.5 trillion km.", "light-years"),
            term("luminosity", "The total power a star gives off in all directions. It doesn't depend on where you are."),
            term("lunar eclipse", "When the Moon passes through Earth's shadow. It can only happen at full moon.", "lunar eclipses"),
            term("mantle", "The thick layer of rock between a planet's crust and its core."),
            term("meteor shower", "Many shooting stars over a few nights, when Earth crosses the dust that a comet left along its orbit.", "meteor showers"),
            term("neap tides", "The smallest tides, around the half Moons, when the Sun and Moon pull at right angles.", "neap tide"),
            term("neutrinos", "Tiny particles made by fusion that pass through almost everything, even the whole Sun.", "neutrino"),
            term("new moon", "The phase when the Moon is on the Sun's side of Earth, with its lit half facing away from us.", "new moons"),
            term("north celestial pole", "The still point that the northern sky seems to turn around. Earth's axis points to it."),
            term("nuclear fusion", "Small atoms' centres joining into a bigger one. It powers the stars.", "fusion"),
            term("opposition", "When the Sun, Earth and an outer planet are in line, with Earth in the middle."),
            everyday("orbit", "The path that one body follows around another, bent by gravity."),
            term("P waves", "Earthquake waves that squeeze and stretch what they pass through. They can cross a liquid.", "P wave"),
            term("parallax", "The shift of a nearby object against a far background when you look from two places. Closer stars shift more."),
            term("perigee", "The point of the Moon's orbit closest to Earth."),
            term("perihelion", "The point of an orbit closest to the Sun."),
            term("red dwarf", "A small, cool, faint star. Most stars are like this.", "red dwarfs"),
            term("red giant", "A cool star that gives off a lot of light because it is enormous.", "red giants"),
            everyday("resolution", "The finest detail a telescope can see. A wider mirror has a finer resolution."),
            term("resonance", "When orbits keep a simple rhythm, such as 2 trips to 1, so the same tugs repeat and add up."),
            term("retrograde motion", "When a planet seems to go backward against the stars for a while."),
            term("S waves", "Earthquake waves that shake from side to side. They can't cross a liquid.", "S wave"),
            everyday("seeing", "The blur that moving air gives a telescope's picture."),
            term("shepherd moon", "A small moon whose gravity keeps the edge of a ring sharp.", "shepherd moons"),
            term("solar eclipse", "When the Moon's shadow falls on Earth. It can only happen at new moon.", "solar eclipses"),
            term("solar nebula", "The turning cloud of gas and dust that the Sun and planets formed from, 4.6 billion years ago."),
            term("solar wind", "A thin stream of tiny particles that blows outward from the Sun all the time."),
            term("spring tides", "The biggest tides, around new moon and full moon, when the Sun and Moon pull in line.", "spring tide"),
            term("Stefan–Boltzmann law", "Hotter things give off far more light: twice the temperature gives 16 times the light from each square metre."),
            term("synchronous rotation", "Spinning exactly once per orbit, so the same side always faces the body it goes around."),
            term("tidal locking", "When tides have slowed a body's spin until the same side always faces the body it goes around."),
            term("tides", "The rise and fall of the sea, caused by the pull of the Moon and the Sun.", "tide"),
            term("total lunar eclipse", "A lunar eclipse with the whole Moon inside the dark core of Earth's shadow."),
            term("total solar eclipse", "A solar eclipse when the Moon covers the whole Sun, as seen from inside its dark shadow."),
            term("transit", "When a planet passes in front of its star. The star looks a little dimmer while it crosses."),
            term("umbra", "The dark core of a shadow, where no direct sunlight reaches."),
            term("Wien's law", "The hotter something is, the bluer the light it gives off most strongly."),
            term("zenith", "The point in the sky straight overhead."));

    private static final Map<String, Term> BY_FORM = new HashMap<>();
    private static final Pattern ANY;
    static {
        List<String> all = new ArrayList<>();
        for (Term t : TERMS) for (String f : t.forms()) {
            BY_FORM.put(f.toLowerCase(Locale.ENGLISH), t);
            if (t.plain()) all.add(f);
        }
        all.sort(Comparator.comparingInt(String::length).reversed());        // "total solar eclipse" before "solar eclipse"
        StringBuilder b = new StringBuilder("(?<![\\p{L}\\d-])(?:");
        for (int i = 0; i < all.size(); i++) b.append(i == 0 ? "" : "|").append(Pattern.quote(all.get(i)));
        ANY = Pattern.compile(b.append(")(?![\\p{L}\\d-])").toString(), Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    }

    /** The word a lesson marks as {@code text} ({k:...}), or null. */
    static Term marked(String text) { return BY_FORM.get(text.strip().toLowerCase(Locale.ENGLISH)); }

    /** Where a course explains a word: the lesson's place in it, and the step's in the lesson (both from 0). */
    record Place(int lesson, int step) {
        boolean notAfter(int l, int s) { return lesson < l || lesson == l && step <= s; }
    }

    private static final Pattern MARK = Pattern.compile("\\{[kpavg]:([^}]*)}");

    /** Words whose first mention only names them: the step to see instead. */
    private static final Map<String, String> SEE = Map.of("lunar eclipse", "What happens when the Moon enters Earth's shadow?");
    private static final Pattern BOLD = Pattern.compile("\\*\\*([^*]+)\\*\\*");

    /** The step that explains each word: the first that marks it or sets it in bold, else the first that uses it. */
    static Map<Term, Place> places(List<LessonStudio.LessonDef> lessons) {
        Map<Term, Place> marks = new HashMap<>(), uses = new HashMap<>();
        for (int l = 0; l < lessons.size(); l++) {
            List<LessonStudio.Step> steps = lessons.get(l).steps;
            for (int k = 0; k < steps.size(); k++) {
                LessonStudio.Step s = steps.get(k);
                if (s.quiz != null) continue;
                Place here = new Place(l, k);
                for (String t : new String[]{s.html, s.predict == null ? null : s.predict.reveal, s.key, s.more, s.maths}) {
                    if (t == null) continue;
                    t = t.replaceAll("\\s+", " ");
                    for (Matcher m = MARK.matcher(t); m.find(); ) { Term w = marked(m.group(1)); if (w != null) marks.putIfAbsent(w, here); }
                    for (Matcher m = BOLD.matcher(t); m.find(); ) { Term w = marked(m.group(1)); if (w != null) marks.putIfAbsent(w, here); }
                    for (Matcher m = ANY.matcher(LessonStudio.plainText(t)); m.find(); ) uses.putIfAbsent(marked(m.group()), here);
                }
            }
        }
        uses.putAll(marks);
        for (int l = 0; l < lessons.size(); l++)
            for (int k = 0; k < lessons.get(l).steps.size(); k++)
                for (Map.Entry<String, String> e : SEE.entrySet())
                    if (lessons.get(l).steps.get(k).title.equals(e.getValue())) uses.put(marked(e.getKey()), new Place(l, k));
        return uses;
    }

    /**
     * Picks the words out of a step's text, so they can be clicked: those the text marks, and the
     * first use of any other that this step or an earlier one has explained.
     */
    static final class Reader {
        private final Map<Term, Place> places;
        private final int lesson, step;
        Reader(Map<Term, Place> places, int lesson, int step) { this.places = places; this.lesson = lesson; this.step = step; }

        /** A stretch of text, and the word it is, or null. */
        record Part(String text, Term term) { }

        List<Part> split(String text, boolean marked, Set<Term> used) {
            if (marked) {
                Term t = StudyGuide.marked(text);
                if (t != null) used.add(t);
                return List.of(new Part(text, t));
            }
            List<Part> out = new ArrayList<>();
            int from = 0;
            for (Matcher m = ANY.matcher(text); m.find(); ) {
                Term t = StudyGuide.marked(m.group());
                Place p = places.get(t);
                if (p == null || !p.notAfter(lesson, step) || !used.add(t)) continue;
                if (m.start() > from) out.add(new Part(text.substring(from, m.start()), null));
                out.add(new Part(m.group(), t));
                from = m.end();
            }
            if (from < text.length()) out.add(new Part(text.substring(from), null));
            return out;
        }
    }

    // ---------------------------------------------------------------- exam review

    static final int EXAM_QUESTIONS = 10;

    /**
     * A mixed review: one question from each of {@link #EXAM_QUESTIONS} lessons, in no order. A lesson
     * gives one the student has missed if there is one, else as likely an exam question as a check.
     */
    static List<LessonStudio.Step> examQuestions(List<LessonStudio.LessonDef> lessons, java.util.function.Predicate<LessonStudio.Step> missed, Random rnd) {
        List<LessonStudio.LessonDef> from = new ArrayList<>(lessons);
        Collections.shuffle(from, rnd);
        // A lesson with a missed question comes first, so it is always among those asked.
        from.sort(Comparator.comparing(L -> questions(L).stream().noneMatch(missed)));
        List<LessonStudio.Step> out = new ArrayList<>();
        for (LessonStudio.LessonDef L : from) {
            if (out.size() == EXAM_QUESTIONS) break;
            List<LessonStudio.Step> pool = questions(L).stream().filter(missed).toList();
            if (pool.isEmpty()) pool = !L.exam.isEmpty() && rnd.nextBoolean() ? L.exam : L.steps.stream().filter(s -> s.quiz != null).toList();
            if (!pool.isEmpty()) out.add(pool.get(rnd.nextInt(pool.size())));
        }
        Collections.shuffle(out, rnd);
        return out;
    }

    /** Everything a lesson can ask: its checks and its exam questions. */
    static List<LessonStudio.Step> questions(LessonStudio.LessonDef L) {
        List<LessonStudio.Step> q = new ArrayList<>(L.steps.stream().filter(s -> s.quiz != null).toList());
        q.addAll(L.exam);
        return q;
    }
}
