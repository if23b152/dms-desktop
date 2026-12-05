package dms.desktop.ui;

import dms.desktop.core.AppDirs;
import dms.desktop.core.DmsClient;
import dms.desktop.core.Settings;
import dms.desktop.core.TokenStore;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JTextField;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.util.Optional;

/**
 * Asks for the DMS address and a personal access token, tests the connection and stores both.
 */
public final class ConnectDialog extends JDialog {

    private final AppDirs dirs;
    private final TokenStore tokens;
    private final JTextField url = new JTextField(28);
    private final JPasswordField token = new JPasswordField(28);
    private final JLabel status = new JLabel(" ");
    private final JButton connect;
    private DmsClient result;

    private ConnectDialog(Component parent, AppDirs dirs) {
        super(parent == null ? null : javax.swing.SwingUtilities.getWindowAncestor(parent),
                "Connect to the DMS", ModalityType.APPLICATION_MODAL);
        this.dirs = dirs;
        this.tokens = TokenStore.forCurrentUser(dirs);
        url.setText(Settings.load(dirs).dmsUrl());

        JPanel form = new JPanel(new GridBagLayout());
        form.setBorder(BorderFactory.createEmptyBorder(16, 16, 8, 16));
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(4, 4, 4, 4);
        c.anchor = GridBagConstraints.WEST;
        c.gridx = 0;
        c.gridy = 0;
        form.add(new JLabel("DMS address"), c);
        c.gridx = 1;
        c.fill = GridBagConstraints.HORIZONTAL;
        form.add(url, c);
        c.gridx = 0;
        c.gridy = 1;
        c.fill = GridBagConstraints.NONE;
        form.add(new JLabel("Access token"), c);
        c.gridx = 1;
        c.fill = GridBagConstraints.HORIZONTAL;
        form.add(token, c);
        c.gridx = 1;
        c.gridy = 2;
        JLabel hint = new JLabel("<html>Create a token in the DMS web UI (POST /api/tokens).<br>"
                + "Stored " + (tokens.usesKeyring() ? "in your desktop keyring." : "in ~/.config/dms-desktop/token (only you can read it).")
                + "</html>");
        hint.setForeground(Ui.MUTED);
        form.add(hint, c);
        c.gridy = 3;
        form.add(status, c);

        connect = Ui.button("Connect", this::tryConnect);
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        buttons.add(Ui.button("Remove token", this::removeToken));
        buttons.add(Ui.button("Cancel", this::dispose));
        buttons.add(connect);

        setLayout(new BorderLayout());
        add(form, BorderLayout.CENTER);
        add(buttons, BorderLayout.SOUTH);
        getRootPane().setDefaultButton(connect);
        pack();
        setLocationRelativeTo(parent);
    }

    /**
     * Shows the dialog; returns a connected client or empty if the user cancelled.
     * With {@code exitOnClose} the app ends with the dialog (command {@code connect}).
     */
    public static Optional<DmsClient> show(Component parent, AppDirs dirs, boolean exitOnClose) {
        ConnectDialog d = new ConnectDialog(parent, dirs);
        d.setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        d.setVisible(true);
        if (exitOnClose) {
            System.exit(d.result == null ? 1 : 0);
        }
        return Optional.ofNullable(d.result);
    }

    /** A client from the saved settings and token, or the dialog if there is no token yet. */
    public static Optional<DmsClient> ensureConnected(Component parent, AppDirs dirs) {
        Optional<String> saved = TokenStore.forCurrentUser(dirs).load();
        if (saved.isPresent()) {
            return Optional.of(new DmsClient(Settings.load(dirs).dmsUrl(), saved.get()));
        }
        return show(parent, dirs, false);
    }

    private void tryConnect() {
        String address = url.getText().strip();
        String secret = new String(token.getPassword()).strip();
        if (address.isEmpty() || secret.isEmpty()) {
            status.setText("Enter the address and the token.");
            return;
        }
        DmsClient client;
        try {
            client = new DmsClient(address, secret);
        } catch (IllegalArgumentException e) {
            status.setText("That is not a valid address.");
            return;
        }
        connect.setEnabled(false);
        status.setText("Testing the connection…");
        Ui.background(client::currentUser, user -> {
            Settings.load(dirs).withDmsUrl(address).save(dirs);
            tokens.save(secret);
            result = client;
            dispose();
        }, error -> {
            connect.setEnabled(true);
            status.setText("<html>" + escape(error.getMessage()) + "</html>");
            pack();
        });
    }

    private void removeToken() {
        tokens.clear();
        token.setText("");
        status.setText("Token removed. Revoke it in the DMS as well if the device is lost.");
    }

    private static String escape(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;");
    }
}
