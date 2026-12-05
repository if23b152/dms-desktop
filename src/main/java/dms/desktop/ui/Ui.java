package dms.desktop.ui;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JOptionPane;
import javax.swing.SwingWorker;
import javax.swing.UIManager;
import java.awt.Color;
import java.awt.Component;
import java.awt.Desktop;
import java.awt.Font;
import java.io.IOException;
import java.net.URI;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.function.Consumer;

/** Shared look, helpers for background work and opening links. */
public final class Ui {

    public static final Color ACCENT = new Color(0x2563EB);
    public static final Color MUTED = new Color(0x6B7280);
    public static final Color NOTE_STRIP = new Color(0xFEF3C7);

    private Ui() {
    }

    /** Native look (GTK on GNOME/Xfce/Cinnamon, otherwise the cross-platform look). */
    public static void init() {
        try {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
        } catch (ReflectiveOperationException | javax.swing.UnsupportedLookAndFeelException e) {
            // keep the default look
        }
    }

    public static Font bold(Component c) {
        return c.getFont().deriveFont(Font.BOLD);
    }

    public static JButton button(String text, Runnable action) {
        JButton b = new JButton(text);
        b.setFocusable(false);
        b.addActionListener(e -> action.run());
        b.setBorder(BorderFactory.createCompoundBorder(b.getBorder(), BorderFactory.createEmptyBorder(2, 6, 2, 6)));
        return b;
    }

    /** Runs {@code work} off the UI thread, then {@code done} or {@code failed} on it. */
    public static <T> void background(Callable<T> work, Consumer<T> done, Consumer<Throwable> failed) {
        new SwingWorker<T, Void>() {
            @Override
            protected T doInBackground() throws Exception {
                return work.call();
            }

            @Override
            protected void done() {
                try {
                    done.accept(get());
                } catch (ExecutionException e) {
                    failed.accept(e.getCause());
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        }.execute();
    }

    public static void error(Component parent, String title, String message) {
        JOptionPane.showMessageDialog(parent, message, title, JOptionPane.ERROR_MESSAGE);
    }

    public static boolean confirm(Component parent, String title, String message) {
        return JOptionPane.showConfirmDialog(parent, message, title, JOptionPane.YES_NO_OPTION,
                JOptionPane.QUESTION_MESSAGE) == JOptionPane.YES_OPTION;
    }

    /** Opens a web page; {@code xdg-open} where AWT has no browser support (common on Linux). */
    public static void openInBrowser(URI uri) throws IOException {
        if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
            try {
                Desktop.getDesktop().browse(uri);
                return;
            } catch (IOException | UnsupportedOperationException e) {
                // fall through to xdg-open
            }
        }
        new ProcessBuilder("xdg-open", uri.toString()).inheritIO().start();
    }
}
