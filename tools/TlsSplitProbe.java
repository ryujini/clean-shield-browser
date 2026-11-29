import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * SNI 분할(TLS 레코드 쪼개기) 스모크 테스트 (v2.1.3).
 *
 * SniBypassProxy.kt 의 알고리즘을 JDK 만으로 옮긴 참조 구현입니다.
 *  1) 들어온 첫 TLS 레코드를 5바이트 헤더 + 본문 길이만큼 끝까지 읽고
 *  2) 그 레코드를 SNI 호스트명 한가운데에서 두 개의 유효한 Handshake 레코드로 다시 포장해 보냅니다.
 * 그리고 실제 TLS 클라이언트(jsse)로 핸드셰이크를 끝낸 뒤 HTTPS GET 이 200 인지 확인합니다.
 *
 * 빌드/실행 (CI 의 JDK 17):
 *   javac -d out tools/TlsSplitProbe.java
 *   java -cp out TlsSplitProbe jusocon29.com
 */
public final class TlsSplitProbe {

    private static final int MAX_TLS_RECORD = 16384;

    public static void main(String[] args) throws Exception {
        String host = args.length > 0 ? args[0] : "jusocon29.com";
        int attempts = 3;
        Exception last = null;
        for (int attempt = 1; attempt <= attempts; attempt++) {
            try {
                int code = probe(host);
                System.out.println("[probe] attempt " + attempt + ": HTTP " + code);
                if (code == 200) {
                    System.out.println("SMOKE OK: " + host + " TLS split handshake -> HTTP 200");
                    return;
                }
                last = new IllegalStateException("HTTP " + code);
            } catch (Exception e) {
                last = e;
                System.out.println("[probe] attempt " + attempt + " failed: " + e);
            }
            Thread.sleep(1500L);
        }
        System.out.println("SMOKE FAILED: " + host + " (" + last + ")");
        System.exit(1);
    }

    /** 로컬 프록시를 하나 띄우고, 그 앞으로 TLS 클라이언트를 붙여 GET 을 보냅니다. */
    private static int probe(String host) throws Exception {
        ServerSocket server = new ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"));
        final Exception[] proxyError = new Exception[1];
        Thread proxy = new Thread(() -> {
            try (Socket client = server.accept()) {
                handle(client, host);
            } catch (Exception e) {
                proxyError[0] = e;
            } finally {
                try {
                    server.close();
                } catch (Exception ignored) {
                }
            }
        }, "probe-proxy");
        proxy.setDaemon(true);
        proxy.start();

        Socket raw = new Socket("127.0.0.1", server.getLocalPort());
        raw.setSoTimeout(20000);
        SSLSocket ssl = (SSLSocket) SSLSocketFactory.getDefault()
                .createSocket(raw, host, 443, true);
        ssl.setSoTimeout(20000);
        ssl.startHandshake();
        System.out.println("[probe] TLS handshake done: " + ssl.getSession().getProtocol()
                + " / " + ssl.getSession().getCipherSuite());

        Writer writer = new OutputStreamWriter(ssl.getOutputStream(), StandardCharsets.ISO_8859_1);
        writer.write("GET / HTTP/1.1\r\nHost: " + host + "\r\nUser-Agent: jini-sni-probe\r\n"
                + "Accept: */*\r\nConnection: close\r\n\r\n");
        writer.flush();

        String statusLine = readLine(ssl.getInputStream());
        ssl.close();
        if (proxyError[0] != null) {
            throw proxyError[0];
        }
        System.out.println("[probe] status: " + statusLine);
        if (statusLine == null || !statusLine.startsWith("HTTP/")) {
            throw new IllegalStateException("no HTTP status line: " + statusLine);
        }
        String[] parts = statusLine.split(" ");
        return parts.length > 1 ? Integer.parseInt(parts[1]) : 0;
    }

    /** 클라이언트 ↔ 실제 서버 사이에서 첫 ClientHello 만 쪼개 보내고 나머지는 그대로 중계합니다. */
    private static void handle(Socket client, String host) throws Exception {
        Socket upstream = new Socket();
        upstream.connect(new InetSocketAddress(host, 443), 15000);
        upstream.setTcpNoDelay(true);
        client.setTcpNoDelay(true);

        byte[] hello = readFirstRecord(client.getInputStream());
        List<byte[]> parts = split(hello);
        System.out.println("[probe] first record " + hello.length + " bytes -> records "
                + parts.size() + " " + sizes(parts));

        OutputStream up = upstream.getOutputStream();
        // 첫 레코드는 1바이트 + 나머지로 TCP 조각까지 나눕니다.
        for (byte[] part : parts) {
            up.write(part, 0, 1);
            up.flush();
            if (part.length > 1) {
                up.write(part, 1, part.length - 1);
                up.flush();
            }
        }

        Thread down = new Thread(() -> relay(upstream, client), "probe-down");
        down.setDaemon(true);
        down.start();
        relay(client, upstream);
        upstream.close();
    }

    private static void relay(Socket from, Socket to) {
        byte[] buffer = new byte[32768];
        try {
            InputStream in = from.getInputStream();
            OutputStream out = to.getOutputStream();
            while (true) {
                int read = in.read(buffer);
                if (read < 0) {
                    break;
                }
                out.write(buffer, 0, read);
                out.flush();
            }
        } catch (Exception ignored) {
        }
        try {
            to.shutdownOutput();
        } catch (Exception ignored) {
        }
    }

