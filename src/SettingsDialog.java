import javax.swing.*;
import java.awt.*;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The settings people change most, in one window. Each takes effect at once, so there is nothing to
 * confirm; the same settings are in the menus, and the window follows them when they change there.
 */
final class SettingsDialog extends JDialog {
    /** An on/off setting. */
    record Switch(String text, String about, BooleanSupplier get, Consumer<Boolean> set) { }
    /** A setting with a few named values, each with a line that explains it. */
    record Choice<T>(String text, List<T> values, java.util.function.Function<T, String> name,
                     java.util.function.Function<T, String> about, Supplier<T> get, Consumer<T> set) { }

    private static final int TEXT_W = 400;
    private final List<Runnable> refresh = new ArrayList<>();
    private final JPanel page = new JPanel();

    SettingsDialog(JFrame owner, Runnable restoreDefaults) {
        super(owner, "Settings", false);
        page.setLayout(new BoxLayout(page, BoxLayout.Y_AXIS));
        page.setBorder(BorderFactory.createEmptyBorder(6, 22, 14, 22));
        JScrollPane scroll = new JScrollPane(page, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.getVerticalScrollBar().setUnitIncrement(18);
        JButton defaults = new JButton("Restore defaults"), close = new JButton("Done");
        defaults.addActionListener(_ -> { restoreDefaults.run(); refresh(); });
        close.addActionListener(_ -> setVisible(false));
        JPanel foot = new JPanel(new BorderLayout());
        foot.setBorder(BorderFactory.createEmptyBorder(10, 22, 14, 22));
        foot.add(defaults, BorderLayout.WEST);
        foot.add(close, BorderLayout.EAST);
        add(scroll, BorderLayout.CENTER);
        add(foot, BorderLayout.SOUTH);
        getRootPane().setDefaultButton(close);
        getRootPane().registerKeyboardAction(_ -> setVisible(false), KeyStroke.getKeyStroke("ESCAPE"), JComponent.WHEN_IN_FOCUSED_WINDOW);
        addWindowFocusListener(new java.awt.event.WindowAdapter() {
            @Override public void windowGainedFocus(java.awt.event.WindowEvent e) { refresh(); }
        });
    }

    void section(String title) {
        JLabel l = new JLabel(title);
        l.setFont(LessonStudio.uiFont(Font.BOLD, 16f));
        l.setBorder(BorderFactory.createEmptyBorder(14, 0, 8, 0));
        put(l);
    }

    void add(Switch s) {
        JCheckBox box = new JCheckBox(s.text(), s.get().getAsBoolean());
        box.addActionListener(_ -> { s.set().accept(box.isSelected()); refresh(); });
        refresh.add(() -> box.setSelected(s.get().getAsBoolean()));
        put(box);
        if (s.about() != null) put(about(s.about(), 24));
    }

    <T> void add(Choice<T> c) {
        put(new JLabel(c.text()));
        JPanel row = new JPanel(new GridLayout(1, 0, 6, 0));
        row.setBorder(BorderFactory.createEmptyBorder(6, 0, 4, 0));
        ButtonGroup group = new ButtonGroup();
        List<JToggleButton> buttons = new ArrayList<>();
        JLabel about = about("", 0);
        Runnable show = () -> {
            T now = c.get().get();
            for (int i = 0; i < buttons.size(); i++) buttons.get(i).setSelected(c.values().get(i).equals(now));
            about.setText(wrapped(c.about().apply(now)));
        };
        for (T v : c.values()) {
            JToggleButton b = new JToggleButton(c.name().apply(v));
            b.addActionListener(_ -> { c.set().accept(v); refresh(); });
            group.add(b);
            buttons.add(b);
            row.add(b);
        }
        put(row);
        // Room for the longest explanation, so the window doesn't move as the choice changes.
        int tall = 0;
        for (T v : c.values()) { about.setText(wrapped(c.about().apply(v))); tall = Math.max(tall, about.getPreferredSize().height); }
        about.setPreferredSize(new Dimension(TEXT_W + 40, tall));
        put(about);
        show.run();
        refresh.add(show);
    }

    void refresh() { refresh.forEach(Runnable::run); }

    /** Open it over the window, no taller than the screen. */
    void open() {
        refresh();
        if (!isVisible()) {
            pack();
            Rectangle screen = getOwner().getGraphicsConfiguration().getBounds();
            setSize(getWidth() + 16, Math.min(getHeight(), (int) (0.85 * screen.height)));
            setLocationRelativeTo(getOwner());
        }
        setVisible(true);
        toFront();
    }

    private void put(JComponent c) { c.setAlignmentX(LEFT_ALIGNMENT); page.add(c); }

    private static String wrapped(String text) { return "<html><div style='width:" + TEXT_W * 3 / 4 + "px'>" + text + "</div></html>"; }

    private static JLabel about(String text, int indent) {
        JLabel l = new JLabel(wrapped(text));
        l.setForeground(LessonStudio.DIM);
        l.setVerticalAlignment(SwingConstants.TOP);
        l.setBorder(BorderFactory.createEmptyBorder(0, indent, 8, 0));
        return l;
    }
}
