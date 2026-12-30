package vn.nhom06.sd.client.ui;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;

/** Một tin nhắn hoặc tệp trong khung trò chuyện, kèm trạng thái đếm ngược. */
final class MessageCard extends JPanel {
    private static final long serialVersionUID = 1L;

    private final JTextArea body = new JTextArea();
    private final JLabel status = Ui.plain(" ");
    private final JButton action = new JButton();
    private final long ttl;
    private boolean destroyed;

    MessageCard(String header, String text, long ttl, boolean mine) {
        super(new BorderLayout(8, 4));
        this.ttl = ttl;
        Color background = mine ? new Color(0xDCEBFF) : new Color(0xF1F1F1);
        setBackground(background);
        setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(4, mine ? 80 : 8, 4, mine ? 8 : 80, Color.WHITE),
                BorderFactory.createEmptyBorder(6, 10, 6, 10)));

        JLabel title = Ui.plain(header);
        title.setFont(title.getFont().deriveFont(Font.BOLD));
        add(title, BorderLayout.NORTH);

        body.setText(text);
        body.setEditable(false);
        body.setFocusable(false);      // không chọn/sao chép được (chỉ là rào cản nhẹ)
        body.setHighlighter(null);
        body.setLineWrap(true);
        body.setWrapStyleWord(true);
        body.setBackground(background);
        body.setFont(title.getFont().deriveFont(Font.PLAIN));
        add(body, BorderLayout.CENTER);

        status.setForeground(Color.DARK_GRAY);
        add(status, BorderLayout.SOUTH);
        action.setVisible(false);
        add(action, BorderLayout.EAST);
    }

    long ttl() { return ttl; }
    boolean destroyed() { return destroyed; }

    void setText(String text) {
        if (destroyed) return;
        body.setText(text);
        revalidate();
    }

    void setStatus(String text) {
        if (!destroyed) status.setText(text);
    }

    void setRemaining(long seconds) {
        setStatus("Tự hủy sau " + seconds + " giây");
    }

    /** Thay nút hành động; run = null thì ẩn nút. */
    void setAction(String label, Runnable run) {
        for (var l : action.getActionListeners()) action.removeActionListener(l);
        action.setVisible(run != null && !destroyed);
        if (run == null || destroyed) return;
        action.setText(label);
        action.setEnabled(true);
        action.addActionListener(e -> run.run());
        revalidate();
    }

    void setActionEnabled(boolean enabled) {
        action.setEnabled(enabled);
    }

    JButton actionButton() { return action; }

    /** Xóa nội dung khỏi giao diện; không giữ lại bản sao nào trong thẻ. */
    void destroy() {
        setAction(null, null);
        body.setText("Nội dung đã tự hủy");
        body.setForeground(Color.GRAY);
        body.setFont(body.getFont().deriveFont(Font.ITALIC));
        status.setText(" ");
        destroyed = true;
        revalidate();
        repaint();
    }

    @Override
    public Dimension getMaximumSize() {
        return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
    }
}
