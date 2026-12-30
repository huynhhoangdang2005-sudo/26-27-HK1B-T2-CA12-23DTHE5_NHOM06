package vn.nhom06.sd.server.service;

/** Lập lịch hủy nội dung đúng thời điểm. Phần cài đặt nằm ở sv2-tu-huy. */
public interface ExpiryScheduler extends AutoCloseable {
    /** Việc cần làm khi một nội dung hết hạn. */
    interface Action {
        void destroy(String messageId) throws Exception;
    }

    void schedule(String messageId, long delayMillis);

    @Override
    void close();
}
