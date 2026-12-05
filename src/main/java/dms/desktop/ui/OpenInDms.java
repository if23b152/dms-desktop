package dms.desktop.ui;

import dms.desktop.core.AppDirs;
import dms.desktop.core.DmsClient;
import dms.desktop.core.DmsException;
import dms.desktop.core.FileKey;
import dms.desktop.core.TokenStore;

import javax.swing.BorderFactory;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import java.awt.BorderLayout;
import java.awt.Component;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;

/**
 * "Open in DMS": finds the document by its content hash and opens its page in the browser;
 * if it is not in the DMS yet, offers to upload it first.
 */
public final class OpenInDms {

    private OpenInDms() {
    }

    public static void run(Component parent, Path file, AppDirs dirs, boolean exitWhenDone) {
        Optional<DmsClient> connected = ConnectDialog.ensureConnected(parent, dirs);
        if (connected.isEmpty()) {
            finish(exitWhenDone, 1);
            return;
        }
        DmsClient client = connected.get();

        JDialog progress = new JDialog(parent == null ? null : javax.swing.SwingUtilities.getWindowAncestor(parent), "Open in DMS");
        JLabel status = new JLabel("Looking for this document in the DMS…");
        JProgressBar bar = new JProgressBar();
        bar.setIndeterminate(true);
        JPanel content = new JPanel(new BorderLayout(0, 8));
        content.setBorder(BorderFactory.createEmptyBorder(16, 16, 16, 16));
        JLabel name = new JLabel(file.getFileName().toString());
        name.setFont(Ui.bold(name));
        content.add(name, BorderLayout.NORTH);
        content.add(status, BorderLayout.CENTER);
        content.add(bar, BorderLayout.SOUTH);
        progress.setContentPane(content);
        progress.setSize(420, 130);
        progress.setLocationRelativeTo(parent);
        progress.setVisible(true);

        Ui.background(() -> client.findByHash(FileKey.of(file)), found -> {
            if (found != null) {
                open(progress, client, found, exitWhenDone);
                return;
            }
            if (!Ui.confirm(progress, "Open in DMS",
                    "\"" + file.getFileName() + "\" is not in the DMS yet.\n\nUpload it now?")) {
                progress.dispose();
                finish(exitWhenDone, 0);
                return;
            }
            status.setText("Uploading…");
            Ui.background(() -> client.upload(file), uploaded -> open(progress, client, uploaded, exitWhenDone),
                    error -> fail(progress, dirs, error, exitWhenDone));
        }, error -> fail(progress, dirs, error, exitWhenDone));
    }

    private static void open(JDialog progress, DmsClient client, DmsClient.Document document, boolean exitWhenDone) {
        try {
            Ui.openInBrowser(client.documentPage(document.id()));
            progress.dispose();
            finish(exitWhenDone, 0);
        } catch (IOException e) {
            Ui.error(progress, "Open in DMS", "No browser could be started.\n" + client.documentPage(document.id()));
            progress.dispose();
            finish(exitWhenDone, 1);
        }
    }

    private static void fail(JDialog progress, AppDirs dirs, Throwable error, boolean exitWhenDone) {
        if (error instanceof DmsException.Unauthorized) {
            TokenStore.forCurrentUser(dirs).clear();
        }
        String message = error instanceof DmsException ? error.getMessage()
                : error instanceof IOException ? "The file cannot be read: " + error.getMessage()
                : String.valueOf(error);
        Ui.error(progress, "Open in DMS", message);
        progress.dispose();
        finish(exitWhenDone, 1);
    }

    private static void finish(boolean exit, int code) {
        if (exit) {
            System.exit(code);
        }
    }
}
