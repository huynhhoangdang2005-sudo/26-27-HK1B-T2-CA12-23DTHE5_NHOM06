package vn.nhom06.sd.client.ui;

import vn.nhom06.sd.client.app.ChatClient;
import vn.nhom06.sd.client.app.ChatClient.Incoming;
import vn.nhom06.sd.client.app.ChatClient.User;
import vn.nhom06.sd.protocol.ServerErrorException;
import vn.nhom06.sd.tuhuy.client.Countdown;
import vn.nhom06.sd.tuhuy.client.Progress;
import vn.nhom06.sd.tuhuy.client.TempStore;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JScrollBar;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Toolkit;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Cửa sổ chính. Mọi dữ liệu giao diện chỉ được đụng tới trên luồng Swing (EDT). */
final class MainFrame extends JFrame implements ChatClient.Events {
    private static final long serialVersionUID = 1L;
    private static final Set<String> SAFE_TYPES = Set.of("txt", "pdf", "png", "jpg", "jpeg", "gif", "bmp",
            "docx", "xlsx", "pptx", "odt", "csv", "mp3", "mp4", "wav");

    private record Ttl(String label, long seconds) {
        @Override
        public String toString() { return label; }
    }

    private interface Task<T> {
        T run() throws Exception;
    }

    private final transient ChatClient client;
    private final transient TempStore temp;
    private final transient Countdown countdown;
    private final transient ExecutorService background = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "client-worker");
        t.setDaemon(true);
        return t;
    });

    private final Map<Long, User> users = new LinkedHashMap<>();
    private final Map<Long, ChatPanel> chats = new HashMap<>();
    private final Map<Long, Integer> unread = new HashMap<>();
    private final Map<String, MessageCard> cards = new HashMap<>();
    private final Set<String> seenEarly = new HashSet<>();      // SEEN đến trước khi có thẻ
    private final Set<String> expiredEarly = new HashSet<>();   // EXPIRED đến trước khi có thẻ

    private final DefaultListModel<User> listModel = new DefaultListModel<>();
    final JList<User> userList = new JList<>(listModel);
    final JTextField search = new JTextField();
    final JTextField input = new JTextField();
    final JComboBox<Ttl> ttlBox = new JComboBox<>(new Ttl[]{new Ttl("10 giây", 10), new Ttl("30 giây", 30),
            new Ttl("1 phút", 60), new Ttl("5 phút", 300), new Ttl("1 giờ", 3600), new Ttl("1 ngày", 86400)});
    final JButton sendButton = new JButton("Gửi");
    final JButton fileButton = new JButton("Gửi tệp…");
    private final JLabel chatTitle = Ui.plain("Chọn người để trò chuyện");
    private final JScrollPane chatScroll = new JScrollPane(new ChatPanel());
    private final JProgressBar progress = new JProgressBar(0, 1000);
    final JLabel status = Ui.plain(" ");

    private long selected = -1;
    private int transfers;
    private boolean closed;

    MainFrame(ChatClient client) throws IOException {
        super("Tin nhắn tự hủy - " + client.username());
        this.client = client;
        this.temp = new TempStore();
        this.countdown = new Countdown(new Countdown.Listener() {
            @Override
            public void tick(String id, long left) {
                onUi(() -> {
                    MessageCard card = cards.get(id);
                    if (card != null) card.setRemaining(left);
                });
            }

            @Override
            public void expired(String id) {
                onUi(() -> destroy(id));
            }
        });
        build();
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(WindowEvent e) {
                shutdown();
            }
        });
        run(client::users, list -> {
            list.forEach(u -> users.put(u.id(), u));
            refreshList();
            client.listen(this);   // tin chờ sẵn chỉ xử lý sau khi đã có danh sách
        });
    }

    private void build() {
        JPanel left = new JPanel(new BorderLayout(4, 4));
        left.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 4));
        left.setPreferredSize(new Dimension(230, 0));
        JPanel searchRow = new JPanel(new BorderLayout(4, 0));
        searchRow.add(new JLabel("Tìm:"), BorderLayout.WEST);
        searchRow.add(search, BorderLayout.CENTER);
        left.add(searchRow, BorderLayout.NORTH);
        userList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        userList.setCellRenderer(new UserRenderer());
        userList.addListSelectionListener(e -> {
            User u = userList.getSelectedValue();
            if (!e.getValueIsAdjusting() && u != null) select(u.id());
        });
        left.add(new JScrollPane(userList), BorderLayout.CENTER);
        JButton profile = new JButton("Hồ sơ của tôi");
        profile.addActionListener(e -> new ProfileDialog(this, client).setVisible(true));
        left.add(profile, BorderLayout.SOUTH);
        search.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { refreshList(); }
            @Override public void removeUpdate(DocumentEvent e) { refreshList(); }
            @Override public void changedUpdate(DocumentEvent e) { refreshList(); }
        });

        chatTitle.setFont(chatTitle.getFont().deriveFont(Font.BOLD, 15f));
        JPanel center = new JPanel(new BorderLayout(4, 4));
        center.setBorder(BorderFactory.createEmptyBorder(8, 4, 8, 8));
        center.add(chatTitle, BorderLayout.NORTH);
        center.add(chatScroll, BorderLayout.CENTER);

        JPanel row = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        row.add(new JLabel("Tự hủy sau:"));
        ttlBox.setSelectedIndex(1);
        row.add(ttlBox);
        row.add(sendButton);
        row.add(fileButton);
        JPanel compose = new JPanel(new BorderLayout(4, 4));
        compose.add(input, BorderLayout.CENTER);
        compose.add(row, BorderLayout.EAST);

        progress.setVisible(false);
        progress.setStringPainted(true);
        JLabel warning = new JLabel("Lưu ý: ứng dụng không ngăn được chụp màn hình hoặc sao chép trước khi tự hủy.");
        warning.setForeground(new Color(0x8A5300));
        warning.setFont(warning.getFont().deriveFont(11f));
        Box bottom = Box.createVerticalBox();
        for (var c : new javax.swing.JComponent[]{compose, progress, status, warning}) {
            c.setAlignmentX(Component.LEFT_ALIGNMENT);
            bottom.add(c);
            bottom.add(Box.createVerticalStrut(3));
        }
        center.add(bottom, BorderLayout.SOUTH);

        input.addActionListener(e -> sendText());
        sendButton.addActionListener(e -> sendText());
        fileButton.addActionListener(e -> chooseFile());
        setComposeEnabled(false);

        add(left, BorderLayout.WEST);
        add(center, BorderLayout.CENTER);
        setSize(920, 620);
        setLocationByPlatform(true);
    }

    // ---------- Danh sách người dùng ----------

    private void refreshList() {
        String q = search.getText().strip().toLowerCase(Locale.ROOT);
        long keep = selected;
        listModel.clear();
        for (User u : List.copyOf(users.values())) {
            if (q.isEmpty() || u.username().toLowerCase(Locale.ROOT).contains(q)
                    || u.displayName().toLowerCase(Locale.ROOT).contains(q)) {
                listModel.addElement(u);
                if (u.id() == keep) userList.setSelectedIndex(listModel.size() - 1);
            }
        }
    }

    private void select(long userId) {
        selected = userId;
        unread.remove(userId);
        User u = users.get(userId);
        chatTitle.setText(u.displayName() + " (@" + u.username() + ")");
        chatScroll.setViewportView(chat(userId));
        setComposeEnabled(true);
        userList.repaint();
    }

    private void setComposeEnabled(boolean enabled) {
        input.setEnabled(enabled);
        sendButton.setEnabled(enabled);
        fileButton.setEnabled(enabled);
    }

    private ChatPanel chat(long userId) {
        return chats.computeIfAbsent(userId, id -> new ChatPanel());
    }

    private String nameOf(long userId) {
        User u = users.get(userId);
        return u == null ? "Người dùng #" + userId : u.displayName();
    }

    private final class UserRenderer extends DefaultListCellRenderer {
        private static final long serialVersionUID = 1L;

        UserRenderer() {
            putClientProperty("html.disable", Boolean.TRUE);
        }

        @Override
        public Component getListCellRendererComponent(JList<?> list, Object value, int index,
                                                      boolean isSelected, boolean focus) {
            super.getListCellRendererComponent(list, value, index, isSelected, focus);
            User u = (User) value;
            int count = unread.getOrDefault(u.id(), 0);
            setText((u.online() ? "● " : "○ ") + u.displayName() + " (@" + u.username() + ")"
                    + (count > 0 ? "  [" + count + " mới]" : ""));
            if (!isSelected) setForeground(u.online() ? new Color(0x1B7F3B) : Color.GRAY);
            return this;
        }
    }

    // ---------- Gửi ----------

    void sendText() {
        String text = input.getText().strip();
        long to = selected;
        if (text.isEmpty() || to < 0) return;
        if (text.length() > 8000) {
            status.setText("Tin nhắn tối đa 8000 ký tự");
            return;
        }
        long ttl = ((Ttl) ttlBox.getSelectedItem()).seconds();
        input.setText("");
        run(() -> client.sendText(to, text, ttl), id -> {
            MessageCard card = new MessageCard("Bạn", text, ttl, true);
            card.setStatus("Đã gửi, chưa được xem");
            addCard(to, id, card);
        });
    }

    private void chooseFile() {
        JFileChooser chooser = new JFileChooser();
        if (selected >= 0 && chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            sendFile(chooser.getSelectedFile().toPath());
        }
    }

    void sendFile(Path file) {
        long to = selected;
        if (to < 0) return;
        long ttl = ((Ttl) ttlBox.getSelectedItem()).seconds();
        String name = file.getFileName().toString();
        transfer(bar -> client.sendFile(to, file, ttl, bar), id -> {
            MessageCard card = new MessageCard("Bạn", "Tệp: " + name, ttl, true);
            card.setStatus("Đã gửi, chưa được xem");
            addCard(to, id, card);
        }, e -> status.setText("Không gửi được tệp: " + Ui.message(e)));
    }

    // ---------- Sự kiện từ Server (gọi từ luồng mạng) ----------

    @Override
    public void onUser(User user) {
        onUi(() -> {
            users.put(user.id(), user);
            refreshList();
            if (user.id() == selected) chatTitle.setText(user.displayName() + " (@" + user.username() + ")");
        });
    }

    @Override
    public void onMessage(Incoming m) {
        onUi(() -> {
            if (cards.containsKey(m.messageId())) return;   // Server có thể gửi lặp lúc đăng nhập
            String what = m.file() ? "Tệp mới, " + Ui.size(m.size()) + " (chưa mở)" : "Tin nhắn mới (chưa mở)";
            MessageCard card = new MessageCard(nameOf(m.from()), what, m.ttl(), false);
            card.setStatus("Tự hủy sau " + m.ttl() + " giây kể từ khi mở, chỉ xem được một lần");
            card.setAction(m.file() ? "Nhận tệp" : "Xem", () -> openMessage(m, card));
            addCard(m.from(), m.messageId(), card);
            if (m.from() != selected) unread.merge(m.from(), 1, Integer::sum);
            status.setText("Có nội dung mới từ " + nameOf(m.from()));
            userList.repaint();
            Toolkit.getDefaultToolkit().beep();
        });
    }

    @Override
    public void onSeen(String id) {
        onUi(() -> {
            MessageCard card = cards.get(id);
            if (card == null) {
                seenEarly.add(id);
                return;
            }
            countdown.start(id, card.ttl());
            status.setText("Người nhận đã xem tin của bạn");
        });
    }

    @Override
    public void onExpired(String id) {
        onUi(() -> {
            if (cards.containsKey(id)) {
                destroy(id);
                status.setText("Một nội dung đã tự hủy");
            } else {
                expiredEarly.add(id);
            }
        });
    }

    @Override
    public void onDisconnected() {
        onUi(() -> {
            shutdown();   // xóa nội dung và tệp tạm trước khi báo
            dispose();
            JOptionPane.showMessageDialog(null,
                    "Mất kết nối tới Server, hoặc tài khoản đã đăng nhập ở nơi khác.");
            ClientMain.showLogin();
        });
    }

    // ---------- Nhận và hủy ----------

    private void openMessage(Incoming m, MessageCard card) {
        card.setActionEnabled(false);
        if (!m.file()) {
            run(() -> client.openText(m), opened -> {
                if (card.destroyed()) return;
                card.setText(opened.text());
                card.setAction(null, null);
                countdown.start(m.messageId(), opened.ttl());
            }, e -> openFailed(m, card, e));
            return;
        }
        transfer(bar -> client.openFile(m, temp, bar), opened -> {
            if (card.destroyed()) {
                temp.delete(m.messageId());
                return;
            }
            Path path = opened.path();
            card.setText("Tệp: " + path.getFileName());
            card.setAction("Mở", () -> openExternally(path));
            countdown.start(m.messageId(), opened.ttl());
        }, e -> openFailed(m, card, e));
    }

    private void openFailed(Incoming m, MessageCard card, Exception e) {
        if (e instanceof ServerErrorException s && "NOT_FOUND".equals(s.code())) {
            destroy(m.messageId());
        } else {
            card.setActionEnabled(true);
        }
        status.setText("Không mở được: " + Ui.message(e));
    }

    /** Chỉ mở trực tiếp loại tệp an toàn; loại khác thì mở thư mục chứa để tránh chạy nhầm mã. */
    private void openExternally(Path file) {
        String name = file.getFileName().toString();
        String ext = name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
        Path target = SAFE_TYPES.contains(ext) ? file : file.getParent();
        background.execute(() -> {
            try {
                if (!Files.exists(target)) return;
                Desktop.getDesktop().open(target.toFile());
            } catch (IOException | UnsupportedOperationException e) {
                onUi(() -> status.setText("Không mở được. Tệp nằm tại: " + file));
            }
        });
    }

    private void addCard(long userId, String id, MessageCard card) {
        cards.put(id, card);
        ChatPanel panel = chat(userId);
        panel.add(card);
        panel.revalidate();
        panel.repaint();
        if (expiredEarly.remove(id)) {
            destroy(id);
        } else if (seenEarly.remove(id)) {
            countdown.start(id, card.ttl());
        }
        if (userId == selected) {
            SwingUtilities.invokeLater(() -> {
                JScrollBar bar = chatScroll.getVerticalScrollBar();
                bar.setValue(bar.getMaximum());
            });
        }
    }

    /** Hủy phía Client: dừng đếm, xóa tệp tạm, xóa nội dung khỏi giao diện. */
    private void destroy(String id) {
        countdown.cancel(id);
        temp.delete(id);
        MessageCard card = cards.get(id);
        if (card != null && !card.destroyed()) card.destroy();
    }

    MessageCard card(String id) { return cards.get(id); }

    Set<String> cardIds() { return cards.keySet(); }

    // ---------- Chạy nền ----------

    private interface Done<T> {
        void accept(T value);
    }

    private interface Failed {
        void accept(Exception e);
    }

    private <T> void run(Task<T> task, Done<T> done) {
        run(task, done, e -> status.setText("Lỗi: " + Ui.message(e)));
    }

    /** Gọi mạng ở luồng nền để giao diện không bị treo. */
    private <T> void run(Task<T> task, Done<T> done, Failed failed) {
        background.execute(() -> {
            try {
                T value = task.run();
                onUi(() -> done.accept(value));
            } catch (Exception e) {
                onUi(() -> failed.accept(e));
            }
        });
    }

    private interface Transfer<T> {
        T run(Progress progress) throws Exception;
    }

    private <T> void transfer(Transfer<T> task, Done<T> done, Failed failed) {
        transfers++;
        progress.setValue(0);
        progress.setVisible(true);
        Progress bar = (n, total) -> onUi(() -> progress.setValue((int) (n * 1000 / total)));
        run(() -> task.run(bar), value -> {
            finishTransfer();
            done.accept(value);
        }, e -> {
            finishTransfer();
            failed.accept(e);
        });
    }

    private void finishTransfer() {
        if (--transfers == 0) progress.setVisible(false);
    }

    private void onUi(Runnable r) {
        SwingUtilities.invokeLater(() -> {
            if (!closed) r.run();
        });
    }

    private void shutdown() {
        if (closed) return;
        closed = true;
        countdown.close();
        client.close();
        background.shutdownNow();
        temp.close();
    }
}
