package vn.nhom06.sd.protocol;

import java.util.LinkedHashMap;
import java.util.Map;

/** Một gói tin: loại, mã yêu cầu, các trường chữ và phần dữ liệu nhị phân. */
public final class Packet {
    private final PacketType type;
    private final int requestId;          // 0 = Server tự đẩy, không trả lời yêu cầu nào
    private final Map<String, String> fields = new LinkedHashMap<>();
    private byte[] body = new byte[0];

    public Packet(PacketType type, int requestId) {
        this.type = type;
        this.requestId = requestId;
    }

    public Packet put(String key, Object value) {
        fields.put(key, String.valueOf(value));
        return this;
    }

    public Packet body(byte[] data) {
        this.body = data;
        return this;
    }

    public PacketType type() { return type; }
    public int requestId() { return requestId; }
    public byte[] body() { return body; }
    public Map<String, String> fields() { return fields; }
    public String get(String key) { return fields.get(key); }

    public String require(String key) {
        String v = fields.get(key);
        if (v == null) throw new IllegalArgumentException("Thiếu trường " + key);
        return v;
    }

    public long requireLong(String key) {
        try {
            return Long.parseLong(require(key));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Trường " + key + " phải là số");
        }
    }
}
