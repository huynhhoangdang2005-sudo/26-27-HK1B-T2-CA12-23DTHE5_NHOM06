import vn.nhom06.sd.protocol.Connections;
import vn.nhom06.sd.protocol.Packet;
import vn.nhom06.sd.protocol.PacketIO;
import vn.nhom06.sd.protocol.PacketType;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedList;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Predicate;

/** Kiem thu dau-cuoi voi Server dang chay. Dung: java -cp "dist/*" sv1-server/tools/SmokeTest.java [host] [port] [tls] */
public class SmokeTest {
    static String host = "127.0.0.1";
    static int port = 5555;
    static boolean tls = false;
    static int passed = 0;

    static class Client implements AutoCloseable {
        final Socket socket;
        final DataOutputStream out;
        final LinkedList<Packet> inbox = new LinkedList<>();
        int next = 1;

        Client() throws IOException {
            socket = Connections.open(host, port, tls);
            out = new DataOutputStream(socket.getOutputStream());
            DataInputStream in = new DataInputStream(socket.getInputStream());
            Thread t = new Thread(() -> {
                try {
                    while (true) {
                        Packet p = PacketIO.read(in);
                        synchronized (inbox) { inbox.add(p); inbox.notifyAll(); }
                    }
                } catch (IOException ignored) { }
            });
            t.setDaemon(true);
            t.start();
        }

        Packet await(Predicate<Packet> match, long ms) throws InterruptedException {
            long end = System.currentTimeMillis() + ms;
            synchronized (inbox) {
                while (true) {
                    for (Packet p : inbox) {
                        if (match.test(p)) { inbox.remove(p); return p; }
                    }
                    long wait = end - System.currentTimeMillis();
                    if (wait <= 0) return null;
                    inbox.wait(wait);
                }
            }
        }

        Packet call(Packet p) throws Exception {
            PacketIO.write(out, p);
            Packet r = await(x -> x.requestId() == p.requestId(), 15000);
            if (r == null) throw new IllegalStateException("No reply for " + p.type());
            return r;
        }

        Packet req(PacketType type) { return new Packet(type, next++); }

        Packet push(PacketType type, String messageId, long ms) throws InterruptedException {
            return await(p -> p.type() == type && messageId.equals(p.get("messageId")), ms);
        }

        Packet register(String u) throws Exception {
            return call(req(PacketType.REGISTER).put("username", u).put("password", "secret123").put("displayName", u)
                    .put("publicKey", "test-public").put("privateKey", "test-private"));
        }

        Packet login(String u, String pw) throws Exception {
            return call(req(PacketType.LOGIN).put("username", u).put("password", pw));
        }

        String send(long to, int ttl, String text) throws Exception {
            Packet r = call(req(PacketType.SEND_MESSAGE).put("to", to).put("ttl", ttl)
                    .body(text.getBytes(StandardCharsets.UTF_8)));
            check(r.type() == PacketType.OK, "send accepted");
            return r.get("messageId");
        }

        Packet open(String id) throws Exception {
            return call(req(PacketType.OPEN_MESSAGE).put("messageId", id));
        }

        @Override public void close() throws IOException { socket.close(); }
    }

