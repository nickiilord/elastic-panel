package com.elasticpanel.core;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * 测试用的本地模拟 Elasticsearch 服务，基于 JDK 自带的 HttpServer，不访问真实网络。
 *
 * <p>每个测试自行创建实例，并在测试结束时调用 {@link #close()} 关闭。</p>
 */
public final class StubEsServer implements AutoCloseable {

    private final HttpServer server;
    private final List<RecordedRequest> requests = new CopyOnWriteArrayList<>();
    private final AtomicInteger responseSequence = new AtomicInteger();
    private volatile Consumer<HttpExchange> handler = exchange -> respond(exchange, 200, "{}");

    private StubEsServer(HttpServer server) {
        this.server = server;
    }

    /** 启动一个监听 127.0.0.1 随机可用端口的模拟服务。 */
    public static StubEsServer start() throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        StubEsServer stub = new StubEsServer(server);
        server.createContext("/", exchange -> {
            stub.requests.add(new RecordedRequest(
                    exchange.getRequestMethod(),
                    exchange.getRequestURI().toString(),
                    readAll(exchange),
                    exchange.getRequestHeaders()));
            Consumer<HttpExchange> current = stub.handler;
            try {
                current.accept(exchange);
            } catch (RuntimeException e) {
                // 处理器抛异常时返回 500，避免 HttpServer 线程静默失败导致测试一直等待。
                respond(exchange, 500, "{\"error\":{\"reason\":\"stub handler failure: " + e.getMessage() + "\"}}");
            }
        });
        // 使用守护线程的多线程执行器，同时容纳并发测试中多于一个的等待连接。
        server.setExecutor(Executors.newCachedThreadPool(runnable -> {
            Thread thread = new Thread(runnable, "stub-es-server");
            thread.setDaemon(true);
            return thread;
        }));
        server.start();
        return stub;
    }

    /** 返回不带末尾斜杠的基础地址，例如 http://127.0.0.1:52341。 */
    public String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    /** 返回监听端口。 */
    public int port() {
        return server.getAddress().getPort();
    }

    /** 设置请求处理器。 */
    public void handle(Consumer<HttpExchange> handler) {
        this.handler = handler;
    }

    /** 设置固定状态码和响应体。 */
    public void respondFixed(int status, String body) {
        this.handler = exchange -> respond(exchange, status, body);
    }

    /**
     * 按顺序返回响应：第一次请求使用第一组状态码和响应体，之后重复最后一组。
     */
    public void respondSequence(List<Integer> statuses, List<String> bodies) {
        this.handler = exchange -> {
            int index = Math.min(responseSequence.getAndIncrement(), statuses.size() - 1);
            respond(exchange, statuses.get(index), bodies.get(index));
        };
    }

    /** 返回按到达顺序记录的请求列表。 */
    public List<RecordedRequest> requests() {
        return List.copyOf(requests);
    }

    /** 清空请求记录。 */
    public void reset() {
        requests.clear();
    }

    /** 直接写出 HTTP 响应。 */
    public static void respond(HttpExchange exchange, int status, String body) {
        try {
            byte[] bytes = body == null ? new byte[0] : body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
            exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
            if (bytes.length > 0) {
                try (OutputStream out = exchange.getResponseBody()) {
                    out.write(bytes);
                }
            }
        } catch (IOException e) {
            throw new IllegalStateException("写出模拟响应失败", e);
        } finally {
            exchange.close();
        }
    }

    /** 延迟指定毫秒后返回，用于触发客户端超时。 */
    public static void respondAfter(HttpExchange exchange, Duration delay, int status, String body) {
        try {
            Thread.sleep(delay.toMillis());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        respond(exchange, status, body);
    }

    private static String readAll(HttpExchange exchange) {
        try {
            byte[] bytes = exchange.getRequestBody().readAllBytes();
            return new String(bytes, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("读取请求体失败", e);
        }
    }

    @Override
    public void close() {
        server.stop(0);
    }

    /**
     * 一次被记录的请求。
     *
     * @param method  HTTP 方法
     * @param uri     请求行中的原始 URI（含查询参数）
     * @param body    请求体文本（UTF-8）
     * @param headers 请求头
     */
    public record RecordedRequest(String method, String uri, String body, com.sun.net.httpserver.Headers headers) {

        /** 返回指定请求头的第一个值，不存在时返回 null。请求头名称不区分大小写。 */
        public String header(String name) {
            return headers.getFirst(name);
        }

        /** 判断请求是否带有指定名称的请求头。 */
        public boolean hasHeader(String name) {
            return headers.containsKey(name);
        }
    }
}
