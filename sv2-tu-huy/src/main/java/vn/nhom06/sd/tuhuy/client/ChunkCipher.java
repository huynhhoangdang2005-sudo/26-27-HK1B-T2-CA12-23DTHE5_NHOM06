package vn.nhom06.sd.tuhuy.client;

import java.security.GeneralSecurityException;

/**
 * Mã hóa/giải mã từng khối tệp. Phần AES do SV3 cài đặt.
 * index và last được xác thực cùng dữ liệu để không thể đảo khối hoặc cắt cụt tệp.
 */
public interface ChunkCipher {
    byte[] encrypt(long index, boolean last, byte[] data, int length) throws GeneralSecurityException;

    byte[] decrypt(long index, boolean last, byte[] data, int length) throws GeneralSecurityException;
}