    static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError("FAILED: " + what);
        passed++;
    }

    static boolean isError(Packet p, String code) {
        return p.type() == PacketType.ERROR && code.equals(p.get("code"));
    }

    public static void main(String[] args) throws Exception {
        if (args.length > 0) host = args[0];
        if (args.length > 1) port = Integer.parseInt(args[1]);
        if (args.length > 2) tls = args[2].equals("tls");
        String s = Long.toString(System.currentTimeMillis() % 100_000_000);
        String ua = "a_" + s, ub = "b_" + s, uc = "c_" + s;

        try (Client a = new Client(); Client b = new Client(); Client c = new Client()) {
            long ida = Long.parseLong(a.register(ua).get("userId"));
            long idb = Long.parseLong(b.register(ub).get("userId"));
            c.register(uc);
            check(isError(a.register(ua), "USERNAME_TAKEN"), "duplicate username rejected");
            check(isError(a.call(a.req(PacketType.USER_LIST)), "UNAUTHENTICATED"), "login required");
            check(isError(a.login(ua, "wrong-password"), "BAD_CREDENTIALS"), "wrong password rejected");
            check(a.login(ua, "secret123").type() == PacketType.OK, "login A");

            String id = a.send(idb, 5, "hello offline B");
            check(b.login(ub, "secret123").type() == PacketType.OK, "login B");
            check(b.push(PacketType.NEW_MESSAGE, id, 5000) != null, "offline message delivered at login");
            check(a.await(p -> p.type() == PacketType.USER_STATUS && ub.equals(p.get("username")), 5000) != null,
                    "A sees B online");
            c.login(uc, "secret123");
            check(isError(c.open(id), "NOT_FOUND"), "third user cannot open");

            long start = System.currentTimeMillis();
            Packet content = b.open(id);
            check(content.type() == PacketType.MESSAGE_CONTENT
                    && "hello offline B".equals(new String(content.body(), StandardCharsets.UTF_8))
                    && "5".equals(content.get("ttl")), "content and ttl");
            check(a.push(PacketType.SEEN, id, 3000) != null, "sender told: seen");
            check(isError(b.open(id), "NOT_FOUND"), "view once");
            check(b.push(PacketType.EXPIRED, id, 9000) != null, "recipient told: expired");
            long took = System.currentTimeMillis() - start;
            check(a.push(PacketType.EXPIRED, id, 3000) != null, "sender told: expired");
            check(took >= 4500 && took <= 7000, "expired on time, took " + took + " ms");

            // Nguoi gui offline luc tin duoc xem va bi huy
            String id2 = a.send(idb, 5, "sender goes away");
            a.call(a.req(PacketType.LOGOUT));
            b.open(id2);
            check(b.push(PacketType.EXPIRED, id2, 9000) != null, "second message expired");
            a.login(ua, "secret123");
            check(a.push(PacketType.SEEN, id2, 3000) != null, "missed SEEN delivered");
            check(a.push(PacketType.EXPIRED, id2, 3000) != null, "missed EXPIRED delivered");

            check(isError(a.call(a.req(PacketType.SEND_MESSAGE).put("to", idb).put("ttl", 1)
                    .body(new byte[]{1})), "BAD_REQUEST"), "ttl too small");
            check(isError(a.call(a.req(PacketType.SEND_MESSAGE).put("to", ida).put("ttl", 10)
                    .body(new byte[]{1})), "NOT_FOUND"), "cannot send to self");

            try (Socket bad = new Socket(host, port)) {
                bad.setSoTimeout(5000);
                bad.getOutputStream().write("GET / HTTP/1.1\r\n\r\n".getBytes());
                // Doc den khi Server dong (voi TLS se nhan vai byte canh bao truoc).
                try { bad.getInputStream().readAllBytes(); } catch (java.net.SocketException reset) { }
                check(true, "garbage connection closed");
            }
            check(a.call(a.req(PacketType.PING)).type() == PacketType.OK, "server still alive");

            // 30 client dong thoi cung gui cho B
            var pool = Executors.newFixedThreadPool(30);
            List<Future<String>> jobs = new ArrayList<>();
            List<Client> many = new ArrayList<>();
            for (int i = 0; i < 30; i++) {
                Client x = new Client();
                many.add(x);
                String u = "u" + i + "_" + s;
                jobs.add(pool.submit(() -> {
                    x.register(u);
                    x.login(u, "secret123");
                    return x.send(idb, 60, "from " + u);
                }));
            }
            for (Future<String> job : jobs) {
                String mid = job.get();
                check(b.push(PacketType.NEW_MESSAGE, mid, 10000) != null, "concurrent message reached B");
            }
            pool.shutdown();
            for (Client x : many) x.close();
        }
        System.out.println("PASSED " + passed + " checks");
    }
}
