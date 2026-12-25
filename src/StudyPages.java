import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.*;

/**
 * The Lesson Studio's study pages, shown in its side panel: a lesson's recap, the glossary and the
 * result of a review. A lesson that is running keeps its scene in the view beside them.
 */
final class StudyPages extends JPanel {
    private static final Color CARD = new Color(24, 31, 50), SOFT = new Color(160, 174, 200);

    private final LessonStudio st;
    private final JLabel kicker = new JLabel();
    private final LessonStudio.RichText title = new LessonStudio.RichText(21f);
    private final JButton back = new JButton();
    private final LessonStudio.WidthTracker body = new LessonStudio.WidthTracker();
    private final JScrollPane scroll;
    private final JPanel foot = new JPanel(new GridLayout(1, 0, 10, 0));
    private Runnable onBack = () -> { };

    StudyPages(LessonStudio st) {
        super(new BorderLayout());
        this.st = st;
        setOpaque(false);
        JPanel top = new JPanel();
        top.setOpaque(false);
        top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));
        top.setBorder(new EmptyBorder(12, 16, 8, 16));
        back.setFocusable(false);
        back.setAlignmentX(LEFT_ALIGNMENT);
        back.addActionListener(_ -> onBack.run());
        kicker.setFont(LessonStudio.uiFont(Font.BOLD, 11.5f));
        kicker.setAlignmentX(LEFT_ALIGNMENT);
        kicker.setBorder(new EmptyBorder(14, 0, 4, 10));
        top.add(back);
        top.add(kicker);
        top.add(title);
        add(top, BorderLayout.NORTH);
        body.setOpaque(false);
        body.setLayout(new BoxLayout(body, BoxLayout.Y_AXIS));
        body.setBorder(new EmptyBorder(0, 16, 16, 16));
        scroll = new JScrollPane(body);
        scroll.setBorder(null);
        scroll.setOpaque(false);
        scroll.getViewport().setOpaque(false);
        scroll.getVerticalScrollBar().setUnitIncrement(16);
        add(scroll, BorderLayout.CENTER);
        foot.setOpaque(false);
        foot.setBorder(new EmptyBorder(10, 16, 14, 16));
        add(foot, BorderLayout.SOUTH);
    }

    /** Empties the page and heads it; the caller fills {@link #body} and the buttons, then calls {@link #open}. */
    private void head(String over, Color accent, String name, String backText, Runnable goBack) {
        kicker.setText(over);
        kicker.setForeground(accent);
        title.setMarkup("**" + name + "**");
        back.setText("←  " + backText);
        onBack = goBack;
        body.removeAll();
        foot.removeAll();
    }

    private void open() {
        for (Component c : body.getComponents()) if (c instanceof JComponent j) j.setAlignmentX(LEFT_ALIGNMENT);
        foot.setVisible(foot.getComponentCount() > 0);
        st.showPages();
        revalidate();
        repaint();
        SwingUtilities.invokeLater(() -> scroll.getVerticalScrollBar().setValue(0));
    }

    void scrollTo(double part) {
        JScrollBar b = scroll.getVerticalScrollBar();
        b.setValue((int) (part * (b.getMaximum() - b.getVisibleAmount())));
    }

    private void section(String name, Color c) {
        JLabel l = new JLabel(name);
        l.setFont(LessonStudio.uiFont(Font.BOLD, 12f));
        l.setForeground(c);
        l.setBorder(new EmptyBorder(16, 0, 8, 10));
        body.add(l);
    }

    private static LessonStudio.RichText text(String markup, float size, Color c) {
        LessonStudio.RichText t = new LessonStudio.RichText(size).unbroken();
        t.setBox(null, c, 0);
        t.setMarkup(markup);
        return t;
    }

    private void button(String name, boolean main, Runnable go) {
        JButton b = new JButton(name);
        b.setFont(LessonStudio.uiFont(Font.BOLD, 13f));
        b.setFocusable(false);
        if (main) { b.setBackground(new Color(44, 98, 170)); b.setForeground(Color.WHITE); }
        b.addActionListener(_ -> go.run());
        foot.add(b);
    }

    /** Something at the left with text beside it, as tall as the taller of the two. */
    static JPanel row(JComponent left, int gap, JComponent... right) {
        JPanel p = new JPanel(new BorderLayout(gap, 0)) {
            @Override public Dimension getMaximumSize() { return new Dimension(Integer.MAX_VALUE, getPreferredSize().height); }
        };
        p.setOpaque(false);
        JPanel l = new JPanel(new BorderLayout());
        l.setOpaque(false);
        l.add(left, BorderLayout.NORTH);
        JPanel r = new JPanel();
        r.setOpaque(false);
        r.setLayout(new BoxLayout(r, BoxLayout.Y_AXIS));
        for (JComponent c : right) { c.setAlignmentX(LEFT_ALIGNMENT); r.add(c); }
        p.add(l, BorderLayout.WEST);
        p.add(r, BorderLayout.CENTER);
        p.setAlignmentX(LEFT_ALIGNMENT);
        return p;
    }

    /** A drawn sign (the UI font has no tick or cross), set to line up with text beside it. */
    static JLabel sign(int kind, Color c, int down) {
        JLabel l = new JLabel(new LessonStudio.Glyph(kind, 11));
        l.setForeground(c);
        l.setBorder(new EmptyBorder(down, 2, 0, 0));
        return l;
    }
    private static JLabel mark(Boolean right) {
        return right == null ? sign(LessonStudio.Glyph.DASH, LessonStudio.DIM, 6)
             : right ? sign(LessonStudio.Glyph.TICK, LessonStudio.GREEN, 6) : sign(LessonStudio.Glyph.CROSS, LessonStudio.ORANGE, 6);
    }

    // ---------------------------------------------------------------- recap

    /** What a lesson taught: its key ideas beside pictures of the scenes the student saw, its checks and its words. */
    void recap(LessonStudio.LessonDef L) {
        int at = st.lessonIndex(L);
        boolean running = st.isLessonActive();
        head("LESSON " + (at + 1) + "   ·   RECAP", L.accent, L.title, running ? "Back to the lesson" : "Lessons",
                running ? st::closePages : st::showPicker);

        section("KEY IDEAS", LessonStudio.SUN_C);
        boolean first = true;
        for (int k = 0; k < L.steps.size(); k++) {
            LessonStudio.Step s = L.steps.get(k);
            if (s.key == null) continue;
            if (!first) body.add(Box.createVerticalStrut(18));
            first = false;
            final int step = k;
            JLabel again = LessonStudio.link("<u>See it again</u>", () -> st.openStep(at, step));
            again.setBorder(new EmptyBorder(6, 0, 0, 10));
            LessonStudio.RichText q = text("**" + s.title + "**", 13.5f, SOFT), idea = text(s.key, 15f, LessonStudio.INK);
            BufferedImage seen = st.picture(s);
            if (seen == null) {
                JPanel p = row(sign(LessonStudio.Glyph.RIGHT, LessonStudio.SUN_C, 5), 10, q, gap(3), idea, again);
                body.add(p);
            } else body.add(row(new Picture(seen), 14, q, gap(3), idea, again));
        }

        List<LessonStudio.Step> missed = new ArrayList<>();
        section("YOUR CHECKS", LessonStudio.ORANGE);
        for (LessonStudio.Step s : L.steps) {
            if (s.quiz == null) continue;
            Boolean r = st.firstTry(L, s);
            if (Boolean.FALSE.equals(r)) missed.add(s);
            body.add(row(mark(r), 10, text(name(s) + (r == null ? "  _not answered yet_" : r ? "" : "  _missed on the first try_"),
                    14.5f, LessonStudio.INK)));
            body.add(gap(4));
        }

        Map<StudyGuide.Term, StudyGuide.Place> places = st.wordPlaces();
        List<StudyGuide.Term> words = StudyGuide.TERMS.stream().filter(t -> places.get(t) != null && places.get(t).lesson() == at).toList();
        if (!words.isEmpty()) {
            section("WORDS TO KNOW", LessonStudio.ACCENT);
            for (StudyGuide.Term t : words) {
                body.add(text("{k:" + t.name() + "}  " + t.meaning(), 14.5f, LessonStudio.INK));
                body.add(gap(9));
            }
        }

        if (!missed.isEmpty()) button("Practise what I missed", false, () -> st.startPractice(missed));
        else button("All lessons", false, st::showPicker);
        if (at + 1 < st.lessonCount()) button("Next lesson  →", true, () -> st.openStep(at + 1, 0));
        else button("Exam review  →", true, st::startExam);
        open();
    }

    /** What a question is called here: "Check: a bigger mirror" is "A bigger mirror". */
    private static String name(LessonStudio.Step s) {
        String t = s.title.replaceFirst("^Check: ", "");
        return Character.toUpperCase(t.charAt(0)) + t.substring(1);
    }

    private static JComponent gap(int h) { return (JComponent) Box.createVerticalStrut(h); }

    /** A picture with rounded corners. */
    private static final class Picture extends JComponent {
        static final int W = 132, H = 88;
        private final BufferedImage img;
        Picture(BufferedImage img) {
            this.img = img;
            setPreferredSize(new Dimension(W, H + 4));
        }
        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            Shape r = new java.awt.geom.RoundRectangle2D.Double(0.5, 4.5, W - 1, H - 1, 12, 12);
            g.setPaint(new TexturePaint(img, new Rectangle(0, 4, W, H)));      // (a clip would leave jagged corners)
            g.fill(r);
            g.setColor(LessonStudio.PANEL_EDGE);
            g.draw(r);
            g.dispose();
        }
    }

    /** The middle of a view, for {@link Picture}, at twice its size so it stays sharp on a scaled screen. */
    static BufferedImage thumbnail(BufferedImage view) {
        double aspect = Picture.W / (double) Picture.H;
        int h = (int) Math.round(Math.min(0.72 * view.getHeight(), 0.85 * view.getWidth() / aspect)), w = (int) Math.round(h * aspect);
        int x = (view.getWidth() - w) / 2, y = (view.getHeight() - h) / 2;
        BufferedImage from = view.getSubimage(x, y, w, h);
        // Halving steps keep thin lines and small dots, which one big reduction would drop.
        while (from.getWidth() > 4 * Picture.W) from = scaled(from, from.getWidth() / 2, from.getHeight() / 2);
        return scaled(from, 2 * Picture.W, 2 * Picture.H);
    }
    private static BufferedImage scaled(BufferedImage a, int w, int h) {
        BufferedImage b = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = b.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(a, 0, 0, w, h, null);
        g.dispose();
        return b;
    }

    // ---------------------------------------------------------------- glossary

    private final JPanel wordList = new JPanel();
    private JTextField find;
    void search(String part) { find.setText(part); }

    void glossary() {
        head(st.courseCode() + "   ·   GLOSSARY", LessonStudio.ACCENT, "Words to know", "Lessons", st::showPicker);
        find = new JTextField();
        find.putClientProperty("JTextField.placeholderText", "Find a word");
        find.putClientProperty("JTextField.showClearButton", true);
        find.setFont(LessonStudio.uiFont(Font.PLAIN, 14f));
        find.setMaximumSize(new Dimension(Integer.MAX_VALUE, 34));
        find.setPreferredSize(new Dimension(120, 34));
        find.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            public void insertUpdate(javax.swing.event.DocumentEvent e) { listWords(find.getText()); }
            public void removeUpdate(javax.swing.event.DocumentEvent e) { listWords(find.getText()); }
            public void changedUpdate(javax.swing.event.DocumentEvent e) { }
        });
        body.add(gap(4));
        body.add(find);
        body.add(gap(14));
        wordList.setOpaque(false);
        wordList.setLayout(new BoxLayout(wordList, BoxLayout.Y_AXIS));
        body.add(wordList);
        listWords("");
        open();
    }

    /** The words that have {@code part} in them, or in their meaning (after those that have it in them). */
    static List<StudyGuide.Term> find(String part) {
        String p = part.strip().toLowerCase(Locale.ENGLISH);
        List<StudyGuide.Term> out = new ArrayList<>(StudyGuide.TERMS.stream()
                .filter(t -> t.forms().stream().anyMatch(f -> f.toLowerCase(Locale.ENGLISH).contains(p))).toList());
        for (StudyGuide.Term t : StudyGuide.TERMS) if (!out.contains(t) && t.meaning().toLowerCase(Locale.ENGLISH).contains(p)) out.add(t);
        return out;
    }

    private void listWords(String part) {
        wordList.removeAll();
        Map<StudyGuide.Term, StudyGuide.Place> places = st.wordPlaces();
        List<StudyGuide.Term> found = find(part);
        for (StudyGuide.Term t : found) {
            wordList.add(text("{k:" + t.name() + "}", 15.5f, LessonStudio.INK));
            wordList.add(gap(2));
            wordList.add(text(t.meaning(), 14.5f, LessonStudio.INK));
            StudyGuide.Place p = places.get(t);
            if (p != null) {
                JLabel see = LessonStudio.link("<u>See it in lesson " + (p.lesson() + 1) + ": " + st.lessonTitle(p.lesson()) + "</u>",
                        () -> st.openStep(p.lesson(), p.step()));
                see.setBorder(new EmptyBorder(4, 0, 0, 10));
                wordList.add(see);
            }
            wordList.add(gap(16));
        }
        if (found.isEmpty()) wordList.add(text("No word like that in this course.", 14.5f, SOFT));
        for (Component c : wordList.getComponents()) ((JComponent) c).setAlignmentX(LEFT_ALIGNMENT);
        wordList.revalidate();
        wordList.repaint();
    }

    // ---------------------------------------------------------------- the result of a review

    void result(String name, List<LessonStudio.Step> asked, boolean exam) {
        int right = 0, answered = 0;
        List<LessonStudio.Step> missed = new ArrayList<>();
        for (LessonStudio.Step s : asked) {
            if (s.quiz.firstTry == null) continue;
            answered++;
            if (s.quiz.firstTry) right++; else missed.add(s);
        }
        head(name.toUpperCase(Locale.ENGLISH) + "   ·   RESULT", LessonStudio.VIOLET,
                right + " of " + asked.size() + " right first time", "Back to the questions", st::closePages);
        String say = answered < asked.size() ? (asked.size() - answered) + (asked.size() - answered == 1 ? " question isn't" : " questions aren't") + " answered yet."
                : missed.isEmpty() ? "Every one of them. Well done!"
                : "Look again at the ideas behind the ones you missed, then practise them.";
        body.add(text(say, 15f, LessonStudio.INK));
        section("YOUR ANSWERS", LessonStudio.ORANGE);
        for (LessonStudio.Step s : asked) {
            LessonStudio.LessonDef L = st.home(s);
            int at = st.lessonIndex(L), k = st.taughtIn(L, s);
            List<JComponent> t = new ArrayList<>();
            t.add(text("**" + name(s) + "**", 14.5f, LessonStudio.INK));
            t.add(text("Lesson " + (at + 1) + ": " + L.title, 13f, SOFT));
            if (!Boolean.TRUE.equals(s.quiz.firstTry) && k >= 0) {
                JLabel go = LessonStudio.link("<u>Go over it: " + L.steps.get(k).title + "</u>", () -> st.openStep(at, k));
                go.setBorder(new EmptyBorder(4, 0, 6, 10));
                t.add(go);
            }
            body.add(row(mark(s.quiz.firstTry), 10, t.toArray(new JComponent[0])));
            body.add(gap(12));
        }
        if (!missed.isEmpty()) button("Practise what I missed", !exam, () -> st.startPractice(missed));
        else button("All lessons", !exam, st::showPicker);
        if (exam) button("New exam review", true, st::startExam);
        open();
    }

    // ---------------------------------------------------------------- a word's meaning, beside the word

    /** Shows what a word means in a small card under it. */
    static void meaning(StudyGuide.Term t, JComponent at, int x, int y) {
        JPopupMenu m = new JPopupMenu();
        m.setBackground(CARD);
        m.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(new Color(84, 128, 176)), new EmptyBorder(10, 12, 10, 12)));
        LessonStudio.RichText r = text("{k:" + t.name() + "}\n\n" + t.meaning(), 14.5f, LessonStudio.INK);
        r.setSize(290, 10);
        int h = r.getPreferredSize().height;                    // as wrapped to that width
        m.setLayout(new BorderLayout());
        m.add(r);
        Insets in = m.getInsets();
        m.setPopupSize(290 + in.left + in.right, h + in.top + in.bottom);
        m.show(at, x, y);
    }
}
