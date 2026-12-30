package vn.nhom06.sd.client.app;

import vn.nhom06.sd.client.crypto.Crypto;
import vn.nhom06.sd.client.net.ClientConnection;
import vn.nhom06.sd.protocol.Packet;
import vn.nhom06.sd.protocol.PacketType;
import vn.nhom06.sd.tuhuy.client.FileTransferClient;
import vn.nhom06.sd.tuhuy.client.Progress;
import vn.nhom06.sd.tuhuy.client.TempStore;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Nghiệp vụ phía Client, không phụ thuộc Swing nên kiểm thử được riêng. */
public final class ChatClient implements AutoCloseable {
    public record User(long id, String username, String displayName, boolean online) {}
    public record Incoming(String messageId, long from, long ttl, boolean file, long size, String sha256) {}
    public record OpenedText(String text, long ttl) {}
    public record OpenedFile(Path path, long ttl) {}

    public interface Events {
        void onUser(User user);

        void onMessage(Incoming message);

        void onSeen(String messageId);

        void onExpired(String messageId);

        void onDisconnected();
    }

    private static final byte[] EMPTY = new byte[0];

    private final ClientConnection server;
    private final Map<Long, PublicKey> publicKeys = new ConcurrentHashMap<>();
    private String username;
    private volatile String displayName;
    private PrivateKey privateKey;

    public ChatClient(String host, int port, boolean tls) throws IOException {
        server = new ClientConnection(host, port, tls);
    }

    public String username() { return username; }
    public String displayName() { return displayName; }

    public void register(String username, char[] password, String displayName)
            throws IOException, GeneralSecurityException {
        checkPassword(password);
        Crypto.Keys keys = Crypto.derive(username, password);
        KeyPair pair = Crypto.newKeyPair();
        server.request(PacketType.REGISTER, EMPTY, "username", username, "password", keys.authPassword(),
                "displayName", displayName, "publicKey", Crypto.encodePublic(pair.getPublic()),
                "privateKey", Crypto.wrapPrivate(pair.getPrivate(), keys.wrapKey()));
    }

    public void login(String username, char[] password) throws IOException, GeneralSecurityException {
        Crypto.Keys keys = Crypto.derive(username, password);
        Packet r = server.request(PacketType.LOGIN, EMPTY, "username", username, "password", keys.authPassword());
        this.username = username;
        this.displayName = r.require("displayName");
        this.privateKey = Crypto.unwrapPrivate(r.require("privateKey"), keys.wrapKey());
    }

    /** Gọi sau khi đăng nhập; tin đã đến trước đó được giao ngay. */
    public void listen(Events events) {
        server.setPushListener(p -> dispatch(p, events));
        server.setCloseListener(events::onDisconnected);
    }

    private void dispatch(Packet p, Events events) {
        try {
            switch (p.type()) {
                case USER_STATUS -> events.onUser(new User(p.requireLong("userId"), p.require("username"),
                        p.require("displayName"), Boolean.parseBoolean(p.require("online"))));
                case NEW_MESSAGE -> {
                    boolean file = "FILE".equals(p.require("kind"));
                    events.onMessage(new Incoming(messageId(p), p.requireLong("from"), p.requireLong("ttl"),
                            file, file ? p.requireLong("size") : 0, p.get("sha256")));
                }
                case SEEN -> events.onSeen(messageId(p));
                case EXPIRED -> events.onExpired(messageId(p));
                default -> { }
            }
        } catch (IllegalArgumentException e) {
            // Bỏ qua gói sai định dạng.
        }
    }

    private static String messageId(Packet p) {
        return UUID.fromString(p.require("messageId")).toString();
    }

    public List<User> users() throws IOException {
        String body = new String(server.request(PacketType.USER_LIST, EMPTY).body(), StandardCharsets.UTF_8);
        List<User> users = new ArrayList<>();
        for (String line : body.split("\n")) {
            String[] f = line.split("\t");
            if (f.length == 4) {
                users.add(new User(Long.parseLong(f[0]), f[1], f[2], Boolean.parseBoolean(f[3])));
            }
        }
        return users;
    }

