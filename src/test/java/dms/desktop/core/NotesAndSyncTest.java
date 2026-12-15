package dms.desktop.core;

import dms.desktop.core.DmsClient.Comment;
import dms.desktop.core.NoteSync.Decision;
import dms.desktop.core.NoteSync.ShareResult;
import dms.desktop.core.NotesStore.DmsLink;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Notes storage, the sync rule and the full sync flow against a fake DMS. */
class NotesAndSyncTest {

    @TempDir
    Path tmp;

    private FakeDms dms;
    private NotesStore notes;
    private DmsClient client;
    private NoteSync sync;
    private Path pdf;

    @BeforeEach
    void setUp() throws Exception {
        dms = new FakeDms();
        notes = new NotesStore(AppDirs.under(tmp.resolve("app")));
        client = new DmsClient(dms.url(), FakeDms.TOKEN);
        sync = new NoteSync(notes, client);
        pdf = TestPdfs.create(tmp.resolve("doc.pdf"), "content");
    }

    @AfterEach
    void tearDown() {
        dms.close();
    }

    // --- NotesStore ---

    @Test
    void noteFollowsTheFileWhenItIsRenamed() throws Exception {
        notes.save(pdf, "remember this");
        Path moved = Files.move(pdf, tmp.resolve("renamed.pdf"));
        assertEquals("remember this", notes.load(moved).orElseThrow().text());
        assertTrue(notes.hasNote(moved));
    }

    @Test
    void emptyTextDeletesTheNote() throws Exception {
        notes.save(pdf, "x");
        notes.save(pdf, "   ");
        assertTrue(notes.load(pdf).isEmpty());
        assertFalse(notes.hasNote(pdf));
    }

    @Test
    void savingKeepsTheDmsLink() throws Exception {
        notes.save(pdf, "a");
        notes.setLink(pdf, new DmsLink(1, 2, "a"));
        notes.save(pdf, "b");
        assertEquals(new DmsLink(1, 2, "a"), notes.load(pdf).orElseThrow().dms());
    }

    // --- sync rule ---

    private static Comment remote(String text) {
        return new Comment(2, text, null, null);
    }

    @Test
    void decideComparesBothSidesWithTheAgreedText() {
        DmsLink link = new DmsLink(1, 2, "base");
        assertEquals(Decision.IN_SYNC, NoteSync.decide("base", link, remote("base")));
        assertEquals(Decision.PUSH_LOCAL, NoteSync.decide("local edit", link, remote("base")));
        assertEquals(Decision.PULL_REMOTE, NoteSync.decide("base", link, remote("web edit")));
        assertEquals(Decision.CONFLICT, NoteSync.decide("local edit", link, remote("web edit")));
        assertEquals(Decision.IN_SYNC, NoteSync.decide("same edit", link, remote("same edit")));
        assertEquals(Decision.REMOTE_DELETED, NoteSync.decide("base", link, null));
    }

    @Test
    void lineEndingsDoNotCountAsChange() {
        assertEquals(Decision.IN_SYNC, NoteSync.decide("a\r\nb", new DmsLink(1, 2, "a\nb"), remote("a\nb")));
    }

    // --- full flow against the fake DMS ---

    @Test
    void shareNeedsTheDocumentInTheDms() throws Exception {
        notes.save(pdf, "my note");
        assertEquals(ShareResult.DOCUMENT_NOT_IN_DMS, sync.share(pdf));

        long docId = dms.addDocument(FileKey.of(pdf));
        assertEquals(ShareResult.SHARED, sync.share(pdf));
        assertEquals(ShareResult.ALREADY_SHARED, sync.share(pdf));

        DmsLink link = notes.load(pdf).orElseThrow().dms();
        assertEquals(docId, link.documentId());
        assertEquals("my note", dms.comments.get(docId).get(link.commentId()));
    }

    @Test
    void shareWithoutNoteFails() {
        assertThrows(IllegalStateException.class, () -> sync.share(pdf));
    }

