package dms.desktop.core;

import dms.desktop.core.DmsClient.Comment;
import dms.desktop.core.NotesStore.DmsLink;
import dms.desktop.core.NotesStore.Note;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/**
 * Keeps a local note and its DMS comment in sync. The rule compares both sides with the text
 * they last agreed on ({@link DmsLink#syncedText()}), so it never needs synchronised clocks.
 */
public final class NoteSync {

    public enum Decision {
        /** Local note and DMS comment have the same text. */
        IN_SYNC,
        /** Only the local note changed: send it to the DMS. */
        PUSH_LOCAL,
        /** Only the DMS comment changed (e.g. in the web UI): take it over locally. */
        PULL_REMOTE,
        /** Both changed differently: the user decides. */
        CONFLICT,
        /** The comment was deleted in the DMS: the local note stays, the link is removed. */
        REMOTE_DELETED
    }

    public enum ShareResult {
        SHARED,
        ALREADY_SHARED,
        /** The document is not in the DMS yet – it has to be uploaded first. */
        DOCUMENT_NOT_IN_DMS
    }

    public record Outcome(Decision decision, String localText, String remoteText) {
    }

    private final NotesStore notes;
    private final DmsClient client;

    public NoteSync(NotesStore notes, DmsClient client) {
        this.notes = notes;
        this.client = client;
    }

    public static Decision decide(String localText, DmsLink link, Comment remote) {
        if (remote == null) {
            return Decision.REMOTE_DELETED;
        }
        boolean localChanged = !sameText(localText, link.syncedText());
        boolean remoteChanged = !sameText(remote.content(), link.syncedText());
        if (!localChanged && !remoteChanged) {
            return Decision.IN_SYNC;
        }
        if (localChanged && !remoteChanged) {
            return Decision.PUSH_LOCAL;
        }
        if (!localChanged) {
            return Decision.PULL_REMOTE;
        }
        return sameText(localText, remote.content()) ? Decision.IN_SYNC : Decision.CONFLICT;
    }

    /** Compares texts ignoring line ending style (desktop editor vs. web UI). */
    public static boolean sameText(String a, String b) {
        return normalize(a).equals(normalize(b));
    }

    private static String normalize(String s) {
        return s == null ? "" : s.replace("\r\n", "\n").replace('\r', '\n');
    }

    /** Publishes the note as a new comment on the matching DMS document and links them. */
    public ShareResult share(Path file) throws IOException, DmsException {
        Note note = notes.load(file).orElseThrow(() -> new IllegalStateException("Write a note before sharing it."));
        if (note.dms() != null) {
            return ShareResult.ALREADY_SHARED;
        }
        DmsClient.Document document = client.findByHash(FileKey.of(file));
        if (document == null) {
            return ShareResult.DOCUMENT_NOT_IN_DMS;
        }
        Comment comment = client.addComment(document.id(), note.text());
        notes.setLink(file, new DmsLink(document.id(), comment.id(), note.text()));
        return ShareResult.SHARED;
    }

    /**
     * Brings a shared note and its comment together. Conflicts are reported, not resolved;
     * call {@link #resolve} with the user's choice. Returns empty if the note is not shared.
     */
    public Optional<Outcome> sync(Path file) throws IOException, DmsException {
        Optional<Note> loaded = notes.load(file);
        if (loaded.isEmpty() || loaded.get().dms() == null) {
            return Optional.empty();
        }
        Note note = loaded.get();
        DmsLink link = note.dms();
        Comment remote = findComment(link);
        Decision decision = decide(note.text(), link, remote);
        switch (decision) {
            case IN_SYNC -> {
                if (remote != null && !sameText(link.syncedText(), remote.content())) {
                    notes.saveSynced(file, note.text(), link);
                }
            }
            case PUSH_LOCAL -> {
                if (client.updateComment(link.commentId(), note.text()) == null) {
                    notes.setLink(file, null);
                    return Optional.of(new Outcome(Decision.REMOTE_DELETED, note.text(), null));
                }
                notes.saveSynced(file, note.text(), link);
            }
            case PULL_REMOTE -> notes.saveSynced(file, remote.content(), link);
            case REMOTE_DELETED -> notes.setLink(file, null);
            case CONFLICT -> {
                // reported to the caller
            }
        }
        return Optional.of(new Outcome(decision, note.text(), remote == null ? null : remote.content()));
    }

    /** Resolves a conflict: keep the local text (overwrite the comment) or take the DMS text. */
    public void resolve(Path file, boolean keepLocal, String remoteText) throws IOException, DmsException {
        Optional<Note> loaded = notes.load(file);
        if (loaded.isEmpty() || loaded.get().dms() == null) {
            return;
        }
        Note note = loaded.get();
        DmsLink link = note.dms();
        if (!keepLocal) {
            notes.saveSynced(file, remoteText, link);
            return;
        }
        if (client.updateComment(link.commentId(), note.text()) == null) {
            notes.setLink(file, null);
            return;
        }
        notes.saveSynced(file, note.text(), link);
    }

    /** The other comments of the document (everything except the note's own comment). */
    public List<Comment> otherComments(DmsLink link) throws DmsException {
        return client.comments(link.documentId()).stream().filter(c -> c.id() != link.commentId()).toList();
    }

    private Comment findComment(DmsLink link) throws DmsException {
        try {
            return client.comments(link.documentId()).stream()
                    .filter(c -> c.id() == link.commentId()).findFirst().orElse(null);
        } catch (DmsException.NotFound e) {
            // The whole document was deleted in the DMS
            return null;
        }
    }
}
