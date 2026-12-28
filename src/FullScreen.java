import javax.swing.*;
import java.awt.*;

/** Full screen for the main window: its border and title go, and it covers the display it is on. */
final class FullScreen {
    private final JFrame frame;
    private Rectangle bounds;
    private int state;
    private boolean on;

    FullScreen(JFrame frame) { this.frame = frame; }

    boolean on() { return on; }

    /** The border can only change while the window is closed, so it closes and opens again at once. */
    void set(boolean full) {
        if (full == on) return;
        Rectangle screen = frame.getGraphicsConfiguration().getBounds();
        Component focus = frame.getFocusOwner();
        if (full) { state = frame.getExtendedState(); bounds = frame.getBounds(); on = true; }
        frame.dispose();
        frame.setUndecorated(full);
        if (full) {
            frame.setExtendedState(Frame.NORMAL);
            frame.setBounds(screen);
        } else {
            frame.setBounds(bounds);
            frame.setExtendedState(state);
        }
        frame.setVisible(true);
        if (!full) on = false;
        if (focus != null) focus.requestFocusInWindow();
    }
}
