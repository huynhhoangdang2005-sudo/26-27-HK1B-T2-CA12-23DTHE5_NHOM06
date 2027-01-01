package vn.nhom06.sd.server;

import vn.nhom06.sd.server.db.Database;
import vn.nhom06.sd.server.ext.ServerExtension;

import javax.net.ServerSocketFactory;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.util.ServiceLoader;
import java.util.logging.Logger;

public final class ServerMain {
    private ServerMain() {}

    public static void main(String[] args) throws Exception {
        String url = env("SD_DB_URL",
                "jdbc:mysql://127.0.0.1:3306/sd_app?useSSL=false&allowPublicKeyRetrieval=true");
        // NetBeans Maven đôi khi không kế thừa environment của Terminal; cho phép
        // truyền mật khẩu bằng -Dsd.db.password trong cấu hình Run.
        Database db = new Database(url, env("SD_DB_USER", "sd"),
                envOrProperty("SD_DB_PASSWORD", "sd.db.password", ""));
        ServerExtension extension = ServiceLoader.load(ServerExtension.class).findFirst()
                .orElseThrow(() -> new IllegalStateException(
                        "Thiếu phần truyền tệp và tự hủy: thêm sv2-tu-huy.jar vào classpath"));
        String keystore = env("SD_KEYSTORE", "");
        ServerSocketFactory sockets;
        if (keystore.isEmpty()) {
            Logger.getLogger(ServerMain.class.getName()).warning(
                    "TLS is OFF. Set SD_KEYSTORE before exposing this server to the Internet.");
            sockets = ServerSocketFactory.getDefault();
        } else {
            sockets = tls(Path.of(keystore), env("SD_KEYSTORE_PASSWORD", "").toCharArray());
        }
        new ChatServer(db, extension).run(Integer.parseInt(env("SD_PORT", "5555")), sockets);
    }

    private static ServerSocketFactory tls(Path keystore, char[] password)
            throws IOException, GeneralSecurityException {
        KeyStore store = KeyStore.getInstance("PKCS12");
        try (InputStream in = Files.newInputStream(keystore)) {
            store.load(in, password);
        }
        KeyManagerFactory keys = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        keys.init(store, password);
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(keys.getKeyManagers(), null, null);
        return context.getServerSocketFactory();
    }

    private static String env(String name, String fallback) {
        String v = System.getenv(name);
        return v == null || v.isBlank() ? fallback : v;
    }

    private static String envOrProperty(String envName, String propertyName, String fallback) {
        String value = System.getenv(envName);
        if (value != null && !value.isBlank()) return value;
        value = System.getProperty(propertyName);
        return value == null || value.isBlank() ? fallback : value;
    }
}
