package com.onecard.phase6;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.cert.X509Certificate;
import java.util.Base64;

final class Phase6TlsMaterial {

    private static final char[] STORE_PASSWORD = "phase6-e2e-test-only".toCharArray();

    private final Path directory;
    private final Path serverKeyStore;
    private final Path serverTrustStore;
    private final Path deviceKeyStore;
    private final Path deviceTrustStore;
    private final Path serverCertificate;
    private final Path deviceCertificate;
    private final int port;

    private Phase6TlsMaterial(Path directory, Path serverKeyStore, Path serverTrustStore, Path deviceKeyStore,
            Path deviceTrustStore, Path serverCertificate, Path deviceCertificate, int port) {
        this.directory = directory;
        this.serverKeyStore = serverKeyStore;
        this.serverTrustStore = serverTrustStore;
        this.deviceKeyStore = deviceKeyStore;
        this.deviceTrustStore = deviceTrustStore;
        this.serverCertificate = serverCertificate;
        this.deviceCertificate = deviceCertificate;
        this.port = port;
    }

    static Phase6TlsMaterial create() throws Exception {
        Path directory = Files.createTempDirectory("onecard-phase6-e2e-tls-");
        try {
            Path serverKeyStore = directory.resolve("server.p12");
            Path serverTrustStore = directory.resolve("server-trust.p12");
            Path deviceKeyStore = directory.resolve("device.p12");
            Path deviceTrustStore = directory.resolve("device-trust.p12");
            Path serverCertificate = directory.resolve("server.crt");
            Path deviceCertificate = directory.resolve("device.crt");

            runKeytool("-genkeypair", "-alias", "server", "-keyalg", "RSA", "-keysize", "2048",
                    "-validity", "2", "-dname", "CN=localhost", "-ext", "SAN=dns:localhost,ip:127.0.0.1",
                    "-ext", "KU=digitalSignature,keyEncipherment", "-ext", "EKU=serverAuth",
                    "-storetype", "PKCS12", "-keystore", serverKeyStore.toString(), "-storepass",
                    new String(STORE_PASSWORD), "-keypass", new String(STORE_PASSWORD));
            runKeytool("-genkeypair", "-alias", "device", "-keyalg", "EC", "-groupname", "secp256r1",
                    "-validity", "2", "-dname", "CN=onecard-phase6-test-device", "-ext", "KU=digitalSignature",
                    "-ext", "EKU=clientAuth", "-storetype", "PKCS12", "-keystore", deviceKeyStore.toString(),
                    "-storepass", new String(STORE_PASSWORD), "-keypass", new String(STORE_PASSWORD));
            runKeytool("-exportcert", "-rfc", "-alias", "server", "-keystore", serverKeyStore.toString(),
                    "-storepass", new String(STORE_PASSWORD), "-file", serverCertificate.toString());
            runKeytool("-exportcert", "-rfc", "-alias", "device", "-keystore", deviceKeyStore.toString(),
                    "-storepass", new String(STORE_PASSWORD), "-file", deviceCertificate.toString());
            importCertificate(serverTrustStore, "server", serverCertificate);
            importCertificate(serverTrustStore, "device", deviceCertificate);
            importCertificate(deviceTrustStore, "server", serverCertificate);

            return new Phase6TlsMaterial(directory, serverKeyStore, serverTrustStore, deviceKeyStore,
                    deviceTrustStore, serverCertificate, deviceCertificate, reservePort());
        } catch (Exception exception) {
            delete(directory);
            throw exception;
        }
    }

    int port() {
        return port;
    }

    Path serverKeyStore() {
        return serverKeyStore;
    }

    Path serverTrustStore() {
        return serverTrustStore;
    }

    Path serverCertificate() {
        return serverCertificate;
    }

    Path deviceCertificate() {
        return deviceCertificate;
    }

    Path devicePrivateKeyPem() throws Exception {
        KeyStore keyStore = load(deviceKeyStore);
        PrivateKey privateKey = (PrivateKey) keyStore.getKey("device", STORE_PASSWORD);
        String pem = "-----BEGIN PRIVATE KEY-----\n"
                + Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.US_ASCII))
                        .encodeToString(privateKey.getEncoded())
                + "\n-----END PRIVATE KEY-----\n";
        Path privateKeyPath = directory.resolve("device-key.pem");
        Files.writeString(privateKeyPath, pem, StandardCharsets.US_ASCII);
        return privateKeyPath;
    }

    X509Certificate deviceX509Certificate() throws Exception {
        return (X509Certificate) load(deviceKeyStore).getCertificate("device");
    }

    void delete() throws IOException {
        delete(directory);
    }

    private static KeyStore load(Path path) throws Exception {
        KeyStore keyStore = KeyStore.getInstance("PKCS12");
        try (var input = Files.newInputStream(path)) {
            keyStore.load(input, STORE_PASSWORD);
        }
        return keyStore;
    }

    private static void importCertificate(Path trustStore, String alias, Path certificate)
            throws IOException, InterruptedException {
        runKeytool("-importcert", "-noprompt", "-alias", alias, "-file", certificate.toString(), "-storetype",
                "PKCS12", "-keystore", trustStore.toString(), "-storepass", new String(STORE_PASSWORD));
    }

    private static void runKeytool(String... arguments) throws IOException, InterruptedException {
        String executableName = System.getProperty("os.name").toLowerCase().contains("win")
                ? "keytool.exe" : "keytool";
        Path executable = Path.of(System.getProperty("java.home"), "bin", executableName);
        var command = new java.util.ArrayList<String>();
        command.add(executable.toString());
        command.addAll(java.util.List.of(arguments));
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        if (process.waitFor() != 0) throw new IllegalStateException("keytool failed: " + output);
    }

    private static int reservePort() throws IOException {
        try (var socket = new java.net.ServerSocket(0, 0, java.net.InetAddress.getLoopbackAddress())) {
            return socket.getLocalPort();
        }
    }

    private static void delete(Path directory) throws IOException {
        if (!Files.exists(directory)) return;
        try (var paths = Files.walk(directory)) {
            for (Path path : paths.sorted(java.util.Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(path);
            }
        }
    }
}
