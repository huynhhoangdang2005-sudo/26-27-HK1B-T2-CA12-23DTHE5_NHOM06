package vn.nhom06.sd.server.db;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;

/** Mỗi thao tác mở một kết nối riêng: an toàn luồng và đủ nhanh cho mạng LAN. */
public final class Database {
    private final String url;
    private final String user;
    private final String password;

    public Database(String url, String user, String password) {
        this.url = url;
        this.user = user;
        this.password = password;
    }

    public interface Work<T> {
        T run(Connection c) throws SQLException;
    }

    public <T> T query(Work<T> work) throws SQLException {
        try (Connection c = DriverManager.getConnection(url, user, password)) {
            return work.run(c);
        }
    }

    public <T> T transaction(Work<T> work) throws SQLException {
        try (Connection c = DriverManager.getConnection(url, user, password)) {
            c.setAutoCommit(false);
            try {
                T result = work.run(c);
                c.commit();
                return result;
            } catch (SQLException | RuntimeException e) {
                c.rollback();
                throw e;
            }
        }
    }
}
