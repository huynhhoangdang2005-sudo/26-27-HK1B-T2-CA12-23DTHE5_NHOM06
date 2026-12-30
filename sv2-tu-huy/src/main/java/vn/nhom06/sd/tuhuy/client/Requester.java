package vn.nhom06.sd.tuhuy.client;

import vn.nhom06.sd.protocol.Packet;
import vn.nhom06.sd.protocol.PacketType;

import java.io.IOException;

/** Phần mạng mà việc truyền tệp cần. Client của SV3 (ClientConnection) cài đặt. */
public interface Requester {
    /**
     * Gửi yêu cầu và chờ trả lời. keyValues là các cặp khóa, giá trị.
     * Server trả ERROR thì ném ServerErrorException.
     */
    Packet request(PacketType type, byte[] body, Object... keyValues) throws IOException;
}
