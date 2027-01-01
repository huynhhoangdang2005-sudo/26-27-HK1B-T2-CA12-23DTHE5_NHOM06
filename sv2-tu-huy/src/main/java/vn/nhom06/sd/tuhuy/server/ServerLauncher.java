package vn.nhom06.sd.tuhuy.server;

import vn.nhom06.sd.server.ServerMain;

/** Điểm chạy Server dành cho IDE: module này chứa cả phần mở rộng tự hủy/truyền tệp. */
public final class ServerLauncher {
    private ServerLauncher() {}

    public static void main(String[] args) throws Exception {
        ServerMain.main(args);
    }
}
