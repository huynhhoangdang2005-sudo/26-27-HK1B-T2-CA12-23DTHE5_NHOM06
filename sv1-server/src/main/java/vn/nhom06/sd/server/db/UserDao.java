package vn.nhom06.sd.server.db;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public final class UserDao {
    public record User(long id, String username, String displayName, byte[] hash, byte[] salt,
                       String publicKey, String privateKeyEnc) {}

    private static final String SELECT =
            "SELECT id,username,display_name,password_hash,salt,public_key,private_key_enc FROM users ";

    private final Database db;

    public UserDao(Database db) {
        this.db = db;
    }

    /** Ném SQLIntegrityConstraintViolationException nếu trùng tên đăng nhập. */
    public long create(String username, byte[] hash, byte[] salt, String displayName,
                       String publicKey, String privateKeyEnc) throws SQLException {
        return db.query(c -> {
            String sql = "INSERT INTO users(username,password_hash,salt,display_name,public_key,"
                    + "private_key_enc,created_at_ms) VALUES(?,?,?,?,?,?,?)";
            try (PreparedStatement s = c.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
                s.setString(1, username);
                s.setBytes(2, hash);
                s.setBytes(3, salt);
                s.setString(4, displayName);
                s.setString(5, publicKey);
                s.setString(6, privateKeyEnc);
                s.setLong(7, System.currentTimeMillis());
                s.executeUpdate();
                try (ResultSet keys = s.getGeneratedKeys()) {
                    keys.next();
                    return keys.getLong(1);
                }
            }
        });
    }

    public Optional<User> findByUsername(String username) throws SQLException {
        return db.query(c -> {
            try (PreparedStatement s = c.prepareStatement(SELECT + "WHERE username=?")) {
                s.setString(1, username);
                try (ResultSet r = s.executeQuery()) {
                    return r.next() ? Optional.of(map(r)) : Optional.empty();
                }
            }
        });
    }

    public Optional<User> findById(long id) throws SQLException {
        return db.query(c -> {
            try (PreparedStatement s = c.prepareStatement(SELECT + "WHERE id=?")) {
                s.setLong(1, id);
                try (ResultSet r = s.executeQuery()) {
                    return r.next() ? Optional.of(map(r)) : Optional.empty();
                }
            }
        });
    }

    public void update(long id, String displayName, byte[] hash, byte[] salt, String privateKeyEnc)
            throws SQLException {
        db.query(c -> {
            try (PreparedStatement s = c.prepareStatement(
                    "UPDATE users SET display_name=?,password_hash=?,salt=?,private_key_enc=? WHERE id=?")) {
                s.setString(1, displayName);
                s.setBytes(2, hash);
                s.setBytes(3, salt);
                s.setString(4, privateKeyEnc);
                s.setLong(5, id);
                return s.executeUpdate();
            }
        });
    }

    public List<User> listAll() throws SQLException {
        return db.query(c -> {
            try (PreparedStatement s = c.prepareStatement(SELECT + "ORDER BY username");
                 ResultSet r = s.executeQuery()) {
                List<User> users = new ArrayList<>();
                while (r.next()) users.add(map(r));
                return users;
            }
        });
    }

    private static User map(ResultSet r) throws SQLException {
        return new User(r.getLong(1), r.getString(2), r.getString(3), r.getBytes(4), r.getBytes(5),
                r.getString(6), r.getString(7));
    }
}
