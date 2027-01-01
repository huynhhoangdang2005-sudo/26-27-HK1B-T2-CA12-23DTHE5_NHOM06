package vn.nhom06.sd.server.db;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

public final class MessageDao {
    public record Pending(String id, long senderId, int ttl, String kind, long fileSize, String sha256) {}
    public record Opened(long senderId, String kind, byte[] content, long expiresAtMs) {}
    public record Destroyed(long senderId, long recipientId, String filePath) {}
    public record StoredFile(String path, long size) {}
    public record Timer(String id, long expiresAtMs) {}
    public record Notice(String type, String messageId) {}
    public record History(String id, long senderId, long recipientId, int ttl,
                          String kind, long fileSize, String sha256, boolean opened) {}

    private final Database db;

    public MessageDao(Database db) {
        this.db = db;
    }

    /** filePath, sha256 = null và fileSize = 0 với tin chữ. */
    public void insert(String id, long sender, long recipient, String kind, byte[] content,
                       String filePath, long fileSize, String sha256, int ttl) throws SQLException {
        db.query(c -> {
            try (PreparedStatement s = c.prepareStatement(
                    "INSERT INTO messages(id,sender_id,recipient_id,kind,content,file_path,file_size,"
                    + "sha256,ttl_seconds,created_at_ms) VALUES(?,?,?,?,?,?,?,?,?,?)")) {
                s.setString(1, id);
                s.setLong(2, sender);
                s.setLong(3, recipient);
                s.setString(4, kind);
                s.setBytes(5, content);
                s.setString(6, filePath);
                s.setLong(7, fileSize);
                s.setString(8, sha256);
                s.setInt(9, ttl);
                s.setLong(10, System.currentTimeMillis());
                return s.executeUpdate();
            }
        });
    }

    public List<Pending> pendingFor(long recipient) throws SQLException {
        return db.query(c -> {
            try (PreparedStatement s = c.prepareStatement(
                    "SELECT id,sender_id,ttl_seconds,kind,file_size,sha256 FROM messages "
                    + "WHERE recipient_id=? AND opened_at_ms IS NULL ORDER BY created_at_ms")) {
                s.setLong(1, recipient);
                try (ResultSet r = s.executeQuery()) {
                    List<Pending> list = new ArrayList<>();
                    while (r.next()) {
                        list.add(new Pending(r.getString(1), r.getLong(2), r.getInt(3), r.getString(4),
                                r.getLong(5), r.getString(6)));
                    }
                    return list;
                }
            }
        });
    }

    public List<History> historyFor(long userId) throws SQLException {
        return db.query(c -> {
            try (PreparedStatement s = c.prepareStatement(
                    "SELECT id,sender_id,recipient_id,ttl_seconds,kind,file_size,sha256,opened_at_ms "
                    + "FROM messages WHERE sender_id=? OR recipient_id=? ORDER BY created_at_ms")) {
                s.setLong(1, userId);
                s.setLong(2, userId);
                try (ResultSet r = s.executeQuery()) {
                    List<History> list = new ArrayList<>();
                    while (r.next()) list.add(new History(r.getString(1), r.getLong(2), r.getLong(3),
                            r.getInt(4), r.getString(5), r.getLong(6), r.getString(7), r.getObject(8) != null));
                    return list;
                }
            }
        });
    }

    /** Tệp chưa mở, chỉ trả về cho đúng người nhận. */
    public Optional<StoredFile> findFile(String id, long recipient) throws SQLException {
        return db.query(c -> {
            try (PreparedStatement s = c.prepareStatement(
                    "SELECT file_path,file_size FROM messages "
                    + "WHERE id=? AND kind='FILE' AND "
                    + "(sender_id=? OR (recipient_id=? AND (opened_at_ms IS NULL OR ttl_seconds=0)))")) {
                s.setString(1, id);
                s.setLong(2, recipient);
                s.setLong(3, recipient);
                try (ResultSet r = s.executeQuery()) {
                    return r.next() ? Optional.of(new StoredFile(r.getString(1), r.getLong(2)))
                            : Optional.empty();
                }
            }
        });
    }

    public Set<String> filePaths() throws SQLException {
        return db.query(c -> {
            try (PreparedStatement s = c.prepareStatement(
                    "SELECT file_path FROM messages WHERE file_path IS NOT NULL");
                 ResultSet r = s.executeQuery()) {
                Set<String> paths = new HashSet<>();
                while (r.next()) paths.add(r.getString(1));
                return paths;
            }
        });
    }