    @Test
    void localEditIsPushedAndWebEditIsPulled() throws Exception {
        long docId = dms.addDocument(FileKey.of(pdf));
        notes.save(pdf, "v1");
        sync.share(pdf);
        long commentId = notes.load(pdf).orElseThrow().dms().commentId();

        notes.save(pdf, "v2 local");
        assertEquals(Decision.PUSH_LOCAL, sync.sync(pdf).orElseThrow().decision());
        assertEquals("v2 local", dms.comments.get(docId).get(commentId));

        dms.comments.get(docId).put(commentId, "v3 from web");
        assertEquals(Decision.PULL_REMOTE, sync.sync(pdf).orElseThrow().decision());
        assertEquals("v3 from web", notes.load(pdf).orElseThrow().text());

        assertEquals(Decision.IN_SYNC, sync.sync(pdf).orElseThrow().decision());
    }

    @Test
    void conflictIsResolvedByTheUsersChoice() throws Exception {
        long docId = dms.addDocument(FileKey.of(pdf));
        notes.save(pdf, "base");
        sync.share(pdf);
        long commentId = notes.load(pdf).orElseThrow().dms().commentId();

        notes.save(pdf, "local");
        dms.comments.get(docId).put(commentId, "remote");
        NoteSync.Outcome outcome = sync.sync(pdf).orElseThrow();
        assertEquals(Decision.CONFLICT, outcome.decision());
        assertEquals("remote", outcome.remoteText());

        sync.resolve(pdf, true, outcome.remoteText());
        assertEquals("local", dms.comments.get(docId).get(commentId));
        assertEquals(Decision.IN_SYNC, sync.sync(pdf).orElseThrow().decision());
    }

    @Test
    void deletedCommentUnlinksButKeepsTheNote() throws Exception {
        long docId = dms.addDocument(FileKey.of(pdf));
        notes.save(pdf, "keep me");
        sync.share(pdf);
        dms.comments.get(docId).clear();

        assertEquals(Decision.REMOTE_DELETED, sync.sync(pdf).orElseThrow().decision());
        assertEquals("keep me", notes.load(pdf).orElseThrow().text());
        assertNull(notes.load(pdf).orElseThrow().dms());
        assertTrue(sync.sync(pdf).isEmpty());
    }

    @Test
    void deletedDocumentCountsAsDeletedComment() throws Exception {
        long docId = dms.addDocument(FileKey.of(pdf));
        notes.save(pdf, "x");
        sync.share(pdf);
        dms.comments.remove(docId);
        assertEquals(Decision.REMOTE_DELETED, sync.sync(pdf).orElseThrow().decision());
    }

    @Test
    void otherCommentsExcludeTheNotesOwnComment() throws Exception {
        long docId = dms.addDocument(FileKey.of(pdf));
        dms.addComment(docId, "from a colleague");
        notes.save(pdf, "mine");
        sync.share(pdf);
        var others = sync.otherComments(notes.load(pdf).orElseThrow().dms());
        assertEquals(1, others.size());
        assertEquals("from a colleague", others.get(0).content());
    }

    // --- DmsClient errors ---

    @Test
    void wrongTokenIsReportedAsUnauthorized() {
        DmsClient wrong = new DmsClient(dms.url(), "dms_wrong");
        assertThrows(DmsException.Unauthorized.class, wrong::currentUser);
    }

    @Test
    void forbiddenIsNotMistakenForABadToken() {
        dms.forbidUploads = true;
        DmsException e = assertThrows(DmsException.class, () -> client.upload(pdf));
        assertFalse(e instanceof DmsException.Unauthorized, "a 403 must not make the client forget the token");
    }

    @Test
    void unreachableServerGivesReadableError() {
        DmsClient down = new DmsClient("http://127.0.0.1:1", FakeDms.TOKEN);
        DmsException e = assertThrows(DmsException.class, down::currentUser);
        assertTrue(e.getMessage().contains("not reachable"), e.getMessage());
    }

    @Test
    void tooLongCommentIsRejectedLocally() throws Exception {
        long docId = dms.addDocument("h");
        assertThrows(DmsException.class, () -> client.addComment(docId, "x".repeat(DmsClient.MAX_COMMENT_LENGTH + 1)));
        assertEquals(0, dms.comments.get(docId).size());
    }

    @Test
    void uploadSendsTheFileAsMultipart() throws Exception {
        DmsClient.Document d = client.upload(pdf);
        assertTrue(d.id() > 0);
        assertTrue(dms.uploads.get(0).contains("filename=\"doc.pdf\""));
        assertTrue(dms.uploads.get(0).contains("%PDF"));
        assertEquals("tester", client.currentUser().username());
    }
}
