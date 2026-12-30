package vn.nhom06.sd.tuhuy.server;

import vn.nhom06.sd.server.service.ExpiryScheduler;

import java.util.concurrent.DelayQueue;
import java.util.concurrent.Delayed;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Hẹn giờ tự hủy bằng DelayQueue: luồng thợ ngủ tới đúng lúc hết hạn,
 * không phải truy vấn CSDL mỗi giây. DelayQueue an toàn luồng.
 */
public final class DelayQueueScheduler implements ExpiryScheduler {
    private static final Logger LOG = Logger.getLogger(DelayQueueScheduler.class.getName());
    private static final long RETRY_MS = 5_000;

    private static final class Task implements Delayed {
        final String messageId;
        final long dueNanos;   // đồng hồ đơn điệu, không bị ảnh hưởng khi đổi giờ máy

        Task(String messageId, long delayMillis) {
            this.messageId = messageId;
            this.dueNanos = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(Math.max(0, delayMillis));
        }

        @Override
        public long getDelay(TimeUnit unit) {
            return unit.convert(dueNanos - System.nanoTime(), TimeUnit.NANOSECONDS);
        }

        @Override
        public int compareTo(Delayed other) {
            return Long.signum(dueNanos - ((Task) other).dueNanos);
        }
    }

    private final DelayQueue<Task> queue = new DelayQueue<>();
    private final Thread[] workers = new Thread[2];
    private final Action action;

    public DelayQueueScheduler(Action action) {
        this.action = action;
        for (int i = 0; i < workers.length; i++) {
            workers[i] = new Thread(this::work, "expiry-" + i);
            workers[i].setDaemon(true);
            workers[i].start();
        }
    }

    @Override
    public void schedule(String messageId, long delayMillis) {
        queue.put(new Task(messageId, delayMillis));
    }

    private void work() {
        while (!Thread.currentThread().isInterrupted()) {
            Task task;
            try {
                task = queue.take();
            } catch (InterruptedException e) {
                return;
            }
            try {
                action.destroy(task.messageId);
            } catch (Exception e) {
                LOG.log(Level.WARNING, "Destroy failed, retrying: " + task.messageId, e);
                schedule(task.messageId, RETRY_MS);
            }
        }
    }

    @Override
    public void close() {
        for (Thread t : workers) t.interrupt();
    }
}
