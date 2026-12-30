import vn.nhom06.sd.client.app.ChatClient;
import vn.nhom06.sd.protocol.ServerErrorException;
import vn.nhom06.sd.tuhuy.client.TempStore;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Random;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * Kiem thu ca 3 phan voi Server dang chay.
 * java -cp "dist/*" sv3-swing/tools/EndToEndTest.java [host] [port] [tls] [thu-muc-tep-cua-server]
 */
public class EndToEndTest {
    static String host = "127.0.0.1";
    static int port = 5555;
    static boolean tls = false;
    static Path serverFiles;
    static int passed = 0;

    static class Peer implements ChatClient.Events, AutoCloseable {
        final ChatClient client;
        final String username;
        long id;
        final BlockingQueue<ChatClient.Incoming> messages = new LinkedBlockingQueue<>();
        final BlockingQueue<String> seen = new LinkedBlockingQueue<>();
        final BlockingQueue<String> expired = new LinkedBlockingQueue<>();

        Peer(String username) throws Exception {
            this.username = username;
            client = new ChatClient(host, port, tls);
        }

        Peer login(String password) throws Exception {
            client.login(username, password.toCharArray());
            client.listen(this);
            return this;
        }

        public void onUser(ChatClient.User user) { }
        public void onMessage(ChatClient.Incoming m) { messages.add(m); }
        public void onSeen(String messageId) { seen.add(messageId); }
        public void onExpired(String messageId) { expired.add(messageId); }
        public void onDisconnected() { }
        public void close() { client.close(); }
    }