    private static byte[] readFirstRecord(InputStream in) throws Exception {
        byte[] header = readFully(in, 5);
        if (header == null) {
            throw new IllegalStateException("connection closed before TLS header");
        }
        if ((header[0] & 0xFF) != 0x16) {
            return header;
        }
        int length = ((header[3] & 0xFF) << 8) | (header[4] & 0xFF);
        if (length <= 0 || length > MAX_TLS_RECORD) {
            return header;
        }
        byte[] body = readFully(in, length);
        if (body == null) {
            return header;
        }
        byte[] record = new byte[5 + length];
        System.arraycopy(header, 0, record, 0, 5);
        System.arraycopy(body, 0, record, 5, length);
        return record;
    }

    private static byte[] readFully(InputStream in, int count) throws Exception {
        byte[] buffer = new byte[count];
        int offset = 0;
        while (offset < count) {
            int read = in.read(buffer, offset, count - offset);
            if (read < 0) {
                return offset > 0 ? copyOf(buffer, offset) : null;
            }
            offset += read;
        }
        return buffer;
    }

    /** SNI 한가운데서 끊어 두 개의 Handshake 레코드로 다시 포장합니다. */
    private static List<byte[]> split(byte[] hello) {
        List<byte[]> out = new ArrayList<>();
        int cut = splitPoint(hello);
        if (hello.length < 8 || (hello[0] & 0xFF) != 0x16 || cut <= 5 || cut >= hello.length) {
            out.add(hello);
            return out;
        }
        out.add(newRecord(hello[1], hello[2], hello, 5, cut - 5));
        out.add(newRecord(hello[1], hello[2], hello, cut, hello.length - cut));
        return out;
    }

    private static byte[] newRecord(byte major, byte minor, byte[] source, int offset, int length) {
        byte[] out = new byte[5 + length];
        out[0] = 0x16;
        out[1] = major;
        out[2] = minor;
        out[3] = (byte) ((length >> 8) & 0xFF);
        out[4] = (byte) (length & 0xFF);
        System.arraycopy(source, offset, out, 5, length);
        return out;
    }

    private static int splitPoint(byte[] data) {
        if (data.length < 6) {
            return data.length / 2;
        }
        if ((data[0] & 0xFF) != 0x16) {
            return 1;
        }
        int[] sni = serverNameOffset(data);
        if (sni != null && sni[1] > 1 && sni[0] + sni[1] <= data.length) {
            return sni[0] + Math.max(1, sni[1] / 2);
        }
        return Math.min(5, data.length - 1);
    }

    /** ClientHello 안 server_name 의 {시작, 길이}. 없으면 null. */
    private static int[] serverNameOffset(byte[] data) {
        if (data.length < 44) {
            return null;
        }
        int p = 9 + 2 + 32;
        if (p >= data.length) {
            return null;
        }
        p += 1 + (data[p] & 0xFF);
        if (p + 2 > data.length) {
            return null;
        }
        int cipherLen = u16(data, p);
        p += 2 + cipherLen;
        if (p >= data.length) {
            return null;
        }
        p += 1 + (data[p] & 0xFF);
        if (p + 2 > data.length) {
            return null;
        }
        int end = Math.min(data.length, p + 2 + u16(data, p));
        p += 2;
        while (p + 4 <= end) {
            int type = u16(data, p);
            int len = u16(data, p + 2);
            int body = p + 4;
            if (body + len > end) {
                break;
            }
            if (type == 0x0000) {
                int q = body + 2;
                while (q + 3 <= body + len) {
                    int nameType = data[q] & 0xFF;
                    int nameLen = u16(data, q + 1);
                    int start = q + 3;
                    if (start + nameLen > body + len) {
                        break;
                    }
                    if (nameType == 0) {
                        return new int[]{start, nameLen};
                    }
                    q = start + nameLen;
                }
                return null;
            }
            p = body + len;
        }
        return null;
    }

    private static int u16(byte[] data, int at) {
        if (at + 1 >= data.length) {
            return 0;
        }
        return ((data[at] & 0xFF) << 8) | (data[at + 1] & 0xFF);
    }

    private static byte[] copyOf(byte[] source, int length) {
        byte[] out = new byte[length];
        System.arraycopy(source, 0, out, 0, length);
        return out;
    }

    private static String sizes(List<byte[]> parts) {
        StringBuilder builder = new StringBuilder("[");
        for (int i = 0; i < parts.size(); i++) {
            if (i > 0) {
                builder.append(", ");
            }
            builder.append(parts.get(i).length);
        }
        return builder.append(']').toString();
    }

    private static String readLine(InputStream in) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            int b;
            while ((b = in.read()) >= 0) {
                if (b == '\n') {
                    break;
                }
                if (b != '\r') {
                    out.write(b);
                }
                if (out.size() > 4096) {
                    break;
                }
            }
        } catch (Exception ignored) {
        }
        return out.size() == 0 ? null : new String(out.toByteArray(), StandardCharsets.ISO_8859_1);
    }
}
