package vn.nhom06.sd.protocol;

import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;

/** Phía Client: mở kết nối tới Server, có hoặc không có TLS. */
public final class Connections {
    private static final int TIMEOUT_MS = 10_000;

    private Connections() {}

    /**
     * Khi tls = true, chứng chỉ được kiểm tra theo truststore của JVM
     * (-Djavax.net.ssl.trustStore=...) và phải ghi đúng địa chỉ host.
     */
    public static Socket open(String host, int port, boolean tls) throws IOException {
        Socket plain = new Socket();
        try {
            plain.connect(new InetSocketAddress(host, port), TIMEOUT_MS);
            if (!tls) return plain;
            SSLSocket secure = (SSLSocket) ((SSLSocketFactory) SSLSocketFactory.getDefault())
                    .createSocket(plain, host, port, true);
            SSLParameters params = secure.getSSLParameters();
            params.setEndpointIdentificationAlgorithm("HTTPS");
            secure.setSSLParameters(params);
            secure.setSoTimeout(TIMEOUT_MS);
            secure.startHandshake();
            secure.setSoTimeout(0);
            return secure;
        } catch (IOException e) {
            plain.close();
            throw e;
        }
    }
}
