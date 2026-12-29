package com.elasticpanel.core;

import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.util.concurrent.Executors;

/**
 * 使用 JSSE 自带 keytool 即时生成的自签证书启动本地 HTTPS 模拟服务。
 *
 * <p>证书主体为 CN=localhost，只监听 127.0.0.1 的随机端口。测试通过 127.0.0.1 访问时，
 * 证书链不被系统信任，且证书主机名与访问地址也不匹配，用来同时验证 ignoreTls 的两种行为。</p>
 */
final class TlsStubServer implements AutoCloseable {

    private final HttpsServer server;
    private final Path tempDir;

    private TlsStubServer(HttpsServer server, Path tempDir) {
        this.server = server;
        this.tempDir = tempDir;
    }

    static TlsStubServer start() {
        Path tempDir = null;
        try {
            tempDir = Files.createTempDirectory("elastic-panel-tls-test");
            Path keystore = tempDir.resolve("server.p12");
            String keytool = Path.of(System.getProperty("java.home"), "bin", "keytool").toString();
            String storePassword = "changeit";
            Process process = new ProcessBuilder(
                    keytool, "-genkeypair", "-alias", "test", "-keyalg", "RSA", "-keysize", "2048",
                    "-validity", "2", "-dname", "CN=localhost", "-storetype", "PKCS12",
                    "-keystore", keystore.toString(), "-storepass", storePassword, "-keypass", storePassword)
                    .redirectErrorStream(true)
                    .start();
            String output;
            try (InputStream in = process.getInputStream()) {
                output = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            }
            int exit = process.waitFor();
            if (exit != 0) {
                throw new IllegalStateException("keytool 生成测试证书失败（退出码 " + exit + "）：" + output);
            }

            KeyStore store = KeyStore.getInstance("PKCS12");
            try (InputStream in = Files.newInputStream(keystore)) {
                store.load(in, storePassword.toCharArray());
            }
            KeyManagerFactory keyManagerFactory = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
            keyManagerFactory.init(store, storePassword.toCharArray());
            SSLContext sslContext = SSLContext.getInstance("TLS");
            sslContext.init(keyManagerFactory.getKeyManagers(), null, null);

            HttpsServer server = HttpsServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
            server.setHttpsConfigurator(new HttpsConfigurator(sslContext));
            server.createContext("/", exchange -> {
                String path = exchange.getRequestURI().getPath();
                String body;
                int status;
                if (path.endsWith("/_mapping")) {
                    status = 200;
                    body = "{\"logs\":{}}";
                } else {
                    status = 200;
                    body = "{\"cluster_name\":\"tls-cluster\",\"cluster_uuid\":\"tls-uuid\",\"version\":{\"number\":\"8.15.0\"}}";
                }
                byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
                exchange.sendResponseHeaders(status, bytes.length);
                try (OutputStream out = exchange.getResponseBody()) {
                    out.write(bytes);
                }
                exchange.close();
            });
            server.setExecutor(Executors.newCachedThreadPool(runnable -> {
                Thread thread = new Thread(runnable, "tls-stub-server");
                thread.setDaemon(true);
                return thread;
            }));
            server.start();
            return new TlsStubServer(server, tempDir);
        } catch (IOException | RuntimeException e) {
            cleanup(tempDir);
            throw new IllegalStateException("启动 HTTPS 模拟服务失败: " + e.getMessage(), e);
        } catch (Exception e) {
            cleanup(tempDir);
            throw new IllegalStateException("启动 HTTPS 模拟服务失败: " + e.getMessage(), e);
        }
    }

    int port() {
        return server.getAddress().getPort();
    }

    @Override
    public void close() {
        server.stop(0);
        cleanup(tempDir);
    }

    private static void cleanup(Path dir) {
        if (dir == null) {
            return;
        }
        try (var paths = Files.walk(dir)) {
            paths.sorted(java.util.Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException ignored) {
                    // 临时文件清理失败不影响测试结论。
                }
            });
        } catch (IOException ignored) {
            // 临时文件清理失败不影响测试结论。
        }
    }
}
