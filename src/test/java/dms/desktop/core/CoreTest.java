package dms.desktop.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Rsvp timing, settings, reader progress, file key and PDF text. */
class CoreTest {

    @TempDir
    Path tmp;

    @Test
    void rsvpGivesPunctuationAndLongWordsMoreTime() {
        assertEquals(Duration.ofMillis(200), Rsvp.delayFor("word", 300));
        assertEquals(Duration.ofMillis(400), Rsvp.delayFor("end.", 300));
        assertEquals(Duration.ofMillis(300), Rsvp.delayFor("pause,", 300));
        assertEquals(Duration.ofMillis(240), Rsvp.delayFor("documents", 300));
    }

    @Test
    void rsvpClampsSpeed() {
        assertEquals(Rsvp.delayFor("a", Rsvp.MAX_WPM), Rsvp.delayFor("a", 5000));
        assertEquals(Rsvp.delayFor("a", Rsvp.MIN_WPM), Rsvp.delayFor("a", 1));
    }

    @Test
    void focusLetterMovesRightWithWordLength() {
        assertEquals(0, Rsvp.focusIndex("a"));
        assertEquals(1, Rsvp.focusIndex("word"));
        assertEquals(2, Rsvp.focusIndex("reading"));
        assertEquals(3, Rsvp.focusIndex("documentation"));
        assertEquals(4, Rsvp.focusIndex("internationalization"));
    }

    @Test
    void settingsHaveDefaultsAndRoundTrip() {
        AppDirs dirs = AppDirs.under(tmp);
        assertEquals(Settings.DEFAULT, Settings.load(dirs));

        new Settings("http://dms.local:9000", 450).save(dirs);
        assertEquals(new Settings("http://dms.local:9000", 450), Settings.load(dirs));
    }

    @Test
    void corruptSettingsFallBackToDefaults() throws Exception {
        AppDirs dirs = AppDirs.under(tmp);
        Files.createDirectories(dirs.config());
        Files.writeString(dirs.config("settings.json"), "{ not json");
        assertEquals(Settings.DEFAULT, Settings.load(dirs));
    }

    @Test
    void settingsClampInvalidValues() {
        assertEquals(Rsvp.MAX_WPM, new Settings("x", 99999).readerWpm());
        assertEquals(Settings.DEFAULT.dmsUrl(), new Settings(" ", 300).dmsUrl());
    }

    @Test
    void readerProgressIsStoredPerDocument() {
        ReaderProgress progress = new ReaderProgress(AppDirs.under(tmp));
        assertTrue(progress.get("a").isEmpty());
        progress.set("a", new ReaderProgress.Entry(42, 500));
        progress.set("b", new ReaderProgress.Entry(7, 200));
        assertEquals(new ReaderProgress.Entry(42, 500), progress.get("a").orElseThrow());
        assertEquals(7, progress.get("b").orElseThrow().wordIndex());
    }

    @Test
    void fileKeyDependsOnContentNotName() throws Exception {
        Path a = Files.writeString(tmp.resolve("a.txt"), "same content");
        Path b = Files.writeString(tmp.resolve("b.txt"), "same content");
        Path c = Files.writeString(tmp.resolve("c.txt"), "other content");
        assertEquals(FileKey.of(a), FileKey.of(b));
        assertFalse(FileKey.of(a).equals(FileKey.of(c)));
        // sha256("same content")
        assertEquals(64, FileKey.of(a).length());
    }

    @Test
    void pdfTextReturnsWordsOfAllPages() throws Exception {
        Path pdf = TestPdfs.create(tmp.resolve("t.pdf"), "Hello fast reader.", "Second page here");
        assertEquals(List.of("Hello", "fast", "reader.", "Second", "page", "here"), PdfText.words(pdf));
        assertEquals(2, PdfText.pageCount(pdf));
    }
}