    public String sendText(long to, String text, long ttl) throws IOException, GeneralSecurityException {
        byte[] envelope = Crypto.seal(text.getBytes(StandardCharsets.UTF_8), publicKeyOf(to));
        return server.request(PacketType.SEND_MESSAGE, envelope, "to", to, "ttl", ttl).require("messageId");
    }

    public String sendFile(long to, Path file, long ttl, Progress progress)
            throws IOException, GeneralSecurityException {
        long size = Files.size(file);
        byte[] key = Crypto.random(32);
        byte[] hash = FileTransferClient.sha256(file);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            out.writeUTF(file.getFileName().toString());
            out.write(key);
            out.write(hash);
        }
        byte[] envelope = Crypto.seal(bytes.toByteArray(), publicKeyOf(to));
        return FileTransferClient.upload(server, file, size, to, ttl, envelope, Crypto.fileCipher(key), progress);
    }

    public OpenedText openText(Incoming m) throws IOException, GeneralSecurityException {
        Packet r = server.request(PacketType.OPEN_MESSAGE, EMPTY, "messageId", m.messageId());
        String text = new String(Crypto.open(r.body(), privateKey), StandardCharsets.UTF_8);
        return new OpenedText(text, r.requireLong("ttl"));
    }

    /** Tải bản mã, sau đó mới mở (bắt đầu tính giờ) để lấy khóa và giải mã. */
    public OpenedFile openFile(Incoming m, TempStore temp, Progress progress)
            throws IOException, GeneralSecurityException {
        Path encrypted = temp.fileFor(m.messageId(), "download.enc");
        boolean done = false;
        try {
            FileTransferClient.download(server, m.messageId(), m.size(), m.sha256(), encrypted, progress);
            Packet r = server.request(PacketType.OPEN_MESSAGE, EMPTY, "messageId", m.messageId());
            long opened = System.nanoTime();
            DataInputStream in = new DataInputStream(
                    new ByteArrayInputStream(Crypto.open(r.body(), privateKey)));
            String name = in.readUTF();
            byte[] key = in.readNBytes(32);
            byte[] hash = in.readNBytes(32);
            Path plain = temp.fileFor(m.messageId(), name);
            if (plain.equals(encrypted)) plain = temp.fileFor(m.messageId(), "_" + name);
            FileTransferClient.decrypt(encrypted, plain, Crypto.fileCipher(key), hash);
            Files.delete(encrypted);
            done = true;
            long elapsed = (System.nanoTime() - opened) / 1_000_000_000L;
            return new OpenedFile(plain, Math.max(0, r.requireLong("ttl") - elapsed));
        } finally {
            if (!done) temp.delete(m.messageId());
        }
    }

    /** newPassword = null nếu chỉ đổi tên hiển thị. */
    public void updateProfile(String newName, char[] oldPassword, char[] newPassword)
            throws IOException, GeneralSecurityException {
        Packet r;
        if (newPassword == null) {
            r = server.request(PacketType.UPDATE_PROFILE, EMPTY, "displayName", newName);
        } else {
            checkPassword(newPassword);
            Crypto.Keys old = Crypto.derive(username, oldPassword);
            Crypto.Keys next = Crypto.derive(username, newPassword);
            r = server.request(PacketType.UPDATE_PROFILE, EMPTY, "displayName", newName,
                    "oldPassword", old.authPassword(), "newPassword", next.authPassword(),
                    "privateKey", Crypto.wrapPrivate(privateKey, next.wrapKey()));
        }
        displayName = r.require("displayName");
    }

    private PublicKey publicKeyOf(long userId) throws IOException, GeneralSecurityException {
        PublicKey key = publicKeys.get(userId);
        if (key == null) {
            key = Crypto.decodePublic(server.request(PacketType.GET_PUBLIC_KEY, EMPTY, "userId", userId)
                    .require("publicKey"));
            publicKeys.put(userId, key);
        }
        return key;
    }

    private static void checkPassword(char[] password) throws IOException {
        if (password.length < 6) throw new IOException("Mật khẩu phải có ít nhất 6 ký tự");
    }

    @Override
    public void close() {
        server.close();
    }
}
