package dms.desktop.ui;

import dms.desktop.core.AppDirs;
import dms.desktop.core.FileKey;
import dms.desktop.core.PdfText;
import dms.desktop.core.ReaderProgress;
import dms.desktop.core.Rsvp;
import dms.desktop.core.Settings;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.KeyStroke;
import javax.swing.Timer;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.nio.file.Path;
import java.util.List;

/**
 * Fast reader: shows the words of the PDF one at a time with a highlighted focus letter
 * at a fixed position. Space start/pause · ← → step · ↑ ↓ speed · Home restart · Esc close.
 */
public final class ReaderWindow extends JFrame {

    private final AppDirs dirs;
    private final Path file;
    private final WordView view = new WordView();
    private final JLabel info = new JLabel(" ");
    private final JProgressBar position = new JProgressBar();
    private final JButton play;
    private final Timer timer;
    private List<String> words = List.of();
    private String key;
    private int index;
    private int wpm;

    public ReaderWindow(Path file, AppDirs dirs) {
        super(file.getFileName() + " – Fast reader");
        this.file = file;
        this.dirs = dirs;
        this.wpm = Settings.load(dirs).readerWpm();
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);

        timer = new Timer(0, e -> step());
        timer.setRepeats(false);

        play = Ui.button("▶ Start", this::toggle);
        JPanel controls = new JPanel(new FlowLayout(FlowLayout.CENTER, 8, 6));
        controls.add(Ui.button("Restart", this::restart));
        controls.add(Ui.button("◀", () -> move(-1)));
        controls.add(play);
        controls.add(Ui.button("▶▶", () -> move(1)));
        controls.add(Ui.button("−", () -> changeSpeed(-25)));
        controls.add(info);
        controls.add(Ui.button("+", () -> changeSpeed(25)));

        JPanel bottom = new JPanel(new BorderLayout());
        position.setPreferredSize(new Dimension(10, 4));
        position.setBorderPainted(false);
        bottom.add(position, BorderLayout.NORTH);
        bottom.add(controls, BorderLayout.CENTER);
        JLabel keys = new JLabel("Space start/pause · ← → step · ↑ ↓ speed · Home restart · Esc close", JLabel.CENTER);
        keys.setForeground(Ui.MUTED);
        keys.setBorder(BorderFactory.createEmptyBorder(0, 0, 6, 0));
        bottom.add(keys, BorderLayout.SOUTH);

        add(view, BorderLayout.CENTER);
        add(bottom, BorderLayout.SOUTH);
        bindKeys();
        setSize(760, 360);
        setLocationByPlatform(true);

        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(WindowEvent e) {
                timer.stop();
                saveProgress();
            }
        });

        view.setWord("Loading…");
        Ui.background(() -> new Loaded(FileKey.of(file), PdfText.words(file)), this::loaded,
                error -> view.setWord("Cannot read this PDF"));
    }

    private record Loaded(String key, List<String> words) {
    }

    private void loaded(Loaded l) {
        key = l.key();
        words = l.words();
        if (words.isEmpty()) {
            view.setWord("No text found – scanned PDF?");
            play.setEnabled(false);
            return;
        }
        new ReaderProgress(dirs).get(key).ifPresent(p -> {
            index = Math.clamp(p.wordIndex(), 0, words.size() - 1);
            wpm = Rsvp.clampWpm(p.wpm());
        });
        position.setMaximum(words.size() - 1);
        show(index);
    }

    private void bindKeys() {
        JComponent root = getRootPane();
        bind(root, "SPACE", this::toggle);
        bind(root, "LEFT", () -> move(-1));
        bind(root, "RIGHT", () -> move(1));
        bind(root, "UP", () -> changeSpeed(25));
        bind(root, "DOWN", () -> changeSpeed(-25));
        bind(root, "HOME", this::restart);
        bind(root, "ESCAPE", this::dispose);
    }

    private static void bind(JComponent c, String key, Runnable action) {
        c.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(key), key);
        c.getActionMap().put(key, new AbstractAction() {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent e) {
                action.run();
            }
        });
    }

    private void toggle() {
        if (words.isEmpty()) {
            return;
        }
        if (timer.isRunning()) {
            pause();
        } else {
            if (index >= words.size() - 1) {
                index = 0;
            }
            play.setText("⏸ Pause");
            schedule();
        }
    }

    private void pause() {
        timer.stop();
        play.setText("▶ Start");
        saveProgress();
    }

    private void step() {
        if (index >= words.size() - 1) {
            pause();
            return;
        }
        show(index + 1);
        schedule();
    }

    private void schedule() {
        timer.setInitialDelay((int) Rsvp.delayFor(words.get(index), wpm).toMillis());
        timer.restart();
    }

    private void move(int delta) {
        if (!words.isEmpty()) {
            show(Math.clamp(index + delta, 0, words.size() - 1));
        }
    }

    private void restart() {
        if (!words.isEmpty()) {
            pause();
            show(0);
        }
    }

    private void changeSpeed(int delta) {
        wpm = Rsvp.clampWpm(wpm + delta);
        updateInfo();
    }

    private void show(int i) {
        index = i;
        view.setWord(words.get(i));
        position.setValue(i);
        updateInfo();
    }

    private void updateInfo() {
        info.setText(wpm + " wpm · " + (words.isEmpty() ? 0 : index + 1) + " / " + words.size());
    }

    private void saveProgress() {
        if (key != null && !words.isEmpty()) {
            new ReaderProgress(dirs).set(key, new ReaderProgress.Entry(index, wpm));
            Settings.load(dirs).withReaderWpm(wpm).save(dirs);
        }
    }

    /** Draws the word so that its focus letter always sits at the same point, marked by two ticks. */
    private static final class WordView extends JComponent {
        private static final Color FOCUS = new Color(0xDC2626);
        private String word = "";

        void setWord(String w) {
            word = w;
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(getBackground() != null ? getBackground() : Color.WHITE);
            int w = getWidth();
            int h = getHeight();
            int cx = w * 2 / 5;
            int cy = h / 2;

            g2.setColor(Color.LIGHT_GRAY);
            g2.setStroke(new BasicStroke(2));
            g2.drawLine(cx, cy - 46, cx, cy - 30);
            g2.drawLine(cx, cy + 22, cx, cy + 38);

            g2.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 40));
            FontMetrics fm = g2.getFontMetrics();
            int f = Math.min(Rsvp.focusIndex(word), Math.max(0, word.length() - 1));
            String before = word.substring(0, Math.min(f, word.length()));
            String focus = word.isEmpty() ? "" : word.substring(f, f + 1);
            String after = word.isEmpty() ? "" : word.substring(f + 1);
            int x = cx - fm.stringWidth(before) - fm.stringWidth(focus) / 2;
            int y = cy + fm.getAscent() / 2 - 4;
            g2.setColor(getForeground());
            g2.drawString(before, x, y);
            g2.setColor(FOCUS);
            g2.drawString(focus, x + fm.stringWidth(before), y);
            g2.setColor(getForeground());
            g2.drawString(after, x + fm.stringWidth(before) + fm.stringWidth(focus), y);
            g2.dispose();
        }
    }
}
