package dms.desktop.core;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Keeps the personal access token of the DMS account.
 * <p>
 * Preferred: the desktop keyring (GNOME Keyring, KWallet, KeePassXC …) through {@code secret-tool}
 * from libsecret. Without it the token goes to {@code <config>/token} readable only by the user (0600),
 * like other command line clients do.
 */
public final class TokenStore {

    private static final String[] KEYRING_ATTRS = {"application", "dms-desktop"};
    static int TIMEOUT_SECONDS = 10;

    private final Path file;
    private final boolean useKeyring;

    public TokenStore(AppDirs dirs, boolean useKeyring) {
        this.file = dirs.config("token");
        this.useKeyring = useKeyring;
    }

    /** Uses the keyring when {@code secret-tool} is installed. */
    public static TokenStore forCurrentUser(AppDirs dirs) {
        return new TokenStore(dirs, keyringAvailable());
    }

    public boolean usesKeyring() {
        return useKeyring;
    }

    public Optional<String> load() {
        if (useKeyring) {
            Optional<String> fromKeyring = run(null, "secret-tool", "lookup", KEYRING_ATTRS[0], KEYRING_ATTRS[1]);
            if (fromKeyring.isPresent()) {
                return fromKeyring;
            }
        }
        try {
            if (Files.isRegularFile(file)) {
                String token = Files.readString(file, StandardCharsets.UTF_8).strip();
                return token.isEmpty() ? Optional.empty() : Optional.of(token);
            }
        } catch (IOException e) {
            // unreadable file: treat as not connected
        }
        return Optional.empty();
    }

    public void save(String token) {
        clear();
        if (useKeyring && run(token, "secret-tool", "store", "--label=dms-desktop access token",
                KEYRING_ATTRS[0], KEYRING_ATTRS[1]).isPresent()) {
            return;
        }
        writePrivate(token.strip());
    }

    public void clear() {
        if (useKeyring) {
            run(null, "secret-tool", "clear", KEYRING_ATTRS[0], KEYRING_ATTRS[1]);
        }
        try {
            Files.deleteIfExists(file);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private void writePrivate(String token) {
        try {
            Files.createDirectories(file.getParent());
            boolean posix = FileSystems.getDefault().supportedFileAttributeViews().contains("posix");
            if (posix) {
                // create with 0600 before writing, so the token is never readable by others
                Files.deleteIfExists(file);
                Files.createFile(file, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
            }
            Files.writeString(file, token, StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static boolean keyringAvailable() {
        String path = System.getenv("PATH");
        if (path == null || System.getenv("DBUS_SESSION_BUS_ADDRESS") == null) {
            return false;
        }
        for (String dir : path.split(java.io.File.pathSeparator)) {
            if (!dir.isEmpty() && Files.isExecutable(Path.of(dir, "secret-tool"))) {
                return true;
            }
        }
        return false;
    }

    /** Runs a command, optionally writing {@code input} to it; returns its trimmed output on success. */
    static Optional<String> run(String input, String... command) {
        Process p;
        try {
            p = new ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.DISCARD).start();
        } catch (IOException e) {
            return Optional.empty();
        }
        try {
            // read in the background: a locked keyring can keep secret-tool waiting, the timeout must still apply
            CompletableFuture<String> out = CompletableFuture.supplyAsync(() -> {
                try {
                    return new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8).strip();
                } catch (IOException e) {
                    return "";
                }
            });
            try (var stdin = p.getOutputStream()) {
                if (input != null) {
                    stdin.write(input.getBytes(StandardCharsets.UTF_8));
                }
            }
            if (!p.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS) || p.exitValue() != 0) {
                return Optional.empty();
            }
            String text = out.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            return input != null ? Optional.of("") : (text.isEmpty() ? Optional.empty() : Optional.of(text));
        } catch (IOException | ExecutionException | TimeoutException e) {
            return Optional.empty();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        } finally {
            if (p.isAlive()) {
                p.destroyForcibly();
            }
        }
    }
}
