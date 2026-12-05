package dms.desktop.ui;

import dms.desktop.core.AppDirs;
import dms.desktop.core.NotesStore;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.PDFRenderer;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ImageIcon;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Quick look at a PDF: the first pages rendered, the first line of the note as a yellow strip,
 * and the actions fast reader, notes and open in DMS.
 */
public final class PreviewWindow extends JFrame {

    /** Rendering every page of a large PDF would make the preview slow; the reader has the whole text. */
    private static final int MAX_PAGES = 10;
    private static final float DPI = 72f * 1.25f;

    private final Path file;
    private final AppDirs dirs;
    private final JPanel pages = new JPanel();
    private final JLabel noteStrip = new JLabel();
    private final JLabel info = new JLabel(" ");

    public PreviewWindow(Path file, AppDirs dirs) {
        super(file.getFileName().toString());
        this.file = file;
        this.dirs = dirs;
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);

        JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 6));
        bar.add(Ui.button("Fast reader", () -> new ReaderWindow(file, dirs).setVisible(true)));
        bar.add(Ui.button("Notes", this::openNotes));
        bar.add(Ui.button("Open in DMS", () -> OpenInDms.run(this, file, dirs, false)));
        info.setForeground(Ui.MUTED);
        bar.add(info);

        noteStrip.setOpaque(true);
        noteStrip.setBackground(Ui.NOTE_STRIP);
        noteStrip.setBorder(BorderFactory.createEmptyBorder(6, 10, 6, 10));
        noteStrip.setVisible(false);

        JPanel top = new JPanel(new BorderLayout());
        top.add(bar, BorderLayout.NORTH);
        top.add(noteStrip, BorderLayout.SOUTH);

        pages.setLayout(new BoxLayout(pages, BoxLayout.Y_AXIS));
        pages.setBackground(new Color(0xE5E7EB));
        pages.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        JScrollPane scroll = new JScrollPane(pages);
        scroll.getVerticalScrollBar().setUnitIncrement(24);

        add(top, BorderLayout.NORTH);
        add(scroll, BorderLayout.CENTER);
        setSize(860, 900);
        setLocationByPlatform(true);

        addWindowListener(new WindowAdapter() {
            @Override
            public void windowActivated(WindowEvent e) {
                refreshNote(); // the note may have been edited in the notes window
            }
        });

        info.setText("Rendering…");
        Ui.background(this::render, this::showPages, e -> info.setText("Cannot open this PDF: " + e.getMessage()));
    }

    private record Rendered(List<BufferedImage> images, int total) {
    }

    private Rendered render() throws IOException {
        try (PDDocument doc = Loader.loadPDF(file.toFile())) {
            PDFRenderer renderer = new PDFRenderer(doc);
            int n = Math.min(doc.getNumberOfPages(), MAX_PAGES);
            List<BufferedImage> images = new ArrayList<>(n);
            for (int i = 0; i < n; i++) {
                images.add(renderer.renderImageWithDPI(i, DPI));
            }
            return new Rendered(images, doc.getNumberOfPages());
        }
    }

    private void showPages(Rendered r) {
        for (BufferedImage image : r.images()) {
            JLabel page = new JLabel(new ImageIcon(image));
            page.setAlignmentX(Component.CENTER_ALIGNMENT);
            page.setBorder(BorderFactory.createLineBorder(new Color(0xD1D5DB)));
            pages.add(page);
            pages.add(Box.createVerticalStrut(12));
        }
        info.setText(r.total() == 1 ? "1 page" : r.total() > MAX_PAGES
                ? r.total() + " pages (first " + MAX_PAGES + " shown)" : r.total() + " pages");
        pages.revalidate();
    }

    private void openNotes() {
        new NotesWindow(file, dirs).setVisible(true);
    }

    private void refreshNote() {
        Ui.background(() -> new NotesStore(dirs).load(file), note -> {
            String first = note.map(n -> n.text().strip().lines().findFirst().orElse("")).orElse("");
            noteStrip.setText(first.isEmpty() ? "" : "Note: " + first);
            noteStrip.setVisible(!first.isEmpty());
        }, e -> noteStrip.setVisible(false));
    }
}
