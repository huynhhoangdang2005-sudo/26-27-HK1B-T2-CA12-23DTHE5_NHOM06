package vn.nhom06.sd.server;

import vn.nhom06.sd.protocol.Packet;
import vn.nhom06.sd.protocol.PacketIO;
import vn.nhom06.sd.protocol.PacketType;
import vn.nhom06.sd.server.db.UserDao;
import vn.nhom06.sd.server.ext.UserFiles;
import vn.nhom06.sd.server.service.RequestException;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.net.Socket;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Một kết nối Client: luồng đọc xử lý yêu cầu, luồng ghi rút hàng đợi gửi.
 * Nhờ hàng đợi, một Client mạng chậm không làm nghẽn luồng của người khác.
 */
final class ClientSession implements Runnable {
    private static final Logger LOG = Logger.getLogger(ClientSession.class.getName());
    private static final int IDLE_TIMEOUT_MS = 90_000;   // Client gửi PING mỗi 30 giây
    private static final int UNAUTH_TIMEOUT_MS = 60_000;

    private record Principal(long id, String username, String displayName) {}

    private final Socket socket;
    private final ChatServer server;
    private final String peerIp;
    private final BlockingQueue<Packet> queue = new LinkedBlockingQueue<>(1024);
    private final AtomicBoolean closed = new AtomicBoolean();
    private volatile Principal me;
    private volatile Thread writer;
    private UserFiles files;   // chỉ luồng đọc dùng

    ClientSession(Socket socket, ChatServer server, String peerIp) {
        this.socket = socket;
        this.server = server;
        this.peerIp = peerIp;
    }

