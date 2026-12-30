package vn.nhom06.sd.server;

import vn.nhom06.sd.server.db.Database;
import vn.nhom06.sd.server.db.MessageDao;
import vn.nhom06.sd.server.db.UserDao;
import vn.nhom06.sd.server.ext.ServerExtension;
import vn.nhom06.sd.server.service.AuthService;
import vn.nhom06.sd.server.service.MessageService;

import javax.net.ServerSocketFactory;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.sql.SQLException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.logging.Logger;

public final class ChatServer {
    private static final Logger LOG = Logger.getLogger(ChatServer.class.getName());
    private static final int MAX_CLIENTS = 200;

    final OnlineRegistry registry = new OnlineRegistry();
    final UserDao users;
    final AuthService auth;
    final MessageService messages;
    final ServerExtension extension;

    private final ExecutorService pool = Executors.newCachedThreadPool();
    private final Semaphore slots = new Semaphore(MAX_CLIENTS);

    public ChatServer(Database db, ServerExtension extension) {
        this.users = new UserDao(db);
        this.auth = new AuthService(users);
        this.messages = new MessageService(new MessageDao(db), users, registry);
        this.extension = extension;
    }

    /** Chạy vòng lặp nhận kết nối (chặn luồng gọi). */
    public void run(int port, ServerSocketFactory sockets) throws IOException, SQLException {
        try (ServerSocket server = sockets.createServerSocket(port)) {
            // Chuẩn bị trước khi nhận kết nối; CSDL sai cấu hình thì dừng ngay tại đây.
            extension.init(messages);
            messages.start(extension.scheduler(messages::destroy));
            LOG.info("Server listening on port " + port);
            while (true) {
                Socket socket = server.accept();
                if (!slots.tryAcquire()) {
                    socket.close();
                    continue;
                }
                pool.execute(new ClientSession(socket, this));
            }
        }
    }

    void releaseSlot() {
        slots.release();
    }
}
