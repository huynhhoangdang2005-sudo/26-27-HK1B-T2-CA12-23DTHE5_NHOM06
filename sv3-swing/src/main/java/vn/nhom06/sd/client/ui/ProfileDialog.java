package vn.nhom06.sd.client.ui;

import vn.nhom06.sd.client.app.ChatClient;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JTextField;
import javax.swing.SwingWorker;
import java.awt.GridLayout;
import java.util.Arrays;
import java.util.concurrent.ExecutionException;

/** Sửa tên hiển thị và đổi mật khẩu. */
final class ProfileDialog extends JDialog {
    private static final long serialVersionUID = 1L;

    final JTextField name = new JTextField(20);
    final JPasswordField oldPassword = new JPasswordField();
    final JPasswordField newPassword = new JPasswordField();
    final JPasswordField confirm = new JPasswordField();
    final JButton save = new JButton("Lưu");
    final JLabel status = Ui.plain(" ");

    ProfileDialog(JFrame owner, ChatClient client) {
        super(owner, "Hồ sơ của tôi", true);
        name.setText(client.displayName());
        JPanel form = new JPanel(new GridLayout(0, 2, 6, 6));
        form.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        form.add(new JLabel("Tên hiển thị"));
        form.add(name);
        form.add(new JLabel("Mật khẩu cũ"));
        form.add(oldPassword);
        form.add(new JLabel("Mật khẩu mới (bỏ trống nếu giữ)"));
        form.add(newPassword);
        form.add(new JLabel("Nhập lại mật khẩu mới"));
        form.add(confirm);
        form.add(status);
        form.add(save);
        add(form);
        save.addActionListener(e -> save(client));
        pack();
        setLocationRelativeTo(owner);
    }

    private void save(ChatClient client) {
        char[] next = newPassword.getPassword();
        if (!Arrays.equals(next, confirm.getPassword())) {
            status.setText("Mật khẩu nhập lại không khớp");
            return;
        }
        String newName = name.getText();
        char[] old = oldPassword.getPassword();
        save.setEnabled(false);
        new SwingWorker<Void, Void>() {
            @Override
            protected Void doInBackground() throws Exception {
                client.updateProfile(newName, old, next.length == 0 ? null : next);
                return null;
            }

            @Override
            protected void done() {
                try {
                    get();
                    dispose();
                } catch (ExecutionException e) {
                    status.setText(Ui.message(e.getCause()));
                    status.setToolTipText(status.getText());
                    save.setEnabled(true);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        }.execute();
    }
}
