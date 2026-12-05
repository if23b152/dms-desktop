package dms.desktop.core;

import com.fasterxml.jackson.core.type.TypeReference;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Optional;
import java.util.function.UnaryOperator;

/**
 * Stores one note per document, keyed by {@link FileKey}, under {@code <data>/notes/<sha256>.json}.
 */
public final class NotesStore {

    /**
     * Link of a local note to the DMS comment it is shared as. {@code syncedText} is the text
     * both sides last agreed on; comparing against it tells which side changed since.
     */
    public record DmsLink(long documentId, long commentId, String syncedText) {
        public DmsLink withSyncedText(String text) {
            return new DmsLink(documentId, commentId, text);
        }
    }

    /** @param updated ISO-8601 instant of the last save */
    public record Note(String text, String sourcePath, String updated, DmsLink dms) {
        public Instant updatedAt() {
            return Instant.parse(updated);
        }
    }

    private static final TypeReference<Note> TYPE = new TypeReference<>() { };

    private final AppDirs dirs;

    public NotesStore(AppDirs dirs) {
        this.dirs = dirs;
    }

    private Path fileFor(String key) {
        return dirs.data("notes", key + ".json");
    }

    public Optional<Note> load(Path file) throws IOException {
        return loadByKey(FileKey.of(file));
    }

    /** Loads by an already computed {@link FileKey} (avoids hashing large files again). */
    public Optional<Note> loadByKey(String fileKey) {
        return Optional.ofNullable(AppDirs.readJson(fileFor(fileKey), TYPE, () -> null));
    }

    public boolean hasNote(Path file) throws IOException {
        return load(file).map(n -> !n.text().isBlank()).orElse(false);
    }

    /**
     * Saves the note text and keeps an existing DMS link. An empty text deletes the note
     * (and its link – the DMS comment itself stays).
     */
    public void save(Path file, String text) throws IOException {
        write(file, text, link -> link);
    }

    /** Links the note to a DMS comment, or removes the link with {@code null}. */
    public void setLink(Path file, DmsLink link) throws IOException {
        Optional<Note> note = load(file);
        if (note.isPresent()) {
            write(file, note.get().text(), old -> link);
        }
    }

    /** Saves a text that both sides agree on, e.g. after pushing or pulling. */
    public void saveSynced(Path file, String text, DmsLink link) throws IOException {
        write(file, text, old -> link.withSyncedText(text));
    }

    private void write(Path file, String text, UnaryOperator<DmsLink> link) throws IOException {
        String key = FileKey.of(file);
        Path path = fileFor(key);
        if (text == null || text.isBlank()) {
            try {
                Files.deleteIfExists(path);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            return;
        }
        DmsLink existing = loadByKey(key).map(Note::dms).orElse(null);
        AppDirs.writeJson(path, new Note(text, file.toAbsolutePath().toString(),
                Instant.now().toString(), link.apply(existing)));
    }
}
