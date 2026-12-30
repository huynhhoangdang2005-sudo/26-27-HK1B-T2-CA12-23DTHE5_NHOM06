package vn.nhom06.sd.server.service;

import vn.nhom06.sd.server.db.UserDao;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.sql.SQLException;
import java.sql.SQLIntegrityConstraintViolationException;
import java.util.Optional;
import java.util.regex.Pattern;

/** Đăng ký, đăng nhập, sửa hồ sơ. Mật khẩu lưu dạng SHA-256(salt + mật khẩu). */
public final class AuthService {
    private static final Pattern USERNAME = Pattern.compile("[A-Za-z0-9_]{3,32}");

    private final UserDao users;
    private final SecureRandom random = new SecureRandom();

    public AuthService(UserDao users) {
        this.users = users;
    }

    public long register(String username, String password, String displayName,
                         String publicKey, String privateKeyEnc) throws SQLException, RequestException {
        if (!USERNAME.matcher(username).matches()) {
            throw new RequestException("BAD_REQUEST", "Tên đăng nhập gồm 3-32 chữ, số hoặc _");
        }
        checkPassword(password);
        String name = checkName(displayName);
        checkKey(publicKey, 600);
        checkKey(privateKeyEnc, 2400);
        byte[] salt = newSalt();
        try {
            return users.create(username, hash(salt, password), salt, name, publicKey, privateKeyEnc);
        } catch (SQLIntegrityConstraintViolationException e) {
            throw new RequestException("USERNAME_TAKEN", "Tên đăng nhập đã tồn tại");
        }
    }

    public UserDao.User login(String username, String password) throws SQLException, RequestException {
        Optional<UserDao.User> user = users.findByUsername(username);
        if (user.isEmpty() || !matches(user.get(), password)) {
            throw new RequestException("BAD_CREDENTIALS", "Sai tên đăng nhập hoặc mật khẩu");
        }
        return user.get();
    }

    /**
     * Đổi tên hiển thị; nếu newPassword khác null thì đổi cả mật khẩu
     * (Client gửi kèm khóa riêng đã mã hóa lại bằng mật khẩu mới).
     */
    public String updateProfile(long userId, String displayName, String oldPassword,
                                String newPassword, String newPrivateKeyEnc)
            throws SQLException, RequestException {
        UserDao.User user = users.findById(userId)
                .orElseThrow(() -> new RequestException("NOT_FOUND", "Tài khoản không tồn tại"));
        String name = checkName(displayName);
        byte[] hash = user.hash();
        byte[] salt = user.salt();
        String privateKey = user.privateKeyEnc();
        if (newPassword != null) {
            if (oldPassword == null || !matches(user, oldPassword)) {
                throw new RequestException("BAD_CREDENTIALS", "Mật khẩu cũ không đúng");
            }
            checkPassword(newPassword);
            checkKey(newPrivateKeyEnc, 2400);
            salt = newSalt();
            hash = hash(salt, newPassword);
            privateKey = newPrivateKeyEnc;
        }
        users.update(userId, name, hash, salt, privateKey);
        return name;
    }

    private static void checkPassword(String password) throws RequestException {
        if (password.length() < 6 || password.length() > 128) {
            throw new RequestException("BAD_REQUEST", "Mật khẩu dài 6-128 ký tự");
        }
    }

    private static String checkName(String displayName) throws RequestException {
        String name = displayName.strip();
        if (name.isEmpty() || name.length() > 64 || name.chars().anyMatch(Character::isISOControl)) {
            throw new RequestException("BAD_REQUEST", "Tên hiển thị không hợp lệ");
        }
        return name;
    }

    private static void checkKey(String key, int max) throws RequestException {
        if (key == null || key.isEmpty() || key.length() > max) {
            throw new RequestException("BAD_REQUEST", "Khóa mã hóa không hợp lệ");
        }
    }

    private byte[] newSalt() {
        byte[] salt = new byte[16];
        random.nextBytes(salt);
        return salt;
    }

    private static boolean matches(UserDao.User user, String password) {
        return MessageDigest.isEqual(user.hash(), hash(user.salt(), password));
    }

    private static byte[] hash(byte[] salt, String password) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            md.update(salt);
            return md.digest(password.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
