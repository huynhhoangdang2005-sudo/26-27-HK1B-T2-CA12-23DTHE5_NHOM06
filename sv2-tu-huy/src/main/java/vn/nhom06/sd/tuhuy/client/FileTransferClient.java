package vn.nhom06.sd.tuhuy.client;

import vn.nhom06.sd.protocol.Packet;
import vn.nhom06.sd.protocol.PacketType;
import vn.nhom06.sd.tuhuy.TransferLimits;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HexFormat;

/** Gửi và nhận tệp theo khối 32KB, có tiến trình và kiểm tra SHA-256. */
public final class FileTransferClient {
    private static final byte[] EMPTY = new byte[0];

    private FileTransferClient() {}

    public static byte[] sha256(Path file) throws IOException {
        MessageDigest digest = digest();
        byte[] buffer = new byte[TransferLimits.PLAIN_CHUNK];
        try (InputStream in = Files.newInputStream(file)) {
            int n;
            while ((n = in.read(buffer)) > 0) digest.update(buffer, 0, n);
        }
        return digest.digest();
    }

    /** Mã hóa và tải tệp lên. Trả về mã tin nhắn do Server cấp. */
    public static String upload(Requester server, Path file, long plainSize, long recipient, long ttl,
                                byte[] envelope, ChunkCipher cipher, Progress progress)
            throws IOException, GeneralSecurityException {
        long total = TransferLimits.cipherSize(plainSize);
        String uploadId = server.request(PacketType.FILE_OFFER, envelope,
                "to", recipient, "ttl", ttl, "size", total).require("uploadId");
        MessageDigest digest = digest();
        byte[] buffer = new byte[TransferLimits.PLAIN_CHUNK];
        long read = 0;
        long sent = 0;
        boolean completed = false;
        try {
            try (InputStream in = Files.newInputStream(file)) {
            long index = 0;
            boolean last;
            do {
                int length = (int) Math.min(buffer.length, plainSize - read);
                if (in.readNBytes(buffer, 0, length) != length) {
                    throw new IOException("Tệp bị thay đổi trong khi gửi");
                }
                read += length;
                last = read == plainSize;
                byte[] chunk = cipher.encrypt(index++, last, buffer, length);
                digest.update(chunk);
                server.request(PacketType.FILE_CHUNK, chunk, "uploadId", uploadId, "offset", sent);
                sent += chunk.length;
                progress.update(sent, total);
            } while (!last);
            }
            Packet done = server.request(PacketType.FILE_END, EMPTY,
                    "uploadId", uploadId, "sha256", HexFormat.of().formatHex(digest.digest()));
            String messageId = done.require("messageId");
            completed = true;
            return messageId;
        } finally {
            if (!completed) {
                try {
                    server.request(PacketType.FILE_CANCEL, EMPTY, "uploadId", uploadId);
                } catch (IOException ignored) {
                    // Kết nối đã hỏng thì phiên Server cũng sẽ tự dọn upload dở.
                }
            }
    }
    }

    /**
     * Tải bản mã về target. Chưa giải mã được: khóa chỉ được Server giao khi mở tin,
     * nên thời gian tải không ăn vào thời gian tự hủy.
     */
    public static void download(Requester server, String messageId, long cipherSize, String sha256,
                                Path target, Progress progress) throws IOException {
        MessageDigest digest = digest();
        long received = 0;
        try (OutputStream out = Files.newOutputStream(target)) {
            while (received < cipherSize) {
                byte[] chunk = server.request(PacketType.FILE_DOWNLOAD, EMPTY,
                        "messageId", messageId, "offset", received).body();
                if (chunk.length == 0 || received + chunk.length > cipherSize) {
                    throw new IOException("Server gửi khối không hợp lệ");
                }
                out.write(chunk);
                digest.update(chunk);
                received += chunk.length;
                progress.update(received, cipherSize);
            }
        }
        if (!HexFormat.of().formatHex(digest.digest()).equalsIgnoreCase(sha256)) {
            throw new IOException("Tệp tải về bị lỗi (sai mã băm)");
        }
    }

    /** Giải mã và đối chiếu SHA-256 của tệp gốc mà người gửi đã tính. */
    public static void decrypt(Path encrypted, Path plain, ChunkCipher cipher, byte[] expectedSha256)
            throws IOException, GeneralSecurityException {
        MessageDigest digest = digest();
        long remaining = Files.size(encrypted);
        byte[] buffer = new byte[TransferLimits.CIPHER_CHUNK];
        try (InputStream in = Files.newInputStream(encrypted);
             OutputStream out = Files.newOutputStream(plain)) {
            long index = 0;
            do {
                int length = (int) Math.min(buffer.length, remaining);
                if (in.readNBytes(buffer, 0, length) != length) throw new IOException("Tệp mã hóa bị thiếu");
                remaining -= length;
                byte[] data = cipher.decrypt(index++, remaining == 0, buffer, length);
                digest.update(data);
                out.write(data);
            } while (remaining > 0);
        }
        if (!Arrays.equals(digest.digest(), expectedSha256)) {
            Files.deleteIfExists(plain);
            throw new IOException("Tệp giải mã không khớp tệp gốc");
        }
    }

    private static MessageDigest digest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
