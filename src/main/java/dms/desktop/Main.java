package dms.desktop;

import dms.desktop.core.AppDirs;
import dms.desktop.ui.ConnectDialog;
import dms.desktop.ui.NotesWindow;
import dms.desktop.ui.OpenInDms;
import dms.desktop.ui.PreviewWindow;
import dms.desktop.ui.ReaderWindow;
import dms.desktop.ui.Ui;

import javax.swing.JFileChooser;
import javax.swing.SwingUtilities;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** Command line entry point; the file manager integration calls these commands. */
public final class Main {

    static final String USAGE = """
            dms-desktop – document system client for the Linux desktop

              dms-desktop preview <file.pdf>   pages, note and actions in one window
              dms-desktop reader  <file.pdf>   fast reader (RSVP)
              dms-desktop notes   <file.pdf>   note for this document, can be shared to the DMS
              dms-desktop open    <file.pdf>   open in the DMS, upload if needed
              dms-desktop connect              DMS address and access token
              dms-desktop --version
            """;

    private Main() {
    }

    public static void main(String[] args) {
        String command = args.length > 0 ? args[0] : "";
        if (command.equals("--version") || command.equals("-V")) {
            System.out.println("dms-desktop " + version());
            System.exit(0);
        }
        if (command.equals("--help") || command.equals("-h") || command.isEmpty()) {
            System.out.print(USAGE);
            System.exit(command.isEmpty() ? 2 : 0);
        }
        if (!List.of("preview", "reader", "notes", "open", "connect").contains(command)) {
            System.err.print(USAGE);
            System.exit(2);
        }
        Path file = null;
        if (!command.equals("connect") && args.length >= 2) {
            file = Path.of(stripFileUri(args[1])).toAbsolutePath().normalize();
            if (!Files.isRegularFile(file)) {
                System.err.println("Not a file: " + file);
                System.exit(1);
            }
        }

        AppDirs dirs = AppDirs.forCurrentUser();
        Path chosen = file;
        SwingUtilities.invokeLater(() -> {
            Ui.init();
            // Started from the application menu without a file: ask for one
            Path target = chosen != null || command.equals("connect") ? chosen : choosePdf();
            switch (command) {
                case "preview" -> new PreviewWindow(target, dirs).setVisible(true);
                case "reader" -> new ReaderWindow(target, dirs).setVisible(true);
                case "notes" -> new NotesWindow(target, dirs).setVisible(true);
                case "open" -> OpenInDms.run(null, target, dirs, true);
                case "connect" -> ConnectDialog.show(null, dirs, true);
                default -> throw new IllegalStateException(command);
            }
        });
    }

    private static Path choosePdf() {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Choose a PDF");
        chooser.setFileFilter(new FileNameExtensionFilter("PDF documents", "pdf"));
        if (chooser.showOpenDialog(null) != JFileChooser.APPROVE_OPTION) {
            System.exit(0);
        }
        return chooser.getSelectedFile().toPath().toAbsolutePath();
    }

    /** From the jar manifest; "dev" when run from the IDE or from classes. */
    static String version() {
        String v = Main.class.getPackage().getImplementationVersion();
        return v == null ? "dev" : v;
    }

    /** File managers sometimes pass file:// URIs instead of paths (%u in .desktop files). */
    static String stripFileUri(String arg) {
        if (arg.startsWith("file://")) {
            return java.net.URI.create(arg).getPath();
        }
        return arg;
    }
}
