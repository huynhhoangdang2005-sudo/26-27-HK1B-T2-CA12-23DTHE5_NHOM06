package vn.nhom06.sd.server.service;

/** Lỗi nghiệp vụ, được trả về Client dưới dạng gói ERROR. */
public final class RequestException extends Exception {
    private static final long serialVersionUID = 1L;
    private final String code;

    public RequestException(String code, String message) {
        super(message);
        this.code = code;
    }

    public String code() {
        return code;
    }
}
