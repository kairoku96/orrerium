# Lesson Plan: AST101 in the Lesson Studio

Source: AST101 *Exploring the Solar System* (UTM, Dr. Lea Hirsch), slides for Days 1–33 and the final
review. AST101 is the non-specialist course, so its lessons leave out what the course doesn't teach
(radians, solid angle, RA/Dec and sidereal time, magnitudes, parsecs, intensity integrals, interferometry).

All twenty-one lessons use the guided layout described below, with steps written for this course. Ten of the
lessons are shared with AST221 and eleven are AST101's own (Moon phases, retrograde Mars, light travel time,
tides, the inside of a star, how the Solar System formed, the insides of planets, Jupiter's moons, Saturn's rings, Kirkwood gaps, comets). In a shared lesson each course sees its own steps: AST101's come from the
class's `guided(...)` method (`OrbitGuide` and `LightGuide` for the two lessons inside `LessonStudio.java`),
and are added with `LessonKit.ast101(...)`, which marks them guided and `.only("AST101")`. The bundle is
defined in `LessonStudio.COURSES`, where the `GUIDED` filter keeps exactly those steps.

Two step options help a first-time reader: `.watch(point)` pulses rings on the thing a step's hint names
as the step opens, and `.reviews("step title")` puts a "Reviews step N … go back" link under a check.

## The bundle, in course order

