package vn.nhom06.sd.tuhuy;

/** Hằng số chia khối, Client và Server dùng chung. */
public final class TransferLimits {
    /** Số byte bản rõ trong mỗi khối. */
    public static final int PLAIN_CHUNK = 32 * 1024;
    /** AES-GCM thêm 16 byte thẻ xác thực cho mỗi khối. */
    public static final int TAG = 16;
    public static final int CIPHER_CHUNK = PLAIN_CHUNK + TAG;

    private TransferLimits() {}

    /** Kích thước tệp sau khi mã hóa từng khối (tệp rỗng vẫn có một khối). */
    public static long cipherSize(long plainSize) {
        long chunks = Math.max(1, (plainSize + PLAIN_CHUNK - 1) / PLAIN_CHUNK);
        return plainSize + chunks * TAG;
    }
}
