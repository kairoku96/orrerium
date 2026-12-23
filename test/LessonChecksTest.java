import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Every check-yourself question in every course says what each wrong answer gets wrong
 * ({@code Step.why}), so a student who misses it learns something more than "not quite".
 */
class LessonChecksTest {

    @Test
    void everyWrongAnswerHasFeedback() {
        int checks = 0;
        for (int c = 0; c < LessonStudio.COURSES.size(); c++) {
            String course = LessonStudio.COURSES.get(c).code();
            for (LessonStudio.LessonDef L : LessonStudio.courseLessons(LessonStudio.buildLessons(null), c)) {
                for (LessonStudio.Step s : L.steps) {
                    LessonStudio.Quiz q = s.quiz;
                    if (q == null) continue;
                    String where = course + " / " + L.title + " / " + s.title;
                    assertNotNull(q.why, where + ": no feedback for its wrong answers");
                    assertEquals(q.options.length, q.why.length, where);
                    for (int k = 0; k < q.options.length; k++) {
                        if (k == q.correct) assertNull(q.why[k], where + ": feedback on the right answer");
                        else assertFalse(q.why[k] == null || q.why[k].isBlank(), where + ": option " + (char) ('A' + k));
                    }
                    checks++;
                }
            }
        }
        assertTrue(checks > 40, "only " + checks + " checks found");
    }

    /** The guided layout's promise: little to read, one thing to try, one key idea, a fair prediction. */
    @Test
    void guidedStepsAreShortAndComplete() {
        int guided = 0;
        for (LessonStudio.LessonDef L : LessonStudio.courseLessons(LessonStudio.buildLessons(null), LessonStudio.courseIndex("AST101"))) {
            for (LessonStudio.Step s : L.steps) {
                if (!s.guided) continue;
                guided++;
                assertTrue(words(s.html) <= 45, s.title + ": lead of " + words(s.html) + " words");
                if (s.reviews != null)
                    assertTrue(L.steps.stream().anyMatch(o -> o.title.equals(s.reviews)), s.title + " reviews a step that isn't there");
                if (s.quiz != null) continue;                       // a check needs no more than its question
                assertNotNull(s.key, s.title + ": no key idea");
                assertNotNull(s.tryIt, s.title + ": nothing to try");
                assertNotNull(s.controls, s.title + ": something to try, but no controls");
                assertTrue(words(s.key) <= 30, s.title + ": key idea of " + words(s.key) + " words");
                assertTrue(words(s.tryIt) <= 25, s.title + ": try-it of " + words(s.tryIt) + " words");
                LessonStudio.Predict p = s.predict;
                assertNotNull(p, s.title + ": no prediction");
                assertTrue(p.correct >= 0 && p.correct < p.options.length, s.title);
                assertTrue(words(p.reveal) <= 35, s.title + ": answer of " + words(p.reveal) + " words");
            }
        }
        assertTrue(guided >= 8, "only " + guided + " guided steps found");
    }

    /** The Moon's phase is named as it looks: "first quarter" is about half lit, not a third. */
    @Test
    void phasesAreNamedAsTheyLook() {
        for (double a = -360; a < 720; a += 0.5) {
            double lit = (1 - Math.cos(Math.toRadians(a))) / 2;
            boolean waxing = ((a % 360) + 360) % 360 < 180;
            String n = MoonLesson.phaseName(a), at = n + " at " + a + "°, " + Math.round(100 * lit) + "% lit";
            switch (n) {
                case "New moon" -> assertTrue(lit < 0.02, at);
                case "Full moon" -> assertTrue(lit > 0.98, at);
                case "First quarter", "Last quarter" -> assertEquals(0.5, lit, 0.1, at);
                case "Waxing crescent", "Waning crescent" -> assertTrue(lit < 0.5, at);
                default -> assertTrue(lit > 0.5, at);
            }
            if (n.startsWith("Waxing") || n.startsWith("First")) assertTrue(waxing, at);
            if (n.startsWith("Waning") || n.startsWith("Last")) assertFalse(waxing, at);
        }
    }

    private static int words(String markup) { return LessonStudio.plainText(markup).strip().split("\\s+").length; }
}
