package vn.nhom06.sd.server.ext;

import vn.nhom06.sd.protocol.Packet;
import vn.nhom06.sd.server.service.RequestException;

import java.io.IOException;
import java.sql.SQLException;

/** Xử lý các gói FILE_* của một phiên đăng nhập. Chỉ được gọi từ luồng đọc của phiên đó. */
public interface UserFiles extends AutoCloseable {
    Packet handle(Packet request) throws RequestException, SQLException, IOException;

    /** Đóng phiên: bỏ các lượt tải lên dở dang. */
    @Override
    void close();
}