    @Override
    public void run() {
        try {
            socket.setSoTimeout(UNAUTH_TIMEOUT_MS);
            // Với TLS, close() có thể chờ luồng ghi đang kẹt vì mạng chậm; giới hạn 1 giây.
            socket.setSoLinger(true, 1);
            DataInputStream in = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
            DataOutputStream out = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));
            writer = new Thread(() -> writeLoop(out), "writer-" + socket.getPort());
            writer.start();
            while (!closed.get()) {
                handle(PacketIO.read(in));
            }
        } catch (EOFException | SocketException | SocketTimeoutException e) {
            // Client ngắt kết nối hoặc im lặng quá lâu.
        } catch (IOException e) {
            LOG.warning("Bad data from " + socket.getRemoteSocketAddress() + ": " + e.getMessage());
        } finally {
            closeFiles();
            close();
            server.releaseSlot(peerIp);
        }
    }

    boolean send(Packet p) {
        if (closed.get()) return false;
        if (queue.offer(p)) return true;
        close();   // hàng đợi đầy: Client không nhận kịp
        return false;
    }

    /**
     * Gửi tin tồn đọng lúc đăng nhập: chờ hàng đợi vơi thay vì làm tràn,
     * nếu không người có quá nhiều tin chưa mở sẽ không bao giờ đăng nhập được.
     */
    private void sendBacklog(Packet p) {
        long deadline = System.currentTimeMillis() + 30_000;
        while (!closed.get() && queue.size() >= 256) {
            if (System.currentTimeMillis() > deadline) close();
            else pause(10);
        }
        send(p);
    }

    void close() {
        if (!closed.compareAndSet(false, true)) return;
        try {
            socket.close();
        } catch (IOException ignored) {
            // đang đóng kết nối, không cần xử lý thêm
        }
        if (writer != null) writer.interrupt();
        Principal p = me;
        if (p != null) server.registry.logout(p.id(), p.username(), p.displayName(), this);
    }

    private void closeFiles() {
        if (files != null) {
            files.close();
            files = null;
        }
    }

    private void writeLoop(DataOutputStream out) {
        try {
            while (!closed.get()) {
                PacketIO.write(out, queue.take());
            }
        } catch (InterruptedException | IOException e) {
            // kết nối đã đóng
        } finally {
            close();
        }
    }

    private void handle(Packet req) {
        try {
            dispatch(req);
        } catch (RequestException e) {
            error(req, e.code(), e.getMessage());
        } catch (IllegalArgumentException e) {
            error(req, "BAD_REQUEST", e.getMessage());
        } catch (SQLException | IOException e) {
            LOG.log(Level.SEVERE, "Server error on " + req.type(), e);
            error(req, "SERVER_ERROR", "Lỗi máy chủ, vui lòng thử lại");
        }
    }

    private void dispatch(Packet req) throws RequestException, SQLException, IOException {
        switch (req.type()) {
            case PING -> {
                if (me == null) throw new RequestException("UNAUTHENTICATED", "Chưa đăng nhập");
                send(ok(req));
            }
            case REGISTER -> {
                long id = server.auth.register(req.require("username"), req.require("password"),
                        req.require("displayName"), req.require("publicKey"), req.require("privateKey"));
                send(ok(req).put("userId", id));
            }
            case LOGIN -> login(req);
            default -> {
                Principal p = me;
                if (p == null) throw new RequestException("UNAUTHENTICATED", "Chưa đăng nhập");
                authenticated(req, p);
            }
        }
    }

    private void authenticated(Packet req, Principal p) throws RequestException, SQLException, IOException {
        switch (req.type()) {
            case LOGOUT -> {
                me = null;
                closeFiles();
                server.registry.logout(p.id(), p.username(), p.displayName(), this);
                send(ok(req));
            }
            case USER_LIST -> send(ok(req).body(userList(p.id())));
            case GET_PUBLIC_KEY -> {
                UserDao.User u = server.users.findById(req.requireLong("userId"))
                        .orElseThrow(() -> new RequestException("NOT_FOUND", "Không có người dùng này"));
                send(ok(req).put("publicKey", u.publicKey()));
            }
            case UPDATE_PROFILE -> {
                String name = server.auth.updateProfile(p.id(), req.require("displayName"),
                        req.get("oldPassword"), req.get("newPassword"), req.get("privateKey"));
                me = new Principal(p.id(), p.username(), name);
                send(ok(req).put("displayName", name));
                server.registry.profileChanged(p.id(), p.username(), name);
            }
            case SEND_MESSAGE -> {
                String id = server.messages.send(p.id(), req.requireLong("to"),
                        req.requireLong("ttl"), req.body());
                send(ok(req).put("messageId", id));
            }
            case OPEN_MESSAGE -> send(server.messages.open(p.id(), req.require("messageId"), req.requestId()));
            case FILE_OFFER, FILE_CHUNK, FILE_END, FILE_DOWNLOAD, FILE_CANCEL -> send(files.handle(req));
            case NOTICE_ACK -> {
                server.messages.acknowledgeNotice(p.id(), req.require("type"), req.require("messageId"));
                send(ok(req));
            }
            default -> throw new RequestException("BAD_REQUEST", "Client không được gửi loại gói này");
        }
    }

    private void login(Packet req) throws RequestException, SQLException, IOException {
        if (me != null) throw new RequestException("ALREADY_LOGGED_IN", "Kết nối này đã đăng nhập");
        UserDao.User user;
        try {
            user = server.auth.login(req.require("username"), req.require("password"));
        } catch (RequestException e) {
            pause(1000);   // làm chậm việc dò mật khẩu
            throw e;
        }
        files = server.extension.openFor(user.id());
        socket.setSoTimeout(IDLE_TIMEOUT_MS);
        send(ok(req).put("userId", user.id()).put("displayName", user.displayName())
                .put("publicKey", user.publicKey()).put("privateKey", user.privateKeyEnc()));
        me = new Principal(user.id(), user.username(), user.displayName());
        server.registry.login(user.id(), user.username(), user.displayName(), this);
        if (closed.get()) {   // bị đóng đúng lúc đang đăng nhập: không để lại "online ảo"
            server.registry.logout(user.id(), user.username(), user.displayName(), this);
            return;
        }
        server.messages.deliverPending(user.id(), this::sendBacklog);
        server.messages.deliverHistory(user.id(), this::sendBacklog);
    }

    /** Mỗi dòng: id TAB username TAB tên hiển thị TAB true/false. */
    private byte[] userList(long self) throws SQLException {
        StringBuilder b = new StringBuilder();
        for (UserDao.User u : server.users.listAll()) {
            if (u.id() == self) continue;
            b.append(u.id()).append('\t').append(u.username()).append('\t')
             .append(u.displayName()).append('\t').append(server.registry.isOnline(u.id())).append('\n');
        }
        return b.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static Packet ok(Packet req) {
        return new Packet(PacketType.OK, req.requestId());
    }

    private void error(Packet req, String code, String message) {
        send(new Packet(PacketType.ERROR, req.requestId()).put("code", code).put("message", message));
    }

    private static void pause(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
