package dms.desktop.ui;

import dms.desktop.core.AppDirs;
import dms.desktop.core.DmsClient;
import dms.desktop.core.DmsException;
import dms.desktop.core.NoteSync;
import dms.desktop.core.NoteSync.Outcome;
import dms.desktop.core.NoteSync.ShareResult;
import dms.desktop.core.NotesStore;
import dms.desktop.core.NotesStore.Note;
import dms.desktop.core.TokenStore;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.Timer;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.nio.file.Path;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.List;
import java.util.Optional;

/**
 * One note per document with autosave. "Share to DMS" turns it into a comment on the DMS document;
 * after that the note and the comment are kept in sync (see {@link NoteSync}).
 */
public final class NotesWindow extends JFrame {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT)
            .withZone(ZoneId.systemDefault());

    private final Path file;
    private final AppDirs dirs;
    private final NotesStore notes;
    private final JTextArea text = new JTextArea();
    private final JLabel status = new JLabel(" ");
    private final JButton share;
    private final JTextArea others = new JTextArea();
    private final JLabel othersTitle = new JLabel();
    private final JPanel othersPanel = new JPanel(new BorderLayout(0, 4));
    private final Timer saveTimer;
    private boolean loading;
    private boolean syncing;

    public NotesWindow(Path file, AppDirs dirs) {
        super(file.getFileName() + " – Notes");
        this.file = file;
        this.dirs = dirs;
        this.notes = new NotesStore(dirs);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);

        saveTimer = new Timer(800, e -> save());
        saveTimer.setRepeats(false);

        JLabel title = new JLabel(file.getFileName().toString());
        title.setFont(Ui.bold(title));
        share = Ui.button("Share to DMS", this::share);
        JPanel top = new JPanel(new BorderLayout());
        top.setBorder(BorderFactory.createEmptyBorder(8, 12, 4, 8));
        top.add(title, BorderLayout.CENTER);
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        actions.add(share);
        actions.add(Ui.button("Delete", this::delete));
        top.add(actions, BorderLayout.EAST);

        text.setLineWrap(true);
        text.setWrapStyleWord(true);
        text.setFont(title.getFont().deriveFont(java.awt.Font.PLAIN, title.getFont().getSize2D() + 2f));
        text.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        text.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                edited();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                edited();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                edited();
            }
        });

        others.setEditable(false);
        others.setLineWrap(true);
        others.setWrapStyleWord(true);
        others.setRows(5);

        othersPanel.setBorder(BorderFactory.createEmptyBorder(4, 12, 4, 12));
        othersPanel.add(othersTitle, BorderLayout.NORTH);
        othersPanel.add(new JScrollPane(others), BorderLayout.CENTER);
        othersPanel.setVisible(false);

        status.setForeground(Ui.MUTED);
        status.setBorder(BorderFactory.createEmptyBorder(4, 12, 8, 12));
        JPanel bottom = new JPanel(new BorderLayout());
        bottom.add(othersPanel, BorderLayout.CENTER);
        bottom.add(status, BorderLayout.SOUTH);

        add(top, BorderLayout.NORTH);
        add(new JScrollPane(text), BorderLayout.CENTER);
        add(bottom, BorderLayout.SOUTH);
        setSize(560, 520);
        setLocationByPlatform(true);

        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                if (saveTimer.isRunning()) {
                    saveTimer.stop();
                    saveNow();
                }
            }
        });

        Ui.background(() -> notes.load(file), this::loaded, e -> status.setText("Cannot read the file: " + e.getMessage()));
    }

    private void loaded(Optional<Note> note) {
        setText(note.map(Note::text).orElse(""));
        status.setText(note.map(n -> "Saved " + TIME.format(n.updatedAt())).orElse("No note yet"));
        updateShare(note.orElse(null));
        if (note.map(Note::dms).isPresent()) {
            sync();
        }
    }

    private void edited() {
        if (loading) {
            return;
        }
        status.setText("Editing…");
        saveTimer.restart();
    }

    private void save() {
        if (syncing) {
            // never overwrite text typed while a sync is running – try again afterwards
            saveTimer.restart();
            return;
        }
        saveNow();
        Optional<Note> note = current();
        status.setText(note.isEmpty() ? "Note removed (a shared DMS comment stays)" : "Saved " + TIME.format(java.time.Instant.now()));
        updateShare(note.orElse(null));
        if (note.map(Note::dms).isPresent()) {
            sync();
        }
    }

    private void saveNow() {
        try {
            notes.save(file, text.getText());
        } catch (IOException e) {
            status.setText("Not saved: " + e.getMessage());
        }
    }

    private Optional<Note> current() {
        try {
            return notes.load(file);
        } catch (IOException e) {
            return Optional.empty();
        }
    }

    private void share() {
        if (text.getText().isBlank()) {
            status.setText("Write a note first.");
            return;
        }
        saveTimer.stop();
        saveNow();
        Optional<DmsClient> client = ConnectDialog.ensureConnected(this, dirs);
        if (client.isEmpty()) {
            return;
        }
        NoteSync sync = new NoteSync(notes, client.get());
        status.setText("Sharing…");
        share.setEnabled(false);
        Ui.background(() -> sync.share(file), result -> {
            if (result == ShareResult.DOCUMENT_NOT_IN_DMS) {
                if (!Ui.confirm(this, "Share to DMS", "This document is not in the DMS yet.\n\nUpload it and share the note?")) {
                    status.setText("Not shared.");
                    updateShare(current().orElse(null));
                    return;
                }
                status.setText("Uploading…");
                Ui.background(() -> {
                    client.get().upload(file);
                    return sync.share(file);
                }, second -> shared(sync, second), this::failed);
                return;
            }
            shared(sync, result);
        }, this::failed);
    }

    private void shared(NoteSync sync, ShareResult result) {
        status.setText(result == ShareResult.DOCUMENT_NOT_IN_DMS ? "Upload did not work – not shared." : "Shared as a DMS comment.");
        updateShare(current().orElse(null));
        showOthers(sync);
    }

    private void sync() {
        Optional<String> token = TokenStore.forCurrentUser(dirs).load();
        if (token.isEmpty() || syncing) {
            return;
        }
        NoteSync sync = new NoteSync(notes, new DmsClient(dms.desktop.core.Settings.load(dirs).dmsUrl(), token.get()));
        syncing = true;
        Ui.background(() -> sync.sync(file), outcome -> {
            syncing = false;
            outcome.ifPresent(o -> handle(sync, o));
            showOthers(sync);
        }, error -> {
            syncing = false;
            failed(error);
        });
    }

    private void handle(NoteSync sync, Outcome outcome) {
        switch (outcome.decision()) {
            case IN_SYNC, PUSH_LOCAL -> status.setText("Saved and synced " + TIME.format(java.time.Instant.now()));
            case PULL_REMOTE -> {
                if (!NoteSync.sameText(text.getText(), outcome.localText()) && keepLocal(outcome.remoteText())) {
                    // typed while the sync was running: keep it, the next save pushes it
                    status.setText("Keeping your version");
                    saveTimer.restart();
                    return;
                }
                saveTimer.stop();
                setText(outcome.remoteText());
                status.setText("Updated from the DMS");
            }
            case REMOTE_DELETED -> {
                status.setText("The DMS comment was deleted – the note is local only now");
                updateShare(current().orElse(null));
            }
            case CONFLICT -> {
                boolean keep = keepLocal(outcome.remoteText());
                Ui.background(() -> {
                    sync.resolve(file, keep, outcome.remoteText());
                    return keep;
                }, kept -> {
                    if (!kept) {
                        setText(outcome.remoteText());
                    }
                    status.setText(kept ? "Your version was sent to the DMS" : "Took the DMS version");
                }, this::failed);
            }
        }
    }

    private boolean keepLocal(String remoteText) {
        return Ui.confirm(this, "Notes – conflict",
                "The comment was changed in the DMS as well:\n\n" + shorten(remoteText)
                        + "\n\nKeep your version? (No = take the DMS version)");
    }

    private void showOthers(NoteSync sync) {
        Optional<NotesStore.DmsLink> link = current().map(Note::dms);
        if (link.isEmpty()) {
            return;
        }
        Ui.background(() -> sync.otherComments(link.get()), list -> {
            othersPanel.setVisible(!list.isEmpty());
            othersTitle.setText(list.size() == 1 ? "1 other comment in the DMS" : list.size() + " other comments in the DMS");
            others.setText(format(list));
            revalidate();
        }, e -> { });
    }

    private static String format(List<DmsClient.Comment> list) {
        StringBuilder sb = new StringBuilder();
        for (DmsClient.Comment c : list) {
            sb.append("• ").append(c.content().strip()).append("\n");
        }
        return sb.toString().strip();
    }

    private void failed(Throwable error) {
        if (error instanceof DmsException.Unauthorized) {
            TokenStore.forCurrentUser(dirs).clear();
        }
        status.setText("Not synced: " + (error instanceof DmsException || error instanceof IOException
                ? error.getMessage() : String.valueOf(error)));
        updateShare(current().orElse(null));
    }

    private void delete() {
        if (Ui.confirm(this, "Notes", "Delete the note for this document?\n\nA shared DMS comment is kept.")) {
            saveTimer.stop();
            setText("");
            saveNow();
            status.setText("Note deleted");
            updateShare(null);
        }
    }

    private void updateShare(Note note) {
        boolean shared = note != null && note.dms() != null;
        share.setText(shared ? "✓ Shared" : "Share to DMS");
        share.setEnabled(!shared);
    }

    private void setText(String value) {
        loading = true;
        text.setText(value == null ? "" : value.replace("\r\n", "\n"));
        loading = false;
    }

    private static String shorten(String s) {
        String t = s == null ? "" : s.strip();
        return t.length() > 300 ? t.substring(0, 300) + "…" : t;
    }
}
