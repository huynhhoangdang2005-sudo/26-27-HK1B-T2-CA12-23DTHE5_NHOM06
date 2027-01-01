package vn.nhom06.sd.tuhuy.server;

import vn.nhom06.sd.protocol.Packet;
import vn.nhom06.sd.protocol.PacketType;
import vn.nhom06.sd.server.db.MessageDao;
import vn.nhom06.sd.server.ext.UserFiles;
import vn.nhom06.sd.server.service.MessageService;
import vn.nhom06.sd.server.service.RequestException;
import vn.nhom06.sd.tuhuy.TransferLimits;

import java.io.IOException;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Nhận tệp tải lên và trả tệp tải về cho một người dùng, theo từng khối. */
final class FileSession implements UserFiles {
    private static final Logger LOG = Logger.getLogger(FileSession.class.getName());
    private static final int MAX_UPLOADS = 3;
    private static final int MAX_ENVELOPE = 8 * 1024;

    private static final class Upload {
        long recipient;
        long ttl;
        long size;
        long received;
        byte[] envelope;
        Path path;
        OutputStream out;
        MessageDigest digest;
    }

    private final long userId;
    private final MessageService messages;
    private final FileStore store;
    private final long maxCipherSize;
    private final Map<String, Upload> uploads = new HashMap<>();
    private final Map<String, MessageDao.StoredFile> downloads = new HashMap<>();

    FileSession(long userId, MessageService messages, FileStore store, long maxPlainSize) {
        this.userId = userId;
        this.messages = messages;
        this.store = store;
        this.maxCipherSize = TransferLimits.cipherSize(maxPlainSize);
    }

    @Override
    public Packet handle(Packet req) throws RequestException, SQLException, IOException {
        return switch (req.type()) {
            case FILE_OFFER -> offer(req);
            case FILE_CHUNK -> chunk(req);
            case FILE_END -> end(req);
            case FILE_DOWNLOAD -> download(req);
            case FILE_CANCEL -> cancel(req);
            default -> throw new RequestException("BAD_REQUEST", "Không phải gói truyền tệp");
        };
    }

    private Packet offer(Packet req) throws RequestException, SQLException, IOException {
        Upload u = new Upload();
        u.recipient = req.requireLong("to");
        u.ttl = req.requireLong("ttl");
        u.size = req.requireLong("size");
        u.envelope = req.body();
        messages.checkTarget(userId, u.recipient, u.ttl);
        if (u.size < TransferLimits.TAG || u.size > maxCipherSize) {
            throw new RequestException("TOO_LARGE", "Tệp vượt quá kích thước Server cho phép");
        }
        if (u.envelope.length == 0 || u.envelope.length > MAX_ENVELOPE) {
            throw new RequestException("BAD_REQUEST", "Thông tin tệp không hợp lệ");
        }
        if (uploads.size() >= MAX_UPLOADS) {
            throw new RequestException("BUSY", "Đang tải quá nhiều tệp cùng lúc");
        }
        String uploadId = UUID.randomUUID().toString();
        u.path = store.pathFor(uploadId);
        u.out = Files.newOutputStream(u.path, StandardOpenOption.CREATE_NEW);
        u.digest = sha256();
        uploads.put(uploadId, u);
        return ok(req).put("uploadId", uploadId);
    }

    private Packet chunk(Packet req) throws RequestException, IOException {
        Upload u = upload(req.require("uploadId"));
        byte[] data = req.body();
        if (req.requireLong("offset") != u.received || data.length == 0
                || data.length > TransferLimits.CIPHER_CHUNK || u.received + data.length > u.size) {
            abort(req.require("uploadId"));
            throw new RequestException("BAD_REQUEST", "Khối dữ liệu không hợp lệ");
        }
        u.out.write(data);
        u.digest.update(data);
        u.received += data.length;
        return ok(req).put("received", u.received);
    }

    private Packet end(Packet req) throws RequestException, SQLException, IOException {
        String uploadId = req.require("uploadId");
        Upload u = upload(uploadId);
        String expected = req.require("sha256");
        uploads.remove(uploadId);
        boolean stored = false;
        try {
            u.out.close();
            String actual = HexFormat.of().formatHex(u.digest.digest());
            if (u.received != u.size || !actual.equalsIgnoreCase(expected)) {
                throw new RequestException("CORRUPT", "Tệp bị lỗi khi truyền (sai mã băm)");
            }
            String id = messages.addFile(userId, u.recipient, u.ttl, u.envelope,
                    u.path.getFileName().toString(), u.size, actual);
            stored = true;
            return ok(req).put("messageId", id);
        } finally {
            if (!stored) Files.deleteIfExists(u.path);
        }
    }

    /** Client tự kéo từng khối, nên hàng đợi gửi không bao giờ bị đầy vì tệp lớn. */
    private Packet download(Packet req) throws RequestException, SQLException, IOException {
        String messageId = req.require("messageId");
        MessageDao.StoredFile file = downloads.get(messageId);
        if (file == null) {
            file = messages.findFile(messageId, userId);   // chỉ người nhận, chỉ khi chưa mở
            downloads.put(messageId, file);
        }
        long offset = req.requireLong("offset");
        if (offset < 0 || offset >= file.size()) {
            throw new RequestException("BAD_REQUEST", "Vị trí đọc không hợp lệ");
        }
        byte[] data = new byte[(int) Math.min(TransferLimits.CIPHER_CHUNK, file.size() - offset)];
        Path path = store.resolve(file.path());
        if (!Files.exists(path)) {
            downloads.remove(messageId);
            throw new RequestException("NOT_FOUND", "Tệp đã bị hủy");
        }
        try (RandomAccessFile in = new RandomAccessFile(path.toFile(), "r")) {
            in.seek(offset);
            in.readFully(data);
        }
        if (offset + data.length == file.size()) downloads.remove(messageId);
        return ok(req).body(data);
    }

    private Upload upload(String id) throws RequestException {
        Upload u = uploads.get(id);
        if (u == null) throw new RequestException("NOT_FOUND", "Không có lượt tải lên này");
        return u;
    }

    private Packet cancel(Packet req) throws RequestException, IOException {
        abort(req.require("uploadId"));
        return ok(req);
    }

    private void abort(String id) throws RequestException, IOException {
        Upload u = uploads.remove(id);
        if (u == null) return;
        u.out.close();
        Files.deleteIfExists(u.path);
    }

    @Override
    public void close() {
        for (Upload u : uploads.values()) {
            try {
                u.out.close();
                Files.deleteIfExists(u.path);
            } catch (IOException e) {
                LOG.log(Level.WARNING, "Cannot remove partial upload " + u.path, e);
            }
        }
        uploads.clear();
    }

    private static Packet ok(Packet req) {
        return new Packet(PacketType.OK, req.requestId());
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
