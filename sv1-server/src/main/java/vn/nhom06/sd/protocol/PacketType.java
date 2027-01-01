package vn.nhom06.sd.protocol;

import java.io.IOException;

/** Loại gói tin. Client và Server dùng chung; không đổi mã số đã cấp. */
public enum PacketType {
    REGISTER(1), LOGIN(2), LOGOUT(3), PING(4), UPDATE_PROFILE(5),
    USER_LIST(10), USER_STATUS(11), GET_PUBLIC_KEY(12),
    SEND_MESSAGE(20), NEW_MESSAGE(21), OPEN_MESSAGE(22), MESSAGE_CONTENT(23),
    SEEN(24), EXPIRED(25),
    FILE_OFFER(30), FILE_CHUNK(31), FILE_END(32), FILE_DOWNLOAD(33), FILE_CANCEL(34),
    NOTICE_ACK(35), HISTORY(27),
    OK(100), ERROR(101);

    public final int code;

    PacketType(int code) {
        this.code = code;
    }

    static PacketType fromCode(int code) throws IOException {
        for (PacketType t : values()) {
            if (t.code == code) return t;
        }
        throw new IOException("Unknown packet type " + code);
    }
}
