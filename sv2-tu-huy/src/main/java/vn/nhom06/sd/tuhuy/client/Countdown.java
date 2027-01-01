package vn.nhom06.sd.tuhuy.client;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Đếm ngược phía Client theo TTL Server gửi. Dùng đồng hồ đơn điệu nên
 * không phụ thuộc giờ trên máy. Listener được gọi từ luồng hẹn giờ.
 */
public final class Countdown implements AutoCloseable {
    private static final Logger LOG = Logger.getLogger(Countdown.class.getName());

    public interface Listener {
        void tick(String messageId, long secondsLeft);

        void expired(String messageId);
    }

    private final Map<String, Long> deadlines = new ConcurrentHashMap<>();
    private final ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "countdown");
        t.setDaemon(true);
        return t;
    });
    private final Listener listener;

    public Countdown(Listener listener) {
        this.listener = listener;
        timer.scheduleAtFixedRate(this::check, 200, 200, TimeUnit.MILLISECONDS);
    }

    public void start(String messageId, long ttlSeconds) {
        deadlines.put(messageId, System.nanoTime() + TimeUnit.SECONDS.toNanos(ttlSeconds));
        listener.tick(messageId, ttlSeconds);
    }

    public void cancel(String messageId) {
        deadlines.remove(messageId);
    }

    /** Trả về true nếu còn ít nhất một nội dung đang trong thời gian tự hủy. */
    public boolean hasActive() {
        return !deadlines.isEmpty();
    }

    private void check() {
        long now = System.nanoTime();
        deadlines.forEach((id, deadline) -> {
            try {
                long left = deadline - now;
                if (left > 0) {
                    listener.tick(id, (left + 999_999_999L) / 1_000_000_000L);
                } else if (deadlines.remove(id, deadline)) {
                    listener.expired(id);
                }
            } catch (RuntimeException e) {
                // Một lỗi không được làm dừng bộ đếm của các tin khác.
                LOG.log(Level.WARNING, "Countdown listener failed", e);
            }
        });
    }

    @Override
    public void close() {
        timer.shutdownNow();
        deadlines.clear();
    }
}
