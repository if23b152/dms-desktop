package dms.desktop.core;

import com.fasterxml.jackson.core.type.TypeReference;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Remembers the last word position and speed of the fast reader per document,
 * like the localStorage progress in the web reader.
 */
public final class ReaderProgress {

    public record Entry(int wordIndex, int wpm) {
    }

    private static final TypeReference<HashMap<String, Entry>> TYPE = new TypeReference<>() { };

    private final Path file;

    public ReaderProgress(AppDirs dirs) {
        this.file = dirs.data("reader-progress.json");
    }

    public Optional<Entry> get(String fileKey) {
        return Optional.ofNullable(readAll().get(fileKey));
    }

    public void set(String fileKey, Entry entry) {
        Map<String, Entry> all = readAll();
        all.put(fileKey, entry);
        AppDirs.writeJson(file, all);
    }

    private Map<String, Entry> readAll() {
        return AppDirs.readJson(file, TYPE, HashMap::new);
    }
}
