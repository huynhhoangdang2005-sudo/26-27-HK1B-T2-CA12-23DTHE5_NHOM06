package vn.nhom06.sd.client.ui;

import javax.swing.JLabel;

/** Tiện ích giao diện. */
final class Ui {
    private Ui() {}

    /**
     * Nhãn chỉ hiển thị chữ thuần. Swing coi chuỗi bắt đầu bằng &lt;html&gt; là HTML,
     * nên chữ do người khác nhập (tên, tên tệp) phải tắt tính năng này.
     */
    static JLabel plain(String text) {
        JLabel label = new JLabel();
        label.putClientProperty("html.disable", Boolean.TRUE);
        label.setText(text);
        return label;
    }

    static String message(Throwable e) {
        return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
    }

    static String size(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format("%.1f KB", bytes / 1024.0);
        return String.format("%.1f MB", bytes / (1024.0 * 1024));
    }
}
