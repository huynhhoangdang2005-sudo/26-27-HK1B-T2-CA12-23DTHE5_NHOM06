package vn.nhom06.sd.protocol;

import java.io.IOException;

/** Phía Client: Server trả về gói ERROR. */
public final class ServerErrorException extends IOException {
    private static final long serialVersionUID = 1L;
    private final String code;

    public ServerErrorException(String code, String message) {
        super(message);
        this.code = code;
    }

    public String code() {
        return code;
    }
}
