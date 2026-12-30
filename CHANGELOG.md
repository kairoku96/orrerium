# Changelog

What changed in each version of Orrerium, in words for the people who use it. The newest is first.
New lines go under **Unreleased**; `publish.ps1` turns that section into the next version. The same
text becomes the GitHub release notes and the app's *What's new* window.

## [Unreleased]

### New
- Choose the graphics quality: Automatic, Low, Medium or High, in View > Graphics quality. Automatic draws moving views more coarsely only if your computer can't keep up, and a view at rest is always sharp.
- One Settings window (Simulation > Settings, or Ctrl+comma) for graphics, the view, text size and updates, with a button to restore the defaults.
- Full screen (View menu, or F11) hides everything but the picture. Press F11 again to come back.
- Save a picture of any view (View menu, or F12): it is drawn in full detail and goes in an Orrerium folder in your Pictures.
- Show the frame rate in the corner of the view, from the View menu, to see how smoothly your computer runs.
- New AST101 lesson, Inside a Star: send a probe to the centre of the Sun, squeeze it to see what holds it up, follow its energy on the long way out, and cut open a red dwarf and a massive star to watch their gas churn. Everything is in 3D, so you can turn it and zoom in.
- New AST101 lesson, Inside the Planets: compare the planets' densities, watch iron sink through a melted world, send earthquake waves through the Earth, and cut eight worlds open. Everything is in 3D, so you can turn it and zoom in.

### Improved
- The 3-D view's stars, Milky Way and orbit lines are drawn faster, which makes it much smoother on slower computers.
- AST101 and AST221 lessons open faster, most of all the first one, and moving between steps is smoother, especially on sharp screens such as a MacBook's.
- Stand on the Moon opens in about half the time: the shadows start out rough and sharpen shortly after.
- Looking around in Sky from Earth is faster again, most of all at night, with the clock running, on slower computers.
- Scenes with the Sun glaring past the edge of a planet or moon, such as the Earthrise film, stutter less on slower computers.
- Cinema is much smoother in a maximised window, where every frame used to be drawn twice, and when the Sun shines into the picture.
- Updates are much quicker, on Mac and Windows: the app downloads only the files that changed, usually a few MB instead of 130. It looks for a new version every time you open it, and Check for updates answers at once and shows how far the download is.

### Fixed
- Saturn's rings, and their shadow on the planet, are smooth: thin gaps are unbroken lines instead of rows of dots.
- The horizon in Sky from Earth is a smooth line by day, not a row of steps.
- Sky from Earth no longer pauses the first time a planet comes close enough to show its disc.

## [1.2.0] - 2026-12-28

### New
- Orrerium keeps itself up to date: it downloads new versions in the background and installs them when you restart or quit. Turn this off in Help > Update automatically.
- Help > What's new lists the changes in each version.
- AST101 lessons are rewritten for first-year students: each step asks a question, lets you predict the answer, then plays it out in the scene. Atoms and telescope pictures have a plain background, so they don't look like they are out in space. Stars look like the Sun does, each glowing in its own colour.
- AST101 study tools: goals for each lesson, a recap with pictures, a glossary you can click from the steps, practice on missed questions and a ten-question exam review.
- Tonight's sky (Simulation menu): choose your place to see which planets are up tonight, when and where to look, the Moon, and the meteor showers and eclipses coming your way. Show me opens each one in Sky from Earth.
- Four new AST101 lessons: Tides, How the Solar System Formed, Saturn's Rings, and Comets and Shooting Stars.
- Sky from Earth shows the Milky Way as measured by the Gaia spacecraft, with many more faint stars.
- Stand on the Moon (View menu, or J): walk around the Apollo 17 landing site under the real sky, watch the Earth, jump to the landing, sunrise, the lunar night or the next eclipse, when Earth covers the Sun and its ring of sunsets turns the ground red, and set the camera's exposure.
- Scroll out past the planets and keep going: the view carries on among the stars, each at its measured distance, up to 1,000 light-years from the Sun, and scrolls back in the same way. To steer the camera yourself, choose View > Fly through space (F). The constellations come apart, nearby stars brighten and the Sun becomes an ordinary star.
- Fly up to other stars (scroll out or fly, then press G to choose one or find it by name): each is a disc of its real size (measured, or worked out from its light) and colour, from white dwarfs as small as Earth to red supergiants.
- Visit planets around other stars: Proxima Centauri's, the seven of TRAPPIST-1 and more than 2,800 others go round on their measured orbits. No one has seen their surfaces, so they are drawn plain.

### Improved
- Simpler menus: the transfer planner is gone, and the orbit overlays and the Sun's wobble are hidden until you turn on View > Show advanced tools.
- Sky from Earth gets its daylight, twilight and moonlight from a physical model of the air.
- The 3-D view runs at your display's refresh rate, and visiting a planet for the first time no longer freezes the picture.
- The 3-D view's panel shows how far the camera is from the planet, moon or Sun it is at, in km, AU or light-years, instead of a zoom factor.
- Help > Controls scrolls, so the whole list fits on small screens.
- Smoother shading, without bands, at the edge of night and in haze.
- Cinema, turning the 3-D view and flying among the stars run faster, and looking around in Sky from Earth is about twice as fast.
- Scrolling in on Earth now simply brings you closer, as with any other planet; it no longer switches to a street map. The globe that shows a solar eclipse's path is still there.

### Fixed
- The camera can no longer scroll into the Sun, or end up inside a planet or moon when you scroll or turn the view.
- After the computer sleeps and wakes, the 3-D view and Stand on the Moon go on using the graphics card. Before, the 3-D view could stay slow, even after a restart, and the Moon could show only an error.

## [1.1.0] - 2026-12-15

### New
- Cinema: play scripted shots live, tour coming events, and record your own shots with F7 and F8.
- Planets have physical atmospheres, and the Sun has a realistic glare.
- Close-up maps of the Moon for the Apollo 8 Earthrise.

### Improved
- The 3-D view is drawn on the graphics card, 3-5 times faster and sharper.
- Zooming flies the camera with true perspective, and the controls glide.
- The app starts faster.

## [1.0.1] - 2026-10-27

- The first packaged version for Windows and macOS.
