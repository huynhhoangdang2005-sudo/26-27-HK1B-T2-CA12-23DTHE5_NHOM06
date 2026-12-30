package vn.nhom06.sd.server;

import vn.nhom06.sd.protocol.Packet;
import vn.nhom06.sd.protocol.PacketType;
import vn.nhom06.sd.server.service.Outbox;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Danh sách người dùng online. Vào/ra được đồng bộ để thông báo trạng thái đúng thứ tự. */
final class OnlineRegistry implements Outbox {
    private final Map<Long, ClientSession> online = new ConcurrentHashMap<>();

    synchronized void login(long userId, String username, String displayName, ClientSession session) {
        ClientSession old = online.put(userId, session);
        if (old != null && old != session) old.close();   // đăng nhập nơi khác: đóng phiên cũ
        broadcast(userId, username, displayName, true);
    }

    synchronized void logout(long userId, String username, String displayName, ClientSession session) {
        if (online.remove(userId, session)) broadcast(userId, username, displayName, false);
    }

    /** Báo cho mọi người khi một tài khoản đổi tên hiển thị. */
    synchronized void profileChanged(long userId, String username, String displayName) {
        broadcast(userId, username, displayName, online.containsKey(userId));
    }

    boolean isOnline(long userId) {
        return online.containsKey(userId);
    }

    @Override
    public boolean send(long userId, Packet packet) {
        ClientSession s = online.get(userId);
        return s != null && s.send(packet);
    }

    private void broadcast(long userId, String username, String displayName, boolean isOnline) {
        Packet p = new Packet(PacketType.USER_STATUS, 0)
                .put("userId", userId).put("username", username)
                .put("displayName", displayName).put("online", isOnline);
        online.forEach((id, s) -> {
            if (id != userId) s.send(p);
        });
    }
}
