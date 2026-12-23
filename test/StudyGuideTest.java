import org.junit.jupiter.api.Test;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/** AST101's study tools: the goals, the glossary and the exam review fit the lessons they are drawn from. */
class StudyGuideTest {
    private static List<LessonStudio.LessonDef> course(String code) {
        return LessonStudio.courseLessons(LessonStudio.buildLessons(null), LessonStudio.courseIndex(code));
    }
    private static int words(String markup) { return LessonStudio.plainText(markup).strip().split("\\s+").length; }

    @Test
    void everyLessonSaysWhatYouWillBeAbleToDo() {
        for (LessonStudio.LessonDef L : course("AST101")) {
            assertTrue(L.goals.size() >= 2 && L.goals.size() <= 3, L.title + ": " + L.goals.size() + " goals");
            for (String g : L.goals) assertTrue(words(g) <= 11, g);
        }
        for (LessonStudio.LessonDef L : course("AST221")) {
            assertTrue(L.goals.isEmpty(), L.title);
            assertTrue(L.exam.isEmpty(), L.title);
        }
    }

    /** Every word a lesson marks is in the glossary, and every word in the glossary is explained in a lesson. */
    @Test
    void theGlossaryMatchesTheLessons() {
        List<LessonStudio.LessonDef> lessons = course("AST101");
        Pattern mark = Pattern.compile("\\{k:([^}]*)}");
        for (LessonStudio.LessonDef L : lessons) for (LessonStudio.Step s : L.steps)
            for (String t : new String[]{s.html, s.key, s.tryIt, s.more, s.maths, s.predict == null ? null : s.predict.reveal}) {
                if (t == null) continue;
                for (Matcher m = mark.matcher(t.replaceAll("\\s+", " ")); m.find(); )
                    assertNotNull(StudyGuide.marked(m.group(1)), "\"" + m.group(1) + "\" in \"" + s.title + "\" isn't in the glossary");
            }
        Map<StudyGuide.Term, StudyGuide.Place> places = StudyGuide.places(lessons);
        Set<String> forms = new HashSet<>();
        String before = "";
        for (StudyGuide.Term t : StudyGuide.TERMS) {
            assertTrue(places.containsKey(t), t.name() + " is in no lesson");
            assertTrue(words(t.meaning()) <= 25, t.name() + ": " + words(t.meaning()) + " words");
            assertTrue(before.compareToIgnoreCase(t.name()) < 0, t.name() + " is out of order");
            before = t.name();
            for (String f : t.forms()) assertTrue(forms.add(f.toLowerCase(Locale.ENGLISH)), f + " is there twice");
        }
        assertEquals("What happens when the Moon enters Earth's shadow?", titleAt(lessons, places.get(StudyGuide.marked("lunar eclipse"))));
        assertEquals("Why does the Moon change shape?", titleAt(lessons, places.get(StudyGuide.marked("full moon"))));
    }
    private static String titleAt(List<LessonStudio.LessonDef> lessons, StudyGuide.Place p) { return lessons.get(p.lesson()).steps.get(p.step()).title; }

    /** Splitting a text to pick out its words loses nothing, picks each once, and only words already explained. */
    @Test
    void wordsArePickedOutOnceTheyAreExplained() {
        Map<StudyGuide.Term, StudyGuide.Place> places = StudyGuide.places(course("AST101"));
        StudyGuide.Term eclipse = StudyGuide.marked("total solar eclipse"), parallax = StudyGuide.marked("parallax");
        String text = "A total solar eclipse, then another total solar eclipse. No parallax yet.";
        for (int lesson : new int[]{0, 14}) {
            List<StudyGuide.Reader.Part> parts = new StudyGuide.Reader(places, lesson, 0).split(text, false, new HashSet<>());
            StringBuilder all = new StringBuilder();
            List<StudyGuide.Term> found = new ArrayList<>();
            for (StudyGuide.Reader.Part p : parts) { all.append(p.text()); if (p.term() != null) found.add(p.term()); }
            assertEquals(text, all.toString());
            assertEquals(lesson == 0 ? List.of(eclipse) : List.of(eclipse, parallax), found);
        }
    }

    @Test
    void examQuestionsAreCompleteAndNew() {
        for (LessonStudio.LessonDef L : course("AST101")) {
            assertEquals(1, L.exam.size(), L.title);
            LessonStudio.Step s = L.exam.get(0);
            LessonStudio.Quiz q = s.quiz;
            assertNotNull(q, s.title);
            assertNotNull(q.why, s.title + ": no feedback");
            assertTrue(s.guided, s.title);
            assertTrue(L.steps.contains(s.base), s.title + " is about no step of its lesson");
            assertFalse(L.steps.contains(s), s.title + " is a step of its lesson too");
            assertTrue(words(s.html) <= 45, s.title + ": lead of " + words(s.html) + " words");
            assertTrue(words(q.explain) <= 45, s.title + ": explanation of " + words(q.explain) + " words");
            for (LessonStudio.Step o : L.steps) {
                assertNotEquals(o.title, s.title);
                if (o.quiz != null) assertNotEquals(o.quiz.question, q.question);
                if (o.predict != null) assertNotEquals(o.predict.question, q.question);
            }
        }
    }

    /** A review asks ten questions from ten lessons, and always those from lessons where the student missed one. */
    @Test
    void aReviewMixesTheCourseAndBringsBackWhatWasMissed() {
        List<LessonStudio.LessonDef> lessons = course("AST101");
        Set<LessonStudio.Step> missed = new HashSet<>();
        for (int l : new int[]{1, 6, 9, 13}) missed.add(lessons.get(l).steps.getLast());
        missed.add(lessons.get(3).exam.getFirst());
        Set<LessonStudio.Step> asked = new HashSet<>();
        for (int seed = 0; seed < 300; seed++) {
            List<LessonStudio.Step> qs = StudyGuide.examQuestions(lessons, missed::contains, new Random(seed));
            assertEquals(StudyGuide.EXAM_QUESTIONS, qs.size());
            assertTrue(qs.containsAll(missed), "seed " + seed);
            Set<LessonStudio.LessonDef> from = new HashSet<>();
            for (LessonStudio.Step s : qs) {
                assertNotNull(s.quiz);
                for (LessonStudio.LessonDef L : lessons) if (StudyGuide.questions(L).contains(s)) assertTrue(from.add(L), L.title + " twice");
            }
            assertEquals(StudyGuide.EXAM_QUESTIONS, from.size());
            asked.addAll(StudyGuide.examQuestions(lessons, _ -> false, new Random(seed)));
        }
        for (LessonStudio.LessonDef L : lessons) for (LessonStudio.Step s : StudyGuide.questions(L)) assertTrue(asked.contains(s), s.title + " never comes up");
    }

    @Test
    void theGlossarySearchLooksInWordsThenMeanings() {
        List<String> found = StudyPages.find(" Eclipse").stream().map(StudyGuide.Term::name).toList();
        assertTrue(found.containsAll(List.of("annular eclipse", "eclipse season", "lunar eclipse", "solar eclipse")), found.toString());
        assertEquals("perihelion", StudyPages.find("perih").getFirst().name());
        assertTrue(StudyPages.find("qqq").isEmpty());
        assertEquals(StudyGuide.TERMS.size(), StudyPages.find("").size());
    }
}
