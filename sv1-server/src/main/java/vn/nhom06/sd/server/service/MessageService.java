package vn.nhom06.sd.server.service;

import vn.nhom06.sd.protocol.Packet;
import vn.nhom06.sd.protocol.PacketType;
import vn.nhom06.sd.server.db.MessageDao;
import vn.nhom06.sd.server.db.UserDao;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Chuyển tiếp tin nhắn và tệp, mở xem một lần, hủy và thông báo. */
public final class MessageService {
    private static final Logger LOG = Logger.getLogger(MessageService.class.getName());
    public static final int MIN_TTL = 5;
    public static final int MAX_TTL = 86_400;
    private static final int MAX_CONTENT = 64 * 1024;

    private final MessageDao messages;
    private final UserDao users;
    private final Outbox outbox;
    private ExpiryScheduler scheduler;

    public MessageService(MessageDao messages, UserDao users, Outbox outbox) {
        this.messages = messages;
        this.users = users;
        this.outbox = outbox;
    }

    /** Gọi một lần lúc khởi động: gắn bộ hẹn giờ và lập lịch lại các tin đã mở. */
    public void start(ExpiryScheduler s) throws SQLException {
        this.scheduler = s;
        for (MessageDao.Timer t : messages.openedTimers()) {
            scheduler.schedule(t.id(), t.expiresAtMs() - System.currentTimeMillis());
        }
    }

    /** TTL = 0 nghĩa là lưu trên Server, không tự hủy. */
    public void checkTarget(long sender, long recipient, long ttl) throws SQLException, RequestException {
        if ((ttl != 0 && ttl < MIN_TTL) || ttl > MAX_TTL) {
            throw new RequestException("BAD_REQUEST", "TTL phải bằng 0 (lưu Server) hoặc từ "
                    + MIN_TTL + " đến " + MAX_TTL + " giây");
        }
        if (recipient == sender || users.findById(recipient).isEmpty()) {
            throw new RequestException("NOT_FOUND", "Người nhận không hợp lệ");
        }
    }

    public String send(long sender, long recipient, long ttl, byte[] content)
            throws SQLException, RequestException {
        checkTarget(sender, recipient, ttl);
        if (content.length == 0 || content.length > MAX_CONTENT) {
            throw new RequestException("BAD_REQUEST", "Nội dung trống hoặc quá 64KB");
        }
        String id = UUID.randomUUID().toString();
        messages.insert(id, sender, recipient, "TEXT", content, null, 0, null, (int) ttl);
        outbox.send(recipient, newMessage(id, sender, (int) ttl, "TEXT", 0, null));
        return id;
    }

    /** Ghi nhận tệp đã tải lên đủ và đúng mã băm. envelope chứa tên tệp và khóa, đã mã hóa. */
    public String addFile(long sender, long recipient, long ttl, byte[] envelope,
                          String path, long size, String sha256) throws SQLException, RequestException {
        checkTarget(sender, recipient, ttl);
        String id = UUID.randomUUID().toString();
        messages.insert(id, sender, recipient, "FILE", envelope, path, size, sha256, (int) ttl);
        outbox.send(recipient, newMessage(id, sender, (int) ttl, "FILE", size, sha256));
        return id;
    }

    public MessageDao.StoredFile findFile(String messageId, long recipient)
            throws SQLException, RequestException {
        return messages.findFile(messageId, recipient).orElseThrow(MessageService::gone);
    }

    public Set<String> storedFilePaths() throws SQLException {
        return messages.filePaths();
    }

    public Packet open(long userId, String messageId, int requestId) throws SQLException, RequestException {
        MessageDao.Opened m = messages.open(messageId, userId).orElseThrow(MessageService::gone);
        long remaining = m.expiresAtMs() == 0 ? 0 : m.expiresAtMs() - System.currentTimeMillis();
        if (m.expiresAtMs() != 0) scheduler.schedule(messageId, remaining);
        if (userId != m.senderId()) notifyUser(m.senderId(), PacketType.SEEN, messageId);
        // Gửi TTL còn lại (giây), không gửi giờ tuyệt đối để tránh lệch đồng hồ.
        return new Packet(PacketType.MESSAGE_CONTENT, requestId)
                .put("messageId", messageId)
                .put("from", m.senderId())
                .put("kind", m.kind())
                .put("ttl", Math.max(0, (remaining + 999) / 1000))
                .body(m.content());
    }

    public void destroy(String messageId) throws SQLException {
        var destroyed = messages.destroy(messageId);
        if (destroyed.isEmpty()) return;
        MessageDao.Destroyed d = destroyed.get();
        if (d.filePath() != null) {
            try {
            Path dir = Path.of(System.getenv().getOrDefault("SD_FILE_DIR", "server-files"));
            Files.deleteIfExists(dir.resolve(d.filePath()).normalize());
            } catch (IOException e) {
                // Bản ghi đã xóa; tệp còn sót sẽ được dọn khi Server khởi động lại.
                LOG.log(Level.WARNING, "Cannot delete file of message " + messageId, e);
            }
        }
        notifyUser(d.senderId(), PacketType.EXPIRED, messageId);
        notifyUser(d.recipientId(), PacketType.EXPIRED, messageId);
    }

    /** Sau khi đăng nhập: gửi tin chưa mở và các thông báo đã lỡ. */
    public void deliverPending(long userId, Consumer<Packet> to) throws SQLException {
        for (MessageDao.Pending p : messages.pendingFor(userId)) {
            to.accept(newMessage(p.id(), p.senderId(), p.ttl(), p.kind(), p.fileSize(), p.sha256()));
        }
        for (MessageDao.Notice n : messages.pendingNotices(userId)) {
            to.accept(new Packet(PacketType.valueOf(n.type()), 0).put("messageId", n.messageId()));
        }
    }

    public void deliverHistory(long userId, Consumer<Packet> to) throws SQLException {
        for (MessageDao.History h : messages.historyFor(userId)) {
            Packet p = new Packet(PacketType.HISTORY, 0)
                    .put("messageId", h.id()).put("from", h.senderId()).put("to", h.recipientId())
                    .put("ttl", h.ttl()).put("kind", h.kind())
                    .put("mine", h.senderId() == userId).put("opened", h.opened());
            if ("FILE".equals(h.kind())) p.put("size", h.fileSize()).put("sha256", h.sha256());
            to.accept(p);
        }
    }

    public void acknowledgeNotice(long userId, String type, String messageId) throws SQLException {
        messages.acknowledgeNotice(userId, type, messageId);
    }

    private void notifyUser(long userId, PacketType type, String messageId) {
        if (outbox.send(userId, new Packet(type, 0).put("messageId", messageId))) return;
        try {
            messages.addNotice(userId, type.name(), messageId);
        } catch (SQLException e) {
            // Lỗi lưu thông báo không được làm hỏng thao tác mở hoặc hủy đã hoàn tất.
            LOG.log(Level.WARNING, "Cannot store notice for user " + userId, e);
        }
    }

    private static RequestException gone() {
        return new RequestException("NOT_FOUND", "Tin không tồn tại, đã xem hoặc đã hủy");
    }

    private static Packet newMessage(String id, long from, int ttl, String kind, long size, String sha256) {
        Packet p = new Packet(PacketType.NEW_MESSAGE, 0)
                .put("messageId", id).put("from", from).put("ttl", ttl).put("kind", kind);
        if (sha256 != null) p.put("size", size).put("sha256", sha256);
        return p;
    }
}