| # | Lesson (AST101 title) | Slide days | Steps |
| - | --- | --- | --- |
| 1 | How Big Does It Look? | 3 (angles; the Sun and Moon) | How can the Moon hide the whole Sun? · Why do some eclipses leave a ring? · How big does Jupiter look to your eye? · Check: the Moon's angular size |
| 2 | How Far Is Light? (new) | 3–4 (scale, light travel time) | How long does sunlight take to reach us? · How empty is the Solar System? · Check: if the Sun went dark · Check: talking to a spacecraft at Neptune |
| 3 | Reading the Sky | 5 (the local sky) | How do you tell a friend where to look? · Why does the pole star show your latitude? · Check: reading altitude and azimuth · Check: the pole star in Reykjavík |
| 4 | Moon Phases and Eclipses (new) | 7 (phases, synchronous rotation, eclipses) | Why does the Moon change shape? · Why does the dark part of the Moon glow? · Why do we always see the same face? · Why isn't there an eclipse every month? · What happens when the Moon enters Earth's shadow? · Check: a first-quarter Moon · Check: what makes a crescent? · Check: eclipses and phases |
| 5 | Orbits That Stretch | 6 (seasons), 9–11 (Kepler, energy) | What shape is an orbit? · How do you describe a stretched orbit? · How close does Mercury get to the Sun? · Where does a planet move fastest? · Do all orbits look the same? · Check: where is it fastest? · Check: a new comet · Check: distance and the seasons |
| 6 | Mars Goes Backwards (new) | 9 (retrograde motion, phases of Venus, geocentric vs heliocentric) | What path does Mars take across the stars? · Why does Mars seem to back up? · What does Venus look like in a telescope? · Check: when Mars goes backward · Check: a small, nearly full Venus |
| 7 | **Stellar Parallax** | 9 (Tycho's search for parallax) | How does a nearby star shift? · Do farther stars shift more or less? · Check: a star twice as far · Check: why Tycho saw no shift |
| 8 | Weighing the Solar System | 10 (Newton's version of Kepler III) | How long is a year on Jupiter? · What keeps Earth in its orbit? · How can you weigh Jupiter? · What do Pluto and its moon go around? · What if the Sun were heavier? · Check: a planet four times as far · Check: a heavier host star |
| 9 | Tides (new) | 12 (tides, tidal locking, spring and neap tides) | How many high tides are there in a day? · When are the tides biggest? · What slowed the Moon's spin? · Check: the next high tide · Check: a half Moon |
| 10 | **Luminosity & Flux** | 22 (light spreads out with distance) | How much power does the Sun give off? · Does a bigger bubble catch more light? · Why is sunlight weaker farther out? · Check: moving Earth out · Check: what changes? |
| 11 | Hot Bodies Glow | 13 (thermal light), 22 (planet temperatures, albedo), 32 (habitable zone) | What does a star's colour tell you? · How much brighter is a hotter star? · Which planet is the hottest? · Does Mars get warmer when it is closer? · Where could another Earth be? · Check: a red star and a blue star · Check: hotter than Mercury |
| 12 | **Spectral Lines** | 14 (atoms and spectra) | How does an atom take light away? · How do we know what stars are made of? · Which stars show hydrogen best? · Check: why only certain colours? · Check: a fingerprint · Check: the strongest hydrogen lines |
| 13 | Inside a Star (new) | beyond the slides (what makes the light of lessons 10–12) | What is inside the Sun? · What stops the Sun from collapsing? · How does the Sun's energy get out? · Are all stars built like the Sun? · Check: is the Sun on fire? · Check: if the core cooled |
| 14 | Telescope Power | 15 (collecting area, resolution), 17 (seeing, AO) | Why do we build such big telescopes? · How do telescopes see fine detail? · Why put telescopes on mountains and in space? · Check: a bigger mirror · Check: the sharpest view |
| 15 | How the Solar System Formed (new) | 18 (patterns, nebular theory, frost line) | What pattern do the planets follow? · Why is the Solar System flat? · Why are the rocky planets close to the Sun? · Check: the Sun turns too · Check: a brighter star |
| 16 | Inside the Planets (new) | 20–23, 25–27 (planet interiors) | How can we tell what a planet is made of? · Why is the iron in the middle? · How do we see inside the Earth? · What if you cut a planet open? · Check: a strange moon · Check: a quake on a small world |
| 17 | Jupiter's Moons in Step (new) | 25–27 (the Io–Europa–Ganymede resonance) | Which moon goes around fastest? · What rhythm do the moons keep? · Check: Ganymede's trip · Check: the fastest moon |
| 18 | Saturn's Rings (new) | 25–27 (rings, shepherd moons) | Are Saturn's rings solid? · What keeps the big gap open? · Check: a race in the rings · Check: a gap in another ring |
| 19 | Gaps in the Asteroid Belt (new) | 28 (asteroid belt, Kirkwood gaps) | Is the asteroid belt evenly filled? · What made the gaps? · Check: in step with Jupiter · Check: an empty orbit |
| 20 | Comets and Shooting Stars (new) | 28–29 (comets and their tails, meteor showers) | When does a comet grow a tail? · Which way does the tail point? · Where do shooting stars come from? · Check: leaving the Sun · Check: thirty-three years |
| 21 | The Sun Wobbles Too | 11 (centre of mass), 30–31 (exoplanet detection) | Does the Sun stay still? · How can we find a planet we can't see? · What if a planet crosses its star? · Check: which star is heavier? · Check: a star that blinks |

Seasons, planet temperatures, Mars's distance and the habitable zone are in AST101's slides, so this bundle
covers them. AST221 hides its own versions as beyond its slides.

## Where the interior lessons come from

*Inside a Star* and *Inside the Planets* follow the order that OpenStax *Astronomy 2e* (§7.2, 8.1, 11.2, 15.1, 16.2–16.4)
and NASA's education pages use: what it is made of, then its layers, then what holds it up or sorts it, then how we know.
Their wrong answers are ones students really give: a solid or burning Sun, gravity with nothing against it, a liquid
mantle, giants made of gas all the way down. The Sun's profile runs through NASA's figures, and `InteriorLessonsTest`
checks that it weighs one Sun and is held up by its own pressure. `Quake.java` traces the earthquake waves through the
standard model of the Earth (PREM), so their times and shadows are worked out, not drawn in.

## The guided layout

Every AST101 lesson uses a layout made for first-year students (`Step.guided()` in `LessonStudio.java`).
A step's title is a question, and its panel holds, in order:

1. a lead of one to three sentences,
2. **Predict first** (`predict`): a guess before the answer, which then plays as a demonstration in the scene,
3. **Try it** (`tryIt`): one thing to do, in the same card as its controls,
4. **Key idea** (`key`): one or two sentences to remember, shown once a prediction is made (or on request),
5. **Tell me more** (`more`) and **Show the maths** (`maths`), folded away.

Its scenes link two views of the same moment, such as the Moon's place in its orbit and its face seen from
Earth. `Step.enlarge("Earth", ...)` draws a planet and its moons too big to be seen at true distances; only the
discs grow, and the scene must say so (`hud.note`). `Step.symbols(px)` does the same for planets drawn as
symbols, and `hud.stage(...)` puts a drawing that is the main picture in the middle of the view. A `Globe` is a solid star or planet
with a slice cut out of it, ray-traced in the 3-D scene (see `CutLesson`). Scenes write
their own names at 14 px, so the simulation's small ones are off. Readouts show "?" for anything that would
give the answer away while `predict.open()`, and `LessonChecksTest` keeps the texts short. `was("old title")` keeps the progress of a renamed step.

## Study tools

The words are in `StudyGuide.java`, the pages in `StudyPages.java`; `LessonStudio.java` runs them. AST221 has none
of this.

- **Goals** (`StudyGuide.goals`): two or three things a student can do after a lesson, on its tile in the list.
- **Recap**: opens after a lesson's last step, or from its tile. It is made from the steps themselves (`key`, the
  checks and the glossary), so there is nothing extra to write. The pictures are taken as the student leaves each
  step and last until the app closes.
- **Glossary** (`StudyGuide.TERMS`): meanings of 25 words or fewer. Every word a guided step marks with `{k:...}` must
  be there. "See it in lesson N" goes to the first step that marks the word or sets it in bold, else the first that
  uses it. A word can be clicked where a step marks it, and at its first use in any later step; `everyday(...)` words
  (focus, seeing) only where they are marked. Questions have no clickable words, so a meaning can't give one away.
- **Practise what I missed**: the questions whose first pick was wrong, on their own scenes. Getting one right first
  time takes it off the list.
- **Exam review**: ten questions from ten lessons, always including the lessons with a missed question. Each lesson
  has one question that is asked only here, written with
  `someStep.exam(title, lead, setUp, show).quiz(...).why(...)`. It uses that step's scene with the answer still
  hidden, and `show` plays once it is solved. It should use the step's idea in a new situation, not repeat its
  prediction or check.

`StudyGuideTest` checks all of this. When you add a step or a lesson, give it goals, glossary words and an exam question.

## AST101 topics with no lesson yet

These are mostly about planets (Days 20–29).

| Slide days | Topic | Fit |
| --- | --- | --- |
| 20–23 | Geology, atmospheres, greenhouse effect, Venus vs Earth | Weak to partial: mostly surface and atmosphere science |
| 25–27 | Giant planets: weather and storms | Weak: mostly atmosphere science |
| 28–29 | Pluto and the dwarf planets | Partial: Pluto and Charon are already in lesson 8 |
| 32–33 | Transit spectroscopy, exoplanet demographics, the Drake equation | Weak: charts, not 3-D scenes |
