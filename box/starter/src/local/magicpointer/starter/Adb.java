package local.magicpointer.starter;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.math.BigInteger;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.interfaces.RSAPublicKey;
import java.util.Base64;

/** Just enough of an adb client to run one shell command through the box's own debugging port. */
final class Adb implements Closeable {
    /** The box doesn't know this key (yet), and it wasn't to be asked. */
    static final class NotAllowed extends IOException {
        private static final long serialVersionUID = 1;
        NotAllowed() { super("debugging not allowed"); }
    }

    private static final int CNXN = 0x4e584e43, AUTH = 0x48545541, OPEN = 0x4e45504f, OKAY = 0x59414b4f,
            CLSE = 0x45534c43, WRTE = 0x45545257;
    private static final int VERSION = 0x01000000, MAX_DATA = 4096;
    private static final int TOKEN = 1, SIGNATURE = 2, PUBLIC_KEY = 3;
    /** ASN.1 prefix of a SHA-1 digest: adb signs its 20-byte token as if it were one. */
    private static final byte[] SHA1 = {0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e, 0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14};

    private final Socket socket = new Socket();
    private final DataInputStream in;
    private final OutputStream out;
    private int command, arg0;
    private byte[] data;

    /** @param ask show Android's question on the screen if the key is unknown, and wait for the answer */
    Adb(String host, int port, PrivateKey key, RSAPublicKey pub, String name, boolean ask)
            throws IOException, GeneralSecurityException {
        try {
            socket.connect(new InetSocketAddress(host, port), 3000);
            socket.setSoTimeout(10_000);
            in = new DataInputStream(socket.getInputStream());
            out = socket.getOutputStream();
            send(CNXN, VERSION, MAX_DATA, "host::\0".getBytes(StandardCharsets.UTF_8));
            boolean signed = false, asked = false;
            for (read(); command != CNXN; read()) {
                if (command != AUTH || arg0 != TOKEN) throw new IOException("unexpected answer from adbd");
                if (!signed) {
                    signed = true;
                    send(AUTH, SIGNATURE, 0, sign(key, data));
                } else if (ask && !asked) {
                    asked = true;
                    socket.setSoTimeout(120_000);
                    send(AUTH, PUBLIC_KEY, 0, (publicKey(pub) + " " + name + "\0").getBytes(StandardCharsets.UTF_8));
                } else {
                    throw new NotAllowed();
                }
            }
            socket.setSoTimeout(20_000);
        } catch (IOException | GeneralSecurityException | RuntimeException e) {
            socket.close();
            throw e;
        }
    }

    /** Runs a command and returns what it printed. */
    String shell(String cmd) throws IOException {
        ByteArrayOutputStream printed = new ByteArrayOutputStream();
        int remote = 0;
        send(OPEN, 1, 0, ("shell:" + cmd + "\0").getBytes(StandardCharsets.UTF_8));
        while (true) {
            read();
            if (command == OKAY) {
                remote = arg0;
            } else if (command == WRTE) {
                printed.write(data);
                send(OKAY, 1, arg0, new byte[0]);
            } else if (command == CLSE) {
                if (remote == 0) throw new IOException("adbd refused the command");
                send(CLSE, 1, remote, new byte[0]);
                return new String(printed.toByteArray(), StandardCharsets.UTF_8).trim();
            }
        }
    }

    @Override public void close() throws IOException { socket.close(); }

    private void send(int cmd, int a0, int a1, byte[] d) throws IOException {
        int sum = 0;
        for (byte b : d) sum += b & 0xff;
        out.write(ByteBuffer.allocate(24 + d.length).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(cmd).putInt(a0).putInt(a1).putInt(d.length).putInt(sum).putInt(~cmd).put(d).array());
        out.flush();
    }

    private void read() throws IOException {
        byte[] head = new byte[24];
        in.readFully(head);
        ByteBuffer b = ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN);
        command = b.getInt();
        arg0 = b.getInt();
        b.getInt();
        int length = b.getInt();
        if (length < 0 || length > 1 << 20) throw new IOException("bad length from adbd");
        data = new byte[length];
        in.readFully(data);
    }

    static byte[] sign(PrivateKey key, byte[] token) throws GeneralSecurityException {
        Signature s = Signature.getInstance("NONEwithRSA");
        s.initSign(key);
        s.update(SHA1);
        s.update(token);
        return s.sign();
    }

    /** A 2048-bit public key in adb's own format: sizes and numbers precomputed for its RSA code. */
    static String publicKey(RSAPublicKey pub) {
        BigInteger n = pub.getModulus(), word = BigInteger.ONE.shiftLeft(32);
        ByteBuffer b = ByteBuffer.allocate(524).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(64).putInt(n.modInverse(word).negate().intValue());
        littleEndian(b, n);
        littleEndian(b, BigInteger.ONE.shiftLeft(4096).mod(n));
        b.putInt(pub.getPublicExponent().intValue());
        return Base64.getEncoder().encodeToString(b.array());
    }

    private static void littleEndian(ByteBuffer b, BigInteger v) {
        byte[] big = v.toByteArray();
        for (int i = 0; i < 256; i++) b.put(i < big.length ? big[big.length - 1 - i] : 0);
    }
}
