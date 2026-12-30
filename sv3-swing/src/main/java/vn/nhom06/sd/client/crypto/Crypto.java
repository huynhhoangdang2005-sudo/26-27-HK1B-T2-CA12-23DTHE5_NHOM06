package vn.nhom06.sd.client.crypto;

import vn.nhom06.sd.tuhuy.client.ChunkCipher;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.OAEPParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.PSource;
import javax.crypto.spec.SecretKeySpec;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.spec.MGF1ParameterSpec;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Arrays;
import java.util.Base64;
import java.util.Locale;

/**
 * Mã hóa đầu cuối: AES-256-GCM cho nội dung, RSA-2048 để gửi khóa AES cho người nhận.
 * Server chỉ lưu bản mã.
 */
public final class Crypto {
    private static final int ITERATIONS = 120_000;
    private static final int IV = 12;
    private static final SecureRandom RANDOM = new SecureRandom();

    /**
     * authPassword gửi cho Server thay cho mật khẩu thật.
     * wrapKey khóa khóa riêng RSA, không bao giờ rời khỏi Client.
     */
    public record Keys(String authPassword, SecretKey wrapKey) {}

    private Crypto() {}

    public static Keys derive(String username, char[] password) throws GeneralSecurityException {
        String user = username.toLowerCase(Locale.ROOT);
        byte[] auth = pbkdf2(password, "nhom06-auth:" + user);
        byte[] wrap = pbkdf2(password, "nhom06-wrap:" + user);
        return new Keys(Base64.getEncoder().encodeToString(auth), new SecretKeySpec(wrap, "AES"));
    }

    private static byte[] pbkdf2(char[] password, String salt) throws GeneralSecurityException {
        PBEKeySpec spec = new PBEKeySpec(password, salt.getBytes(java.nio.charset.StandardCharsets.UTF_8),
                ITERATIONS, 256);
        return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
    }

    public static KeyPair newKeyPair() throws GeneralSecurityException {
        KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
        g.initialize(2048);
        return g.generateKeyPair();
    }

    public static String encodePublic(PublicKey key) {
        return Base64.getEncoder().encodeToString(key.getEncoded());
    }

    public static PublicKey decodePublic(String text) throws GeneralSecurityException {
        return KeyFactory.getInstance("RSA")
                .generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(text)));
    }

    public static String wrapPrivate(PrivateKey key, SecretKey wrapKey) throws GeneralSecurityException {
        byte[] iv = random(IV);
        byte[] data = aes(Cipher.ENCRYPT_MODE, wrapKey, iv, key.getEncoded());
        byte[] all = Arrays.copyOf(iv, IV + data.length);
        System.arraycopy(data, 0, all, IV, data.length);
        return Base64.getEncoder().encodeToString(all);
    }

    public static PrivateKey unwrapPrivate(String text, SecretKey wrapKey) throws GeneralSecurityException {
        byte[] all = Base64.getDecoder().decode(text);
        byte[] encoded = aes(Cipher.DECRYPT_MODE, wrapKey, Arrays.copyOf(all, IV),
                Arrays.copyOfRange(all, IV, all.length));
        return KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(encoded));
    }

    /** Phong bì: [độ dài khóa][khóa AES mã hóa bằng RSA][IV][bản mã AES-GCM]. */
    public static byte[] seal(byte[] data, PublicKey recipient) throws GeneralSecurityException {
        byte[] key = random(32);
        byte[] iv = random(IV);
        byte[] wrapped = rsa(Cipher.ENCRYPT_MODE, recipient, key);
        byte[] encrypted = aes(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), iv, data);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            out.writeShort(wrapped.length);
            out.write(wrapped);
            out.write(iv);
            out.write(encrypted);
        } catch (IOException e) {
            throw new IllegalStateException(e);   // ghi vào bộ nhớ, không xảy ra
        }
        return bytes.toByteArray();
    }

    public static byte[] open(byte[] envelope, PrivateKey own) throws GeneralSecurityException {
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(envelope))) {
            byte[] wrapped = new byte[in.readUnsignedShort()];
            in.readFully(wrapped);
            byte[] iv = new byte[IV];
            in.readFully(iv);
            byte[] key = rsa(Cipher.DECRYPT_MODE, own, wrapped);
            return aes(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), iv, in.readAllBytes());
        } catch (IOException e) {
            throw new GeneralSecurityException("Nội dung mã hóa bị hỏng", e);
        }
    }

    public static byte[] random(int length) {
        byte[] data = new byte[length];
        RANDOM.nextBytes(data);
        return data;
    }

    /** Mỗi tệp một khóa mới, nên dùng số thứ tự khối làm IV là an toàn. */
    public static ChunkCipher fileCipher(byte[] key) {
        SecretKey secret = new SecretKeySpec(key, "AES");
        return new ChunkCipher() {
            @Override
            public byte[] encrypt(long index, boolean last, byte[] data, int length)
                    throws GeneralSecurityException {
                return chunk(Cipher.ENCRYPT_MODE, index, last, data, length);
            }

            @Override
            public byte[] decrypt(long index, boolean last, byte[] data, int length)
                    throws GeneralSecurityException {
                return chunk(Cipher.DECRYPT_MODE, index, last, data, length);
            }

            private byte[] chunk(int mode, long index, boolean last, byte[] data, int length)
                    throws GeneralSecurityException {
                Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
                c.init(mode, secret, new GCMParameterSpec(128,
                        ByteBuffer.allocate(IV).putInt(0).putLong(index).array()));
                c.updateAAD(ByteBuffer.allocate(9).putLong(index).put((byte) (last ? 1 : 0)).array());
                return c.doFinal(data, 0, length);
            }
        };
    }

    private static byte[] aes(int mode, SecretKey key, byte[] iv, byte[] data) throws GeneralSecurityException {
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(mode, key, new GCMParameterSpec(128, iv));
        return c.doFinal(data);
    }

    private static byte[] rsa(int mode, java.security.Key key, byte[] data) throws GeneralSecurityException {
        Cipher c = Cipher.getInstance("RSA/ECB/OAEPPadding");
        c.init(mode, key, new OAEPParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA256,
                PSource.PSpecified.DEFAULT));
        return c.doFinal(data);
    }
}
