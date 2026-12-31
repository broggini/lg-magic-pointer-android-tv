package local.magicpointer.starter;

import android.content.Context;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.RSAPublicKeySpec;

/** Runs the receiver's start script as the adb shell user. The script does nothing if it already runs. */
final class Starter {
    private static final String COMMAND = "sh /data/local/tmp/magicpointer/start.sh";

    private Starter() { }

    static synchronized String start(Context c, boolean ask) throws IOException, GeneralSecurityException {
        RSAPrivateCrtKey key = key(new File(c.getFilesDir(), "adbkey"));
        RSAPublicKey pub = (RSAPublicKey) KeyFactory.getInstance("RSA")
                .generatePublic(new RSAPublicKeySpec(key.getModulus(), key.getPublicExponent()));
        try (Adb adb = new Adb("127.0.0.1", 5555, key, pub, "magic-pointer-starter", ask)) {
            String said = adb.shell(COMMAND);
            if (!said.contains("listening on") && !said.contains("already running")) throw new IOException(said);
            return said;
        }
    }

    /** This app's own adb key, made on first use. It stays in the app's private folder. */
    private static RSAPrivateCrtKey key(File f) throws IOException, GeneralSecurityException {
        if (!f.exists()) {
            KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
            g.initialize(2048);
            File part = new File(f.getPath() + ".part");
            Files.write(part.toPath(), g.generateKeyPair().getPrivate().getEncoded());
            Files.move(part.toPath(), f.toPath(), StandardCopyOption.ATOMIC_MOVE);
        }
        return (RSAPrivateCrtKey) KeyFactory.getInstance("RSA")
                .generatePrivate(new PKCS8EncodedKeySpec(Files.readAllBytes(f.toPath())));
    }
}
