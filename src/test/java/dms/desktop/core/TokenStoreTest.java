package dms.desktop.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TokenStoreTest {

    @TempDir
    Path tmp;

    @Test
    void fileStoreRoundTripAndClear() {
        AppDirs dirs = AppDirs.under(tmp);
        TokenStore store = new TokenStore(dirs, false);
        assertTrue(store.load().isEmpty());

        store.save("dms_abc\n");
        assertEquals("dms_abc", store.load().orElseThrow());

        store.clear();
        assertTrue(store.load().isEmpty());
    }

    @Test
    void tokenFileIsOnlyReadableByTheUser() throws Exception {
        if (!FileSystems.getDefault().supportedFileAttributeViews().contains("posix")) {
            return; // only meaningful on Linux/macOS
        }
        AppDirs dirs = AppDirs.under(tmp);
        new TokenStore(dirs, false).save("dms_secret");
        assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(dirs.config("token"))));
    }

    @Test
    @EnabledOnOs(OS.LINUX)
    void hangingKeyringToolTimesOut() {
        int before = TokenStore.TIMEOUT_SECONDS;
        TokenStore.TIMEOUT_SECONDS = 1;
        try {
            long start = System.nanoTime();
            // like secret-tool waiting for a locked keyring: prints nothing and does not exit
            assertTrue(TokenStore.run(null, "sleep", "30").isEmpty());
            assertTrue(System.nanoTime() - start < 5_000_000_000L, "the timeout must apply while waiting for output");
        } finally {
            TokenStore.TIMEOUT_SECONDS = before;
        }
    }

    @Test
    @EnabledOnOs(OS.LINUX)
    void keyringToolOutputIsReturned() {
        assertEquals("dms_abc", TokenStore.run(null, "echo", "dms_abc").orElseThrow());
        assertEquals("", TokenStore.run("input", "cat").orElseThrow());
        assertTrue(TokenStore.run(null, "false").isEmpty());
    }
}
