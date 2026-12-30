package vn.nhom06.sd.client.ui;

import vn.nhom06.sd.client.app.ChatClient;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JTextField;
import javax.swing.SwingWorker;
import java.awt.BorderLayout;
import java.awt.GridLayout;
import java.util.concurrent.ExecutionException;

/** Màn hình đăng nhập và đăng ký. */
final class LoginFrame extends JFrame {
    private static final long serialVersionUID = 1L;

    final JTextField host = new JTextField("127.0.0.1", 18);
    final JTextField port = new JTextField("5555");
    final JCheckBox tls = new JCheckBox("Kết nối TLS");
    final JTextField username = new JTextField();
    final JPasswordField password = new JPasswordField();
    final JTextField displayName = new JTextField();
    final JButton loginButton = new JButton("Đăng nhập");
    final JButton registerButton = new JButton("Đăng ký");
    final JLabel status = Ui.plain(" ");

    LoginFrame() {
        super("Đăng nhập - Tin nhắn tự hủy");
        JPanel form = new JPanel(new GridLayout(0, 2, 6, 6));
        form.add(new JLabel("Địa chỉ Server"));
        form.add(host);
        form.add(new JLabel("Cổng"));
        form.add(port);
        form.add(new JLabel(""));
        form.add(tls);
        form.add(new JLabel("Tên đăng nhập"));
        form.add(username);
        form.add(new JLabel("Mật khẩu"));
        form.add(password);
        form.add(new JLabel("Tên hiển thị (khi đăng ký)"));
        form.add(displayName);
        form.add(registerButton);
        form.add(loginButton);
        JPanel root = new JPanel(new BorderLayout(0, 8));
        root.setBorder(BorderFactory.createEmptyBorder(16, 16, 12, 16));
        root.add(form, BorderLayout.CENTER);
        root.add(status, BorderLayout.SOUTH);
        add(root);
        getRootPane().setDefaultButton(loginButton);
        loginButton.addActionListener(e -> connect(false));
        registerButton.addActionListener(e -> connect(true));
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        pack();
        setLocationRelativeTo(null);
    }

    private void connect(boolean register) {
        String server = host.getText().strip();
        String user = username.getText().strip();
        String name = displayName.getText().isBlank() ? user : displayName.getText();
        char[] pass = password.getPassword();
        boolean secure = tls.isSelected();
        int portNumber;
        try {
            portNumber = Integer.parseInt(port.getText().strip());
        } catch (NumberFormatException e) {
            status.setText("Cổng phải là số");
            return;
        }
        setBusy(true);
        status.setText("Đang kết nối…");
        new SwingWorker<ChatClient, Void>() {
            @Override
            protected ChatClient doInBackground() throws Exception {
                ChatClient client = new ChatClient(server, portNumber, secure);
                try {
                    if (register) client.register(user, pass, name);
                    client.login(user, pass);
                    return client;
                } catch (Exception e) {
                    client.close();
                    throw e;
                }
            }

            @Override
            protected void done() {
                try {
                    ChatClient client = get();
                    try {
                        new MainFrame(client).setVisible(true);
                        dispose();
                    } catch (java.io.IOException e) {
                        client.close();
                        fail(e);
                    }
                } catch (ExecutionException e) {
                    fail(e.getCause());
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        }.execute();
    }

    private void fail(Throwable e) {
        status.setText(Ui.message(e));
        status.setToolTipText(status.getText());
        setBusy(false);
    }

    private void setBusy(boolean busy) {
        loginButton.setEnabled(!busy);
        registerButton.setEnabled(!busy);
    }
}
