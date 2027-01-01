package vn.nhom06.sd.server.db;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.concurrent.Semaphore;

/** Mỗi thao tác mở một kết nối riêng: an toàn luồng và đủ nhanh cho mạng LAN. */
public final class Database {
    private final String url;
    private final String user;
    private final String password;
    private final Semaphore permits = new Semaphore(50, true);

    public Database(String url, String user, String password) {
        this.url = url;
        this.user = user;
        this.password = password;
    }

    public interface Work<T> {
        T run(Connection c) throws SQLException;
    }

    public <T> T query(Work<T> work) throws SQLException {
        return withConnection(work, false);
    }

    public <T> T transaction(Work<T> work) throws SQLException {
        return withConnection(c -> {
            c.setAutoCommit(false);
            try {
                T result = work.run(c);
                c.commit();
                return result;
            } catch (SQLException | RuntimeException e) {
                c.rollback();
                throw e;
            }
        }, true);
    }

    private <T> T withConnection(Work<T> work, boolean transaction) throws SQLException {
        boolean acquired = false;
        try {
            permits.acquire();
            acquired = true;
            try (Connection c = DriverManager.getConnection(url, user, password)) {
                if (!transaction) return work.run(c);
                return work.run(c);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new SQLException("Bị gián đoạn khi chờ kết nối CSDL", e);
        } finally {
            if (acquired) permits.release();
        }
    }
}