    /** TTL=0 cho phép mở lại; các tin tự hủy vẫn chỉ mở một lần. */
    public Optional<Opened> open(String id, long recipient) throws SQLException {
        return db.transaction(c -> {
            long sender;
            String kind;
            byte[] content;
            int ttl;
            try (PreparedStatement s = c.prepareStatement(
                    "SELECT sender_id,kind,content,ttl_seconds FROM messages "
                    + "WHERE id=? AND "
                    + "(sender_id=? OR (recipient_id=? AND (opened_at_ms IS NULL OR ttl_seconds=0))) FOR UPDATE")) {
                s.setString(1, id);
                s.setLong(2, recipient);
                s.setLong(3, recipient);
                try (ResultSet r = s.executeQuery()) {
                    if (!r.next()) return Optional.empty();
                    sender = r.getLong(1);
                    kind = r.getString(2);
                    content = r.getBytes(3);
                    ttl = r.getInt(4);
                }
            }
            long now = System.currentTimeMillis();
            long expires = ttl == 0 ? 0 : now + ttl * 1000L;
            try (PreparedStatement s = c.prepareStatement(
                    "UPDATE messages SET opened_at_ms=?, expires_at_ms=? WHERE id=?")) {
                s.setLong(1, now);
                if (expires == 0) s.setNull(2, Types.BIGINT);
                else s.setLong(2, expires);
                s.setString(3, id);
                s.executeUpdate();
            }
            return Optional.of(new Opened(sender, kind, content, expires));
        });
    }

    /** Xóa bản ghi và ghi nhật ký trong cùng một giao dịch. Rỗng nếu đã xóa trước đó. */
    public Optional<Destroyed> destroy(String id) throws SQLException {
        return db.transaction(c -> {
            Destroyed d;
            try (PreparedStatement s = c.prepareStatement(
                    "SELECT sender_id,recipient_id,file_path FROM messages WHERE id=? FOR UPDATE")) {
                s.setString(1, id);
                try (ResultSet r = s.executeQuery()) {
                    if (!r.next()) return Optional.empty();
                    d = new Destroyed(r.getLong(1), r.getLong(2), r.getString(3));
                }
            }
            try (PreparedStatement s = c.prepareStatement("DELETE FROM messages WHERE id=?")) {
                s.setString(1, id);
                s.executeUpdate();
            }
            try (PreparedStatement s = c.prepareStatement(
                    "INSERT INTO destroy_log(message_id,destroyed_at_ms) VALUES(?,?)")) {
                s.setString(1, id);
                s.setLong(2, System.currentTimeMillis());
                s.executeUpdate();
            }
            return Optional.of(d);
        });
    }

    /** Các tin đã mở, dùng để lập lịch lại sau khi Server khởi động lại. */
    public List<Timer> openedTimers() throws SQLException {
        return db.query(c -> {
            try (PreparedStatement s = c.prepareStatement(
                    "SELECT id,expires_at_ms FROM messages WHERE expires_at_ms IS NOT NULL");
                 ResultSet r = s.executeQuery()) {
                List<Timer> list = new ArrayList<>();
                while (r.next()) list.add(new Timer(r.getString(1), r.getLong(2)));
                return list;
            }
        });
    }

    public void addNotice(long userId, String type, String messageId) throws SQLException {
        db.query(c -> {
            try (PreparedStatement s = c.prepareStatement(
                    "INSERT INTO notices(user_id,type,message_id) VALUES(?,?,?)")) {
                s.setLong(1, userId);
                s.setString(2, type);
                s.setString(3, messageId);
                return s.executeUpdate();
            }
        });
    }

    public List<Notice> pendingNotices(long userId) throws SQLException {
        return db.query(c -> {
            List<Notice> list = new ArrayList<>();
            try (PreparedStatement s = c.prepareStatement(
                    "SELECT type,message_id FROM notices WHERE user_id=? ORDER BY id")) {
                s.setLong(1, userId);
                try (ResultSet r = s.executeQuery()) {
                    while (r.next()) {
                        list.add(new Notice(r.getString(1), r.getString(2)));
                    }
                }
            }
            return list;
        });
    }

    public void acknowledgeNotice(long userId, String type, String messageId) throws SQLException {
        db.query(c -> {
            try (PreparedStatement s = c.prepareStatement(
                    "DELETE FROM notices WHERE user_id=? AND type=? AND message_id=?")) {
                s.setLong(1, userId);
                s.setString(2, type);
                s.setString(3, messageId);
                return s.executeUpdate();
            }
        });
    }
}
