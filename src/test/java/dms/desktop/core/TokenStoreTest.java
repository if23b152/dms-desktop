package dms.desktop.core;

import org.junit.jupiter.api.Test;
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
}
