package vn.nhom06.sd.protocol;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Map;

/** Đọc/ghi gói tin theo định dạng trong PROTOCOL.md. */
public final class PacketIO {
    private static final int MAGIC = 0x5344;              // "SD"
    private static final int VERSION = 1;
    public static final int MAX_PAYLOAD = 128 * 1024;     // đủ cho khối tệp 64KB
    private static final int MAX_FIELDS = 32;

    private PacketIO() {}

    public static void write(DataOutputStream out, Packet p) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        DataOutputStream payload = new DataOutputStream(buffer);
        payload.writeShort(p.fields().size());
        for (Map.Entry<String, String> e : p.fields().entrySet()) {
            payload.writeUTF(e.getKey());
            payload.writeUTF(e.getValue());
        }
        payload.write(p.body());
        if (buffer.size() > MAX_PAYLOAD) throw new IOException("Packet too large: " + buffer.size());

        out.writeShort(MAGIC);
        out.writeByte(VERSION);
        out.writeByte(p.type().code);
        out.writeInt(p.requestId());
        out.writeInt(buffer.size());
        buffer.writeTo(out);
        out.flush();
    }

    public static Packet read(DataInputStream in) throws IOException {
        if (in.readUnsignedShort() != MAGIC) throw new IOException("Bad magic number");
        if (in.readUnsignedByte() != VERSION) throw new IOException("Unsupported protocol version");
        PacketType type = PacketType.fromCode(in.readUnsignedByte());
        int requestId = in.readInt();
        int length = in.readInt();
        if (length < 2 || length > MAX_PAYLOAD) throw new IOException("Bad payload length " + length);

        byte[] raw = new byte[length];
        in.readFully(raw);
        DataInputStream payload = new DataInputStream(new ByteArrayInputStream(raw));
        int count = payload.readUnsignedShort();
        if (count > MAX_FIELDS) throw new IOException("Too many fields");
        Packet p = new Packet(type, requestId);
        for (int i = 0; i < count; i++) {
            p.put(payload.readUTF(), payload.readUTF());
        }
        return p.body(payload.readAllBytes());
    }
}
