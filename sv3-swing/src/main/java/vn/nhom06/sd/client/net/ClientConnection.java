package vn.nhom06.sd.client.net;

import vn.nhom06.sd.protocol.Connections;
import vn.nhom06.sd.protocol.Packet;
import vn.nhom06.sd.protocol.PacketIO;
import vn.nhom06.sd.protocol.PacketType;
import vn.nhom06.sd.protocol.ServerErrorException;
import vn.nhom06.sd.tuhuy.client.Requester;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.Socket;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * Kết nối của Client: một luồng đọc riêng, ghép trả lời với yêu cầu bằng requestId,
 * gói Server tự đẩy được chuyển cho listener. Gửi PING mỗi 30 giây.
 */
public final class ClientConnection implements Requester, AutoCloseable {
    private static final int REPLY_TIMEOUT_SECONDS = 30;

    private final Socket socket;
    private final DataOutputStream out;
    private final Map<Integer, CompletableFuture<Packet>> waiting = new ConcurrentHashMap<>();
    private final AtomicInteger nextId = new AtomicInteger(1);
    private final AtomicBoolean closed = new AtomicBoolean();
    private final ScheduledExecutorService pinger = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "ping");
        t.setDaemon(true);
        return t;
    });

    private final Object listenerLock = new Object();
    private final List<Packet> early = new ArrayList<>();   // đến trước khi giao diện sẵn sàng
    private Consumer<Packet> pushListener;
    private Runnable closeListener;

    public ClientConnection(String host, int port, boolean tls) throws IOException {
        socket = Connections.open(host, port, tls);
        out = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));
        DataInputStream in = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
        Thread reader = new Thread(() -> read(in), "reader");
        reader.setDaemon(true);
        reader.start();
        pinger.scheduleWithFixedDelay(this::ping, 30, 30, TimeUnit.SECONDS);
    }

    @Override
    public Packet request(PacketType type, byte[] body, Object... keyValues) throws IOException {
        int id = nextId.getAndIncrement();
        Packet p = new Packet(type, id).body(body);
        for (int i = 0; i < keyValues.length; i += 2) p.put((String) keyValues[i], keyValues[i + 1]);
        CompletableFuture<Packet> reply = new CompletableFuture<>();
        waiting.put(id, reply);
        try {
            if (closed.get()) throw new IOException("Mất kết nối tới Server");
            synchronized (out) {
                PacketIO.write(out, p);
            }
            Packet r = reply.get(REPLY_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            if (r.type() == PacketType.ERROR) {
                throw new ServerErrorException(r.get("code"), r.get("message"));
            }
            return r;
        } catch (ExecutionException e) {
            throw new IOException("Mất kết nối tới Server");
        } catch (TimeoutException e) {
            throw new IOException("Server không trả lời");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Bị gián đoạn");
        } finally {
            waiting.remove(id);
        }
    }

    public void setPushListener(Consumer<Packet> listener) {
        synchronized (listenerLock) {
            pushListener = listener;
            early.forEach(listener);
            early.clear();
        }
    }

    public void setCloseListener(Runnable listener) {
        synchronized (listenerLock) {
            closeListener = listener;
            if (closed.get()) listener.run();
        }
    }

    private void read(DataInputStream in) {
        try {
            while (!closed.get()) {
                Packet p = PacketIO.read(in);
                if (p.requestId() != 0) {
                    CompletableFuture<Packet> reply = waiting.get(p.requestId());
                    if (reply != null) reply.complete(p);
                } else {
                    synchronized (listenerLock) {
                        if (pushListener == null) early.add(p);
                        else pushListener.accept(p);
                    }
                }
            }
        } catch (IOException e) {
            // rơi xuống đóng kết nối
        } finally {
            disconnect(true);
        }
    }

    private void ping() {
        try {
            request(PacketType.PING, new byte[0]);
        } catch (IOException e) {
            disconnect(true);
        }
    }

    private void disconnect(boolean notify) {
        if (!closed.compareAndSet(false, true)) return;
        try {
            socket.close();
        } catch (IOException ignored) {
            // đang đóng
        }
        pinger.shutdownNow();
        IOException lost = new IOException("Mất kết nối");
        waiting.values().forEach(f -> f.completeExceptionally(lost));
        if (notify) {
            synchronized (listenerLock) {
                if (closeListener != null) closeListener.run();
            }
        }
    }

    /** Client chủ động đóng: không gọi closeListener. */
    @Override
    public void close() {
        disconnect(false);
    }
}
