package magicpointer;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Receiver on the Android TV box. The TV app sends the Magic Remote's pointer and buttons over a
 * WebSocket; {@link Pointer} turns them into input on the box. Runs as the adb shell user through
 * app_process, no root needed.
 *
 * <p>Arguments: port, configuration folder (holds {@code token}, {@code buttons.txt} and
 * {@code mouse-apps.txt}), then the addresses allowed to connect. Loopback always may, for tests.
 *
 * <p>Messages, one per text frame, x and y from 0 to 1:
 * <pre>
 * m x y           pointer moved
 * d x y / u x y   wheel (OK) pressed / let go while the pointer is shown
 * w x y ticks     wheel turned, positive is up
 * k code down rep a key, as an Android key code, down 1 or 0, repeat count
 * b name          a colour button: red, green, yellow, blue
 * v text          a line for the log (diagnostics)
 * l               write the items on screen to the log (diagnostics)
 * </pre>
 * The receiver answers with:
 * <pre>
 * h x1 y1 x2 y2   the item under the cursor, which a click would open: the TV app frames it
 * h               no such item
 * p               still connected
 * </pre>
 */
public final class Bridge {
    private static final int MAX_FRAME = 1024, MAX_HEADERS = 60, MAX_LINE = 4096;
    private static volatile Socket current;

    public static void main(String[] args) throws Exception {
        if (args.length < 2) throw new IllegalArgumentException("usage: Bridge <port> <config folder> [allowed address ...]");
        int port = Integer.parseInt(args[0]);
        File dir = new File(args[1]);
        String token = new String(Files.readAllBytes(new File(dir, "token").toPath()), StandardCharsets.UTF_8).trim();
        if (token.length() < 16) throw new IllegalStateException("token too short");
        Set<String> allowed = new HashSet<>(Arrays.asList(args).subList(2, args.length));
        Pointer pointer = new Pointer(new Input(), new Screen(), dir);

        ServerSocket server = new ServerSocket();
        server.setReuseAddress(true);
        server.bind(new InetSocketAddress(port), 4);
        System.out.println("listening on " + port);
        while (true) {
            Socket s = server.accept();
            InetAddress from = s.getInetAddress();
            if (!from.isLoopbackAddress() && !allowed.contains(from.getHostAddress())) {
                s.close();
                continue;
            }
            new Thread(() -> {
                try {
                    serve(s, token, pointer);
                } catch (Exception e) {
                    System.out.println("closed: " + e);
                } finally {
                    try { s.close(); } catch (IOException ignored) { }
                    // A press must not stay held when the TV app goes away in the middle of it.
                    if (current == s) { current = null; pointer.release(); }
                }
            }, "client").start();
        }
    }

    private static void serve(Socket s, String token, Pointer pointer) throws Exception {
        s.setTcpNoDelay(true);
        s.setSoTimeout(15000); // the TV app pings every 5 s
        DataInputStream in = new DataInputStream(new BufferedInputStream(s.getInputStream()));
        String key = null, path = "";
        int lines = 0;
        for (String l; !(l = line(in)).isEmpty(); ) {
            if (++lines > MAX_HEADERS) throw new IOException("too many headers");
            if (l.startsWith("GET ")) path = l.split(" ")[1];
            if (l.toLowerCase(Locale.ROOT).startsWith("sec-websocket-key:")) key = l.substring(18).trim();
        }
        byte[] want = ("/" + token).getBytes(StandardCharsets.UTF_8);
        if (key == null || !MessageDigest.isEqual(want, path.getBytes(StandardCharsets.UTF_8))) throw new IOException("refused");
        byte[] sha = MessageDigest.getInstance("SHA-1")
                .digest((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").getBytes(StandardCharsets.US_ASCII));
        OutputStream out = s.getOutputStream();
        out.write(("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: "
                + Base64.getEncoder().encodeToString(sha) + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        out.flush();

        // Only the TV's newest connection counts: a TV app that comes back replaces its old socket.
        // Local test connections run beside it.
        if (!s.getInetAddress().isLoopbackAddress()) {
            Socket before = current;
            current = s;
            if (before != null) try { before.close(); } catch (IOException ignored) { }
        }
        System.out.println("connected " + s.getInetAddress().getHostAddress());
        Pointer.Reply reply = text -> {
            byte[] d = text.getBytes(StandardCharsets.UTF_8);
            if (d.length > 125) return;
            synchronized (out) {
                out.write(0x81); // one text frame, not masked (server to client)
                out.write(d.length);
                out.write(d);
                out.flush();
            }
        };

        while (true) {
            int b0 = in.readUnsignedByte(), b1 = in.readUnsignedByte(), len = b1 & 127, op = b0 & 15;
            if (len == 126) len = in.readUnsignedShort();
            if (len > MAX_FRAME || (b1 & 128) == 0) throw new IOException("bad frame");
            byte[] mask = new byte[4], data = new byte[len];
            in.readFully(mask);
            in.readFully(data);
            for (int i = 0; i < len; i++) data[i] ^= mask[i & 3];
            if (op == 8) return;
            if (op != 1) continue;
            String[] m = new String(data, StandardCharsets.UTF_8).split(" ");
            try {
                pointer.handle(m, reply);
            } catch (NumberFormatException | ArrayIndexOutOfBoundsException e) {
                System.out.println("ignored " + m[0] + ": " + e);
            }
        }
    }

    private static String line(InputStream in) throws IOException {
        StringBuilder b = new StringBuilder();
        for (int c; (c = in.read()) != '\n'; ) {
            if (c < 0) throw new EOFException();
            if (b.length() > MAX_LINE) throw new IOException("header too long");
            if (c != '\r') b.append((char) c);
        }
        return b.toString();
    }
}
