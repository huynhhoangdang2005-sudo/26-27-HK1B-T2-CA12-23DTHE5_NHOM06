package vn.nhom06.sd.server.service;

import vn.nhom06.sd.protocol.Packet;

/** Gửi gói tin tới người dùng đang online. Trả về false nếu người đó offline. */
public interface Outbox {
    boolean send(long userId, Packet packet);
}
