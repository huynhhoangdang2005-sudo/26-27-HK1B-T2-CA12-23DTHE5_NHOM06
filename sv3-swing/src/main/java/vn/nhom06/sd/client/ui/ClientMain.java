package vn.nhom06.sd.client.ui;

import javax.swing.SwingUtilities;
import javax.swing.UIManager;

public final class ClientMain {
    private ClientMain() {}

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            try {
                UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
            } catch (ReflectiveOperationException | javax.swing.UnsupportedLookAndFeelException e) {
                // giữ giao diện mặc định
            }
            showLogin();
        });
    }

    static void showLogin() {
        new LoginFrame().setVisible(true);
    }
}