    static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError("FAILED: " + what);
        passed++;
    }

    static <T> T next(BlockingQueue<T> queue, int seconds, String what) throws InterruptedException {
        T value = queue.poll(seconds, TimeUnit.SECONDS);
        check(value != null, what);
        return value;
    }

    interface Call {
        void run() throws Exception;
    }

    static void expectError(String code, Call call, String what) throws Exception {
        try {
            call.run();
            check(false, what);
        } catch (ServerErrorException e) {
            check(e.code().equals(code), what + " (" + e.code() + ")");
        }
    }

    static long serverFileCount() throws Exception {
        try (var files = Files.list(serverFiles)) {
            return files.filter(f -> f.toString().endsWith(".sdf")).count();
        }
    }

    public static void main(String[] args) throws Exception {
        if (args.length > 0) host = args[0];
        if (args.length > 1) port = Integer.parseInt(args[1]);
        if (args.length > 2) tls = args[2].equals("tls");
        if (args.length > 3) serverFiles = Path.of(args[3]);
        String s = Long.toString(System.currentTimeMillis() % 100_000_000);
        String pass = "mật khẩu 123";

        Peer a = new Peer("alice_" + s);
        Peer b = new Peer("bob_" + s);
        Peer c = new Peer("carol_" + s);
        try (a; b; c; TempStore temp = new TempStore()) {
            a.client.register(a.username, pass.toCharArray(), "Alice Nguyễn");
            b.client.register(b.username, pass.toCharArray(), "Bình");
            c.client.register(c.username, pass.toCharArray(), "Chi");
            expectError("BAD_CREDENTIALS", () -> a.login("sai mật khẩu"), "wrong password");
            a.login(pass);
            c.login(pass);
            b.id = a.client.users().stream().filter(u -> u.username().equals(b.username))
                    .findFirst().orElseThrow().id();

            // Tin gui khi B offline, A doi mat khau khong lien quan toi B
            String offline = a.client.sendText(b.id, "Xin chào Bình, tin này sẽ tự hủy", 5);
            b.login(pass);
            var m = next(b.messages, 5, "offline text delivered");
            check(m.messageId().equals(offline) && !m.file(), "right message");
            expectError("NOT_FOUND", () -> c.client.openText(m), "third user cannot open");
            long start = System.nanoTime();
            var text = b.client.openText(m);
            check(text.text().equals("Xin chào Bình, tin này sẽ tự hủy") && text.ttl() == 5, "decrypted text");
            check(next(a.seen, 3, "seen notice").equals(offline), "seen id");
            expectError("NOT_FOUND", () -> b.client.openText(m), "view once");
            check(next(b.expired, 9, "recipient expired").equals(offline), "expired id");
            next(a.expired, 3, "sender expired");
            long ms = (System.nanoTime() - start) / 1_000_000;
            check(ms >= 4500 && ms <= 7000, "destroyed on time: " + ms);

            // Tep: nhieu khoi, ten tieng Viet
            byte[] data = new byte[3 * 1024 * 1024 + 123];
            new Random(1).nextBytes(data);
            Path dir = Files.createTempDirectory("e2e");
            Path file = Files.write(dir.resolve("báo cáo nhóm 6.pdf"), data);
            long before = serverFiles == null ? 0 : serverFileCount();
            long[] last = new long[2];
            String fileId = a.client.sendFile(b.id, file, 6, (done, total) -> { last[0] = done; last[1] = total; });
            check(last[0] == last[1] && last[1] > data.length, "upload progress complete");
            var fm = next(b.messages, 5, "file notice");
            check(fm.file() && fm.messageId().equals(fileId), "file message");
            expectError("NOT_FOUND", () -> c.client.openFile(fm, temp, (x, y) -> { }), "third user cannot download");
            if (serverFiles != null) {
                check(serverFileCount() == before + 1, "stored on server disk");
                try (var files = Files.list(serverFiles)) {
                    Path stored = files.max((x, y) -> Long.compare(x.toFile().lastModified(), y.toFile().lastModified()))
                            .orElseThrow();
                    check(!Arrays.equals(Arrays.copyOf(Files.readAllBytes(stored), 64), Arrays.copyOf(data, 64)),
                            "server copy is encrypted");
                }
            }
            var opened = b.client.openFile(fm, temp, (done, total) -> { });
            check(Arrays.equals(Files.readAllBytes(opened.path()), data), "file content identical");
            check(opened.path().getFileName().toString().equals("báo cáo nhóm 6.pdf"), "file name kept");
            check(next(a.seen, 3, "file seen").equals(fileId), "file seen id");
            check(next(b.expired, 10, "file expired").equals(fileId), "file expired id");
            temp.delete(fileId);
            check(!Files.exists(opened.path()), "temp file removed");
            if (serverFiles != null) check(serverFileCount() == before, "server file removed");

            // Tep rong
            Path empty = Files.write(dir.resolve("rong.txt"), new byte[0]);
            a.client.sendFile(b.id, empty, 5, (x, y) -> { });
            var em = next(b.messages, 5, "empty file notice");
            check(Files.size(b.client.openFile(em, temp, (x, y) -> { }).path()) == 0, "empty file works");
            next(b.expired, 9, "empty file expired");
            Files.delete(file);
            Files.delete(empty);
            Files.delete(dir);

            // Doi mat khau: tin gui truoc van giai ma duoc
            String kept = a.client.sendText(b.id, "trước khi đổi mật khẩu", 5);
            next(b.messages, 5, "pending before password change");
            expectError("BAD_CREDENTIALS", () -> b.client.updateProfile("Bình", "sai rồi nhé".toCharArray(),
                    "moi123456".toCharArray()), "old password required");
            b.client.updateProfile("Bình Trần", pass.toCharArray(), "moi123456".toCharArray());
            b.close();
            try (Peer b2 = new Peer(b.username)) {
                expectError("BAD_CREDENTIALS", () -> b2.login(pass), "old password no longer works");
                b2.login("moi123456");
                check(b2.client.displayName().equals("Bình Trần"), "profile saved");
                var again = next(b2.messages, 5, "redelivered after relogin");
                check(again.messageId().equals(kept), "same message");
                check(b2.client.openText(again).text().equals("trước khi đổi mật khẩu"), "key survives change");
                next(b2.expired, 9, "expired after relogin");
            }
        }
        System.out.println("PASSED " + passed + " checks");
    }
}
