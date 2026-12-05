package dms.desktop.core;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.function.Supplier;

/**
 * Per-user folders following the XDG base directory spec:
 * settings and the access token in {@code $XDG_CONFIG_HOME/dms-desktop} (default {@code ~/.config}),
 * notes and reading progress in {@code $XDG_DATA_HOME/dms-desktop} (default {@code ~/.local/share}).
 * Tests pass their own root folder.
 */
public final class AppDirs {

    static final ObjectMapper JSON = new ObjectMapper()
            .enable(SerializationFeature.INDENT_OUTPUT)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);

    private final Path config;
    private final Path data;

    public AppDirs(Path config, Path data) {
        this.config = config;
        this.data = data;
    }

    /** One root for everything, e.g. a temp folder in tests. */
    public static AppDirs under(Path root) {
        return new AppDirs(root.resolve("config"), root.resolve("data"));
    }

    public static AppDirs forCurrentUser() {
        Path home = Path.of(System.getProperty("user.home"));
        return new AppDirs(
                xdg("XDG_CONFIG_HOME", home.resolve(".config")).resolve("dms-desktop"),
                xdg("XDG_DATA_HOME", home.resolve(".local").resolve("share")).resolve("dms-desktop"));
    }

    private static Path xdg(String variable, Path fallback) {
        String value = System.getenv(variable);
        // The spec says relative paths are invalid and must be ignored
        return value != null && !value.isBlank() && Path.of(value).isAbsolute() ? Path.of(value) : fallback;
    }

    public Path config(String... parts) {
        return resolve(config, parts);
    }

    public Path data(String... parts) {
        return resolve(data, parts);
    }

    private static Path resolve(Path root, String... parts) {
        Path p = root;
        for (String part : parts) {
            p = p.resolve(part);
        }
        return p;
    }

    static <T> T readJson(Path path, TypeReference<T> type, Supplier<T> fallback) {
        try {
            if (!Files.isRegularFile(path)) {
                return fallback.get();
            }
            T value = JSON.readValue(path.toFile(), type);
            return value != null ? value : fallback.get();
        } catch (IOException e) {
            // A corrupt file must not break the app – start fresh
            return fallback.get();
        }
    }

    static void writeJson(Path path, Object value) {
        try {
            Files.createDirectories(path.getParent());
            // Write to a temp file first so a crash never leaves half-written JSON behind
            Path tmp = path.resolveSibling(path.getFileName() + ".tmp");
            JSON.writeValue(tmp.toFile(), value);
            Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
