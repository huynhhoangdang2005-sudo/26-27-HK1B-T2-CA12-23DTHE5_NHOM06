package vn.nhom06.sd.server.ext;

import vn.nhom06.sd.server.service.ExpiryScheduler;
import vn.nhom06.sd.server.service.MessageService;

import java.io.IOException;
import java.sql.SQLException;

/**
 * Điểm nối giữa Server (SV1) và phần truyền tệp, tự hủy (SV2).
 * Server tìm bản cài đặt bằng ServiceLoader nên SV1 không phụ thuộc mã của SV2.
 */
public interface ServerExtension {
    ExpiryScheduler scheduler(ExpiryScheduler.Action action);

    /** Gọi một lần lúc khởi động, sau khi đã kết nối được CSDL. */
    void init(MessageService messages) throws IOException, SQLException;

    /** Tạo bộ xử lý tệp cho một người vừa đăng nhập. */
    UserFiles openFor(long userId);
}
