import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.Key;
import java.security.KeyStore;
import java.util.Base64;

public class ExportPkcs12PrivateKey {
    public static void main(String[] args) throws Exception {
        if (args.length != 4) {
            throw new IllegalArgumentException("Expected keystore, alias, password, and output path");
        }

        char[] password = args[2].toCharArray();
        KeyStore keyStore = KeyStore.getInstance("PKCS12");
        try (InputStream input = Files.newInputStream(Path.of(args[0]))) {
            keyStore.load(input, password);
        }
        Key key = keyStore.getKey(args[1], password);
        if (key == null || !"PKCS#8".equals(key.getFormat())) {
            throw new IllegalStateException("The selected alias does not contain a PKCS#8 private key");
        }
        String pem = "-----BEGIN PRIVATE KEY-----\n"
                + Base64.getMimeEncoder(64, new byte[] {'\n'}).encodeToString(key.getEncoded())
                + "\n-----END PRIVATE KEY-----\n";
        Files.writeString(Path.of(args[3]), pem);
    }
}
