package com.elasticpanel.core;

import com.elasticpanel.core.model.AuthType;
import com.elasticpanel.core.model.DataSourceConfig;
import com.elasticpanel.core.store.DataSourceStore;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * DataSourceStore 的单元测试，使用临时目录和 H2 文件数据库，不接触真实用户目录。
 */
class DataSourceStoreTest {

    @TempDir
    Path tempDir;

    private Path dataDir;
    private DataSourceStore store;

    @BeforeEach
    void setUp() {
        dataDir = tempDir.resolve("数据目录 with space");
        store = new DataSourceStore(dataDir);
    }

    @AfterEach
    void cleanUp() {
        // 每个测试使用独立的 @TempDir，由 JUnit 在测试结束后清理；这里不额外操作。
    }

    private String jdbcUrl() {
        String path = dataDir.toAbsolutePath().normalize().toString().replace('\\', '/');
        return "jdbc:h2:file:" + path + "/elastic-panel";
    }

    private static DataSourceConfig config(String id, String name, String url) {
        DataSourceConfig config = new DataSourceConfig();
        config.setId(id);
        config.setName(name);
        config.setUrl(url);
        config.setAuthType(AuthType.BASIC);
        config.setUsername("elastic");
        config.setPassword("明文密码-" + id);
        config.setToken("明文Token-" + id);
        config.setApiKey("明文ApiKey-" + id);
        config.setIgnoreTls(true);
        config.setTimeoutSeconds(25);
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("X-Trace", "trace-" + id);
        headers.put("X-中文头", "中文值");
        config.setHeaders(headers);
        return config;
    }

    private Path dbFile() {
        return dataDir.resolve(DataSourceStore.DATABASE_FILE_NAME);
    }

    private Path keyFile() {
        return dataDir.resolve(DataSourceStore.KEY_FILE_NAME);
    }

    private byte[] readDbBytes() throws IOException {
        return Files.readAllBytes(dbFile());
    }

    /** 直接在数据库文件中查找 ASCII 明文的 UTF-8 字节序列（仅用于 ASCII 测试值）。 */
    private static boolean dbContains(byte[] dbBytes, String asciiPlain) {
        byte[] needle = asciiPlain.getBytes(StandardCharsets.UTF_8);
        outer:
        for (int i = 0; i + needle.length <= dbBytes.length; i++) {
            for (int j = 0; j < needle.length; j++) {
                if (dbBytes[i + j] != needle[j]) {
                    continue outer;
                }
            }
            return true;
        }
        return false;
    }

    private static void assertConfigEquals(DataSourceConfig expected, DataSourceConfig actual) {
        assertEquals(expected.getId(), actual.getId());
        assertEquals(expected.getName(), actual.getName());
        assertEquals(expected.getUrl(), actual.getUrl());
        assertEquals(expected.getAuthType(), actual.getAuthType());
        assertEquals(expected.getUsername(), actual.getUsername());
        assertEquals(expected.getPassword(), actual.getPassword());
        assertEquals(expected.getToken(), actual.getToken());
        assertEquals(expected.getApiKey(), actual.getApiKey());
        assertEquals(expected.getHeaders(), actual.getHeaders());
        assertEquals(expected.isIgnoreTls(), actual.isIgnoreTls());
        assertEquals(expected.getTimeoutSeconds(), actual.getTimeoutSeconds());
    }

    // ------------------------------------------------------------------
    // 基本行为
    // ------------------------------------------------------------------

    @Test
    void load_whenDatabaseMissingReturnsEmptyListWithoutCreatingFiles() {
        assertTrue(store.load().isEmpty());
        assertFalse(Files.exists(dbFile()));
        assertFalse(Files.exists(keyFile()));
        assertFalse(Files.exists(dataDir));
        assertEquals(dataDir, store.dataDir());
    }

    @Test
    void roundTrip_preservesAllFieldsAndOrder() {
        List<DataSourceConfig> original = List.of(
                config("id-c", "第三个", "https://es-c.example.com:9200/path/"),
                config("id-a", "第一个", "http://localhost:9200"),
                config("id-b", "第二个 名称带空格", "http://127.0.0.1:9200/es"));
        store.saveAll(original);

        List<DataSourceConfig> loaded = store.load();
        assertEquals(3, loaded.size());
        assertEquals(List.of("id-c", "id-a", "id-b"), loaded.stream().map(DataSourceConfig::getId).toList());
        for (int i = 0; i < original.size(); i++) {
            assertConfigEquals(original.get(i), loaded.get(i));
            assertEquals(List.copyOf(original.get(i).getHeaders().keySet()),
                    List.copyOf(loaded.get(i).getHeaders().keySet()), "headers 的插入顺序应保持");
            assertEquals(List.copyOf(original.get(i).getHeaders().values()),
                    List.copyOf(loaded.get(i).getHeaders().values()));
        }
        assertTrue(Files.isRegularFile(dbFile()), "应生成 elastic-panel.mv.db");
        assertTrue(Files.isRegularFile(keyFile()), "有敏感字段时应生成 secret.key");
        assertEquals(DataSourceStore.DATABASE_FILE_NAME, dbFile().getFileName().toString());
    }

    @Test
    void roundTrip_doesNotModifyInputObjects() {
        DataSourceConfig original = config("id-1", "名称", "http://localhost:9200");
        List<DataSourceConfig> list = new ArrayList<>();
        list.add(original);
        store.saveAll(list);

        // H2 会把密码等敏感列保留在表内；保存后原对象的敏感字段必须仍是明文，list 本身也不能被替换或修改。
        assertEquals("明文密码-id-1", original.getPassword());
        assertEquals("明文ApiKey-id-1", original.getApiKey());
        assertEquals(1, list.size());
        list.clear();
        assertEquals(1, store.load().size(), "保存应使用深拷贝快照，外部清空列表不影响已存数据");
    }

    @Test
    void roundTrip_differentAuthTypesAndNullFields() {
        DataSourceConfig none = new DataSourceConfig();
        none.setId("none");
        none.setName("无认证");
        none.setUrl("http://localhost:9200");
        none.setAuthType(null);
        none.setPassword(null);
        none.setToken("");
        none.setApiKey(null);
        none.setHeaders(null);
        none.setTimeoutSeconds(0);

        DataSourceConfig bearer = new DataSourceConfig();
        bearer.setId("bearer");
        bearer.setName("Bearer");
        bearer.setUrl("https://es.example.com");
        bearer.setAuthType(AuthType.BEARER);
        bearer.setToken("bearer-token-123");
        bearer.setTimeoutSeconds(15);
        bearer.setHeaders(Map.of());

        DataSourceConfig apiKey = new DataSourceConfig();
        apiKey.setId("apikey");
        apiKey.setName("ApiKey");
        apiKey.setUrl("http://es:9200");
        apiKey.setAuthType(AuthType.API_KEY);
        apiKey.setApiKey("id:secret");
        apiKey.setUsername("unused-user");

        store.saveAll(List.of(none, bearer, apiKey));
        List<DataSourceConfig> loaded = store.load();
        assertEquals(3, loaded.size());
        // 敏感字段的空字符串统一按 null 保存和读取，其余非敏感字段原样保留。
        assertEquals(null, loaded.get(0).getToken(), "空字符串的敏感字段应读回 null");
        none.setToken(null);
        assertConfigEquals(none, loaded.get(0));
        assertConfigEquals(bearer, loaded.get(1));
        assertConfigEquals(apiKey, loaded.get(2));
        assertTrue(loaded.get(0).getHeaders().isEmpty());
        assertTrue(loaded.get(1).getHeaders().isEmpty());
    }

    // ------------------------------------------------------------------
    // 加密落盘
    // ------------------------------------------------------------------

    @Test
    void saveAll_encryptsSensitiveColumnsAndFileHasNoPlaintext() throws Exception {
        // 使用 ASCII 明文，便于直接在数据库文件字节中检索。
        DataSourceConfig config = new DataSourceConfig();
        config.setId("ds-ascii");
        config.setName("AsciiName");
        config.setUrl("http://localhost:9200");
        config.setAuthType(AuthType.API_KEY);
        config.setUsername("asciiUser");
        config.setPassword("PLAINTEXT_PASSWORD_9f3a");
        config.setToken("PLAINTEXT_TOKEN_7c2b");
        config.setApiKey("PLAINTEXT_APIKEY_5d1e");
        config.getHeaders().put("X-Header", "plain-header-value");
        store.saveAll(List.of(config));

        // 数据库文件中不得出现明文字符串。
        byte[] dbBytes = readDbBytes();
        assertFalse(dbContains(dbBytes, "PLAINTEXT_PASSWORD_9f3a"), "数据库文件不应包含明文密码");
        assertFalse(dbContains(dbBytes, "PLAINTEXT_TOKEN_7c2b"), "数据库文件不应包含明文 token");
        assertFalse(dbContains(dbBytes, "PLAINTEXT_APIKEY_5d1e"), "数据库文件不应包含明文 apiKey");
        // 对照：非敏感字段在库中是可检索的，证明确实读取了落盘文件。
        assertTrue(dbContains(dbBytes, "AsciiName"), "非敏感字段 name 应能在数据库文件中找到");
        assertTrue(dbContains(dbBytes, "plain-header-value"), "headers 按约定明文保存");

        // 直接查询表，确认列名、密文格式和 NULL 语义。
        String firstPasswordEnc;
        try (Connection connection = DriverManager.getConnection(jdbcUrl(), "sa", "");
             Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT id, name, url, auth_type, username, password_enc, token_enc, api_key_enc, headers_json, "
                             + "ignore_tls, timeout_seconds, updated_at, sort_order FROM datasources")) {
            assertTrue(rs.next());
            assertEquals("ds-ascii", rs.getString("id"));
            assertEquals("AsciiName", rs.getString("name"));
            assertEquals("http://localhost:9200", rs.getString("url"));
            assertEquals("API_KEY", rs.getString("auth_type"));
            assertEquals("asciiUser", rs.getString("username"));
            String passwordEnc = rs.getString("password_enc");
            String tokenEnc = rs.getString("token_enc");
            String apiKeyEnc = rs.getString("api_key_enc");
            firstPasswordEnc = passwordEnc;
            for (String enc : new String[]{passwordEnc, tokenEnc, apiKeyEnc}) {
                assertNotNull(enc);
                assertTrue(enc.startsWith("enc:v1:"), enc);
                byte[] combined = java.util.Base64.getDecoder().decode(enc.substring("enc:v1:".length()));
                // 12 字节 IV + 密文 + 16 字节认证标签；明文至少 1 字节。
                assertTrue(combined.length >= 12 + 1 + 16, "密文长度应包含 IV、密文和标签");
            }
            assertNotEquals(passwordEnc, tokenEnc);
            assertNotEquals(tokenEnc, apiKeyEnc);
            assertEquals("{\"X-Header\":\"plain-header-value\"}", rs.getString("headers_json"));
            assertTrue(rs.getBoolean("ignore_tls") == false);
            assertEquals(15, rs.getInt("timeout_seconds"));
            assertNotNull(rs.getTimestamp("updated_at"));
            assertEquals(0, rs.getInt("sort_order"));
            assertFalse(rs.next());
        }

        // 密钥文件为 32 字节随机值，且两次保存对同一明文生成不同密文（随机 IV）。
        assertEquals(32, Files.readAllBytes(keyFile()).length);
        store.saveAll(List.of(config));
        try (Connection connection = DriverManager.getConnection(jdbcUrl(), "sa", "");
             Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("SELECT password_enc FROM datasources")) {
            assertTrue(rs.next());
            assertNotEquals(firstPasswordEnc, rs.getString("password_enc"));
        }
        assertEquals(32, Files.readAllBytes(keyFile()).length, "重复保存应复用同一个密钥文件");
    }

    @Test
    void saveAll_nullAndEmptySensitiveValuesAreStoredAsNull() throws Exception {
        DataSourceConfig emptyValues = new DataSourceConfig();
        emptyValues.setId("empty-1");
        emptyValues.setName("空字段");
        emptyValues.setUrl("http://localhost:9200");
        emptyValues.setPassword("");
        emptyValues.setToken(null);
        emptyValues.setApiKey("");

        DataSourceConfig whitespace = new DataSourceConfig();
        whitespace.setId("space-1");
        whitespace.setName("空白值");
        whitespace.setUrl("http://localhost:9200");
        whitespace.setPassword("   ");

        store.saveAll(List.of(emptyValues, whitespace));

        try (Connection connection = DriverManager.getConnection(jdbcUrl(), "sa", "");
             Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT id, password_enc, token_enc, api_key_enc, headers_json FROM datasources ORDER BY sort_order")) {
            assertTrue(rs.next());
            assertEquals("empty-1", rs.getString("id"));
            assertNull(rs.getString("password_enc"));
            assertNull(rs.getString("token_enc"));
            assertNull(rs.getString("api_key_enc"));
            assertEquals("{}", rs.getString("headers_json"));
            assertTrue(rs.next());
            assertEquals("space-1", rs.getString("id"));
            assertNull(rs.getString("password_enc"), "只有空白字符的密码也按空值处理，不加密");
            assertNull(rs.getString("token_enc"));
            assertNull(rs.getString("api_key_enc"));
            assertFalse(rs.next());
        }
        assertNull(store.load().get(0).getPassword());
        assertNull(store.load().get(0).getToken());
        assertNull(store.load().get(0).getApiKey());
        assertNull(store.load().get(1).getPassword(), "只有空白字符的密码读回 null");
    }

    @Test
    void saveAll_withoutAnySensitiveValueDoesNotCreateKeyFile() {
        DataSourceConfig config = new DataSourceConfig();
        config.setId("plain-1");
        config.setName("无敏感字段");
        config.setUrl("http://localhost:9200");
        config.setHeaders(Map.of("X-Plain", "value"));
        store.saveAll(List.of(config));

        assertFalse(Files.exists(keyFile()), "全部敏感字段为空时无需生成密钥文件");
        List<DataSourceConfig> loaded = store.load();
        assertEquals(1, loaded.size());
        assertNull(loaded.get(0).getPassword());
        assertEquals(Map.of("X-Plain", "value"), loaded.get(0).getHeaders());
    }

    @Test
    void roundTrip_emptyHeadersListAndNullList() {
        store.saveAll(List.of());
        assertTrue(store.load().isEmpty());

        store.saveAll(null);
        assertTrue(store.load().isEmpty());
    }

    // ------------------------------------------------------------------
    // 覆盖语义与事务
    // ------------------------------------------------------------------

    @Test
    void saveAll_replacesPreviousContentsCompletely() {
        store.saveAll(List.of(config("a", "A", "http://a:9200"), config("b", "B", "http://b:9200")));
        store.saveAll(List.of(config("c", "C", "http://c:9200")));
        List<DataSourceConfig> loaded = store.load();
        assertEquals(1, loaded.size());
        assertEquals("c", loaded.get(0).getId());

        store.saveAll(List.of(config("b", "B2", "http://b2:9200"), config("a", "A2", "http://a2:9200")));
        loaded = store.load();
        assertEquals(List.of("b", "a"), loaded.stream().map(DataSourceConfig::getId).toList());
        assertEquals("B2", loaded.get(0).getName());
        assertEquals("A2", loaded.get(1).getName());

        store.saveAll(List.of());
        assertTrue(store.load().isEmpty());
    }

    @Test
    void saveAll_rejectsBlankIdAndDuplicateIdsWithoutChangingStoredData() {
        store.saveAll(List.of(config("keep", "保留", "http://keep:9200")));

        DataSourceConfig blankId = config("temp", "临时", "http://temp:9200");
        blankId.setId("  ");
        StoreException blankError = assertThrows(StoreException.class, () -> store.saveAll(List.of(blankId)));
        assertTrue(blankError.getMessage().contains("id"), blankError.getMessage());

        DataSourceConfig nullId = config("temp2", "临时", "http://temp2:9200");
        nullId.setId(null);
        assertThrows(StoreException.class, () -> store.saveAll(List.of(nullId)));

        List<DataSourceConfig> duplicates = List.of(
                config("dup", "第一个", "http://one:9200"),
                config("dup", "第二个", "http://two:9200"));
        StoreException duplicateError = assertThrows(StoreException.class, () -> store.saveAll(duplicates));
        assertTrue(duplicateError.getMessage().contains("dup"), duplicateError.getMessage());

        assertThrows(StoreException.class, () -> store.saveAll(java.util.Arrays.asList(config("x", "x", "http://x:9200"), null)));
        assertThrows(StoreException.class, () -> store.saveAll(java.util.Collections.singletonList(null)));

        List<DataSourceConfig> loaded = store.load();
        assertEquals(1, loaded.size());
        assertEquals("keep", loaded.get(0).getId());
    }

    @Test
    void saveAll_failureInsideTransactionRollsBackAndKeepsOldRows() throws Exception {
        store.saveAll(List.of(config("old-1", "旧一", "http://old1:9200"), config("old-2", "旧二", "http://old2:9200")));

        // 通过 CHECK 约束制造确定性的插入失败：id 以 bad 开头的记录不允许写入。
        try (Connection connection = DriverManager.getConnection(jdbcUrl(), "sa", "");
             Statement statement = connection.createStatement()) {
            statement.execute("ALTER TABLE datasources ADD CONSTRAINT id_must_not_start_bad CHECK (id NOT LIKE 'bad%')");
        }
        DataSourceConfig badRow = config("bad-row", "坏记录", "http://bad:9200");
        StoreException error = assertThrows(StoreException.class,
                () -> store.saveAll(List.of(config("good-row", "好记录", "http://good:9200"), badRow)));
        assertTrue(error.getMessage().contains("保存数据源失败"), error.getMessage());

        // 事务已回滚：旧记录保持不变，不会出现只删不插或部分插入的状态。
        try (Connection connection = DriverManager.getConnection(jdbcUrl(), "sa", "");
             Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("SELECT id FROM datasources ORDER BY sort_order")) {
            List<String> ids = new ArrayList<>();
            while (rs.next()) {
                ids.add(rs.getString(1));
            }
            assertEquals(List.of("old-1", "old-2"), ids);
        }

        // 删除约束后，保存仍然可以正常工作。
        try (Connection connection = DriverManager.getConnection(jdbcUrl(), "sa", "");
             Statement statement = connection.createStatement()) {
            statement.execute("ALTER TABLE datasources DROP CONSTRAINT id_must_not_start_bad");
        }
        store.saveAll(List.of(config("ok-1", "短", "http://ok:9200")));
        assertEquals(List.of("ok-1"), store.load().stream().map(DataSourceConfig::getId).toList());
    }

    // ------------------------------------------------------------------
    // 损坏数据与密钥
    // ------------------------------------------------------------------

    private void overwriteEncryptedColumn(String column, String value) throws Exception {
        try (Connection connection = DriverManager.getConnection(jdbcUrl(), "sa", "")) {
            try (PreparedStatement ps = connection.prepareStatement("UPDATE datasources SET " + column + " = ? WHERE id = ?")) {
                ps.setString(1, value);
                ps.setString(2, "ds-1");
                assertEquals(1, ps.executeUpdate());
            }
        }
    }

    @Test
    void load_corruptedCipherTextThrowsStoreExceptionWithoutLeakingSecret() throws Exception {
        store.saveAll(List.of(config("ds-1", "损坏测试", "http://localhost:9200")));
        String originalPassword = store.load().get(0).getPassword();

        // 篡改密文本体（认证标签校验失败）。
        String stored;
        try (Connection connection = DriverManager.getConnection(jdbcUrl(), "sa", "");
             Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("SELECT password_enc FROM datasources WHERE id='ds-1'")) {
            assertTrue(rs.next());
            stored = rs.getString(1);
        }
        char last = stored.charAt(stored.length() - 2);
        char replacement = last == 'A' ? 'B' : 'A';
        String tampered = stored.substring(0, stored.length() - 2) + replacement + stored.charAt(stored.length() - 1);
        overwriteEncryptedColumn("password_enc", tampered);

        StoreException tamperedError = assertThrows(StoreException.class, () -> store.load());
        assertFalse(tamperedError.getMessage().contains(originalPassword), "错误消息不能携带明文");
        assertFalse(tamperedError.getMessage().contains(stored.substring("enc:v1:".length())), "错误消息不能携带完整密文");

        // 缺少前缀。
        overwriteEncryptedColumn("password_enc", "plain-text-not-allowed");
        StoreException prefixError = assertThrows(StoreException.class, () -> store.load());
        assertTrue(prefixError.getMessage().contains("格式"), prefixError.getMessage());

        // 不是合法 Base64。
        overwriteEncryptedColumn("password_enc", "enc:v1:!!!not-base64!!!");
        StoreException base64Error = assertThrows(StoreException.class, () -> store.load());
        assertTrue(base64Error.getMessage().contains("Base64"), base64Error.getMessage());

        // 长度不足（无法容纳 IV + 标签）。
        overwriteEncryptedColumn("password_enc", "enc:v1:" + java.util.Base64.getEncoder().encodeToString(new byte[10]));
        StoreException shortError = assertThrows(StoreException.class, () -> store.load());
        assertTrue(shortError.getMessage().contains("长度"), shortError.getMessage());
    }

    @Test
    void load_corruptedTokenAndApiKeyAlsoThrow() throws Exception {
        store.saveAll(List.of(config("ds-1", "损坏测试", "http://localhost:9200")));
        overwriteEncryptedColumn("api_key_enc", "enc:v1:AAAA");
        assertThrows(StoreException.class, () -> store.load());
    }

    @Test
    void load_missingOrWrongSizeKeyFileThrowsStoreException() throws Exception {
        store.saveAll(List.of(config("ds-1", "密钥测试", "http://localhost:9200")));
        Files.delete(keyFile());
        StoreException missing = assertThrows(StoreException.class, () -> store.load());
        assertTrue(missing.getMessage().contains("密钥"), missing.getMessage());

        Files.write(keyFile(), new byte[16]);
        StoreException wrongSize = assertThrows(StoreException.class, () -> store.load());
        assertTrue(wrongSize.getMessage().contains("密钥"), wrongSize.getMessage());

        // 换成另一把合法长度的密钥：所有密文认证失败。
        Files.write(keyFile(), new byte[32]);
        StoreException wrongKey = assertThrows(StoreException.class, () -> store.load());
        assertTrue(wrongKey.getMessage().contains("解密失败"), wrongKey.getMessage());
    }

    @Test
    void load_corruptedDatabaseFileThrowsStoreException() throws Exception {
        store.saveAll(List.of(config("ds-1", "数据库损坏", "http://localhost:9200")));
        Files.write(dbFile(), "this is not an H2 database".getBytes(StandardCharsets.UTF_8));
        StoreException e = assertThrows(StoreException.class, () -> store.load());
        // 损坏的文件可能表现为“无法打开数据源数据库”或“读取数据源失败”，两者都应转换为 StoreException。
        assertTrue(e.getMessage().contains("数据源"), e.getMessage());
        assertTrue(e.getMessage().contains("数据库") || e.getMessage().contains("读取"), e.getMessage());
    }

    @Test
    void load_corruptedHeadersJsonThrowsStoreException() throws Exception {
        store.saveAll(List.of(config("ds-1", "请求头损坏", "http://localhost:9200")));
        try (Connection connection = DriverManager.getConnection(jdbcUrl(), "sa", "")) {
            try (PreparedStatement ps = connection.prepareStatement("UPDATE datasources SET headers_json = ?")) {
                ps.setString(1, "{not json");
                ps.executeUpdate();
            }
        }
        StoreException e = assertThrows(StoreException.class, () -> store.load());
        assertTrue(e.getMessage().contains("自定义请求头"), e.getMessage());
    }

    // ------------------------------------------------------------------
    // 构造器、默认目录与线程行为
    // ------------------------------------------------------------------

    @Test
    void constructor_rejectsNullDataDir() {
        assertThrows(IllegalArgumentException.class, () -> new DataSourceStore(null));
    }

    @Test
    void defaultStore_usesSystemPropertyOrUserHome() {
        String originalDataDir = System.getProperty(DataSourceStore.DATA_DIR_PROPERTY);
        String originalHome = System.getProperty("user.home");
        try {
            System.clearProperty(DataSourceStore.DATA_DIR_PROPERTY);
            DataSourceStore fromHome = DataSourceStore.defaultStore();
            assertEquals(Path.of(originalHome, ".elastic-panel").toAbsolutePath().normalize(),
                    fromHome.dataDir().toAbsolutePath().normalize());

            System.setProperty(DataSourceStore.DATA_DIR_PROPERTY, dataDir.toString());
            DataSourceStore fromProperty = DataSourceStore.defaultStore();
            assertEquals(dataDir, fromProperty.dataDir());

            System.setProperty(DataSourceStore.DATA_DIR_PROPERTY, "   ");
            DataSourceStore fromBlankProperty = DataSourceStore.defaultStore();
            assertEquals(Path.of(originalHome, ".elastic-panel").toAbsolutePath().normalize(),
                    fromBlankProperty.dataDir().toAbsolutePath().normalize());
        } finally {
            if (originalDataDir == null) {
                System.clearProperty(DataSourceStore.DATA_DIR_PROPERTY);
            } else {
                System.setProperty(DataSourceStore.DATA_DIR_PROPERTY, originalDataDir);
            }
        }
    }

    @Test
    void relativeDataDirIsSupported() throws Exception {
        Path cwd = Path.of("").toAbsolutePath();
        Path relative = Path.of("target", "store-test-" + java.util.UUID.randomUUID());
        Path absolute = cwd.resolve(relative);
        try {
            DataSourceStore relativeStore = new DataSourceStore(relative);
            relativeStore.saveAll(List.of(config("r-1", "相对路径", "http://localhost:9200")));
            assertTrue(Files.isRegularFile(absolute.resolve(DataSourceStore.DATABASE_FILE_NAME)));
            assertEquals("r-1", new DataSourceStore(absolute).load().get(0).getId());
        } finally {
            try (Stream<Path> walk = Files.walk(absolute)) {
                walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> {
                    try {
                        Files.deleteIfExists(p);
                    } catch (IOException ignored) {
                        // 测试临时文件清理失败不影响测试结论。
                    }
                });
            }
        }
    }

    @Test
    void storeDirectoryIsCreatedAutomaticallyOnFirstSave() {
        Path nested = tempDir.resolve("a").resolve("b").resolve("数据源目录");
        DataSourceStore nestedStore = new DataSourceStore(nested);
        assertFalse(Files.exists(nested));
        nestedStore.saveAll(List.of(config("n-1", "嵌套目录", "http://localhost:9200")));
        assertTrue(Files.isDirectory(nested));
        assertTrue(Files.isRegularFile(nested.resolve(DataSourceStore.DATABASE_FILE_NAME)));
        assertEquals(1, nestedStore.load().size());
    }

    @Test
    void encryptedValuesIncludeLeadingAndTrailingWhitespaceAndUnicode() {
        DataSourceConfig config = new DataSourceConfig();
        config.setId("unicode-1");
        config.setName("中文数据源");
        config.setUrl("http://localhost:9200");
        config.setPassword("  密码 with spaces  ");
        config.setToken("emoji-😀-token");
        config.setApiKey("中文:密钥:值");
        store.saveAll(List.of(config));
        DataSourceConfig loaded = store.load().get(0);
        assertEquals("  密码 with spaces  ", loaded.getPassword());
        assertEquals("emoji-😀-token", loaded.getToken());
        assertEquals("中文:密钥:值", loaded.getApiKey());
    }

    @Test
    void saveAll_preservesConfiguredNonDefaultValuesAndHeadersRoundTripThroughJackson3() throws Exception {
        DataSourceConfig config = config("ds-json", "特殊字符", "http://localhost:9200");
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("X-Quote", "值含\"引号\"和\\反斜杠");
        headers.put("X-Unicode", "中文日本語한국어");
        headers.put("X-Empty", "");
        config.setHeaders(headers);
        config.setTimeoutSeconds(-5);
        config.setIgnoreTls(false);
        store.saveAll(List.of(config));

        String storedHeaders;
        try (Connection connection = DriverManager.getConnection(jdbcUrl(), "sa", "");
             Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("SELECT headers_json, timeout_seconds, ignore_tls FROM datasources")) {
            assertTrue(rs.next());
            storedHeaders = rs.getString("headers_json");
            assertEquals(-5, rs.getInt("timeout_seconds"));
            assertFalse(rs.getBoolean("ignore_tls"));
        }
        assertTrue(storedHeaders.contains("中文日本語한국어"), storedHeaders);
        assertFalse(storedHeaders.contains("\\u"), "headers_json 不应转义非 ASCII: " + storedHeaders);

        DataSourceConfig loaded = store.load().get(0);
        assertEquals(headers, loaded.getHeaders());
        assertEquals(List.copyOf(headers.keySet()), List.copyOf(loaded.getHeaders().keySet()));
        assertEquals(-5, loaded.getTimeoutSeconds());
        assertFalse(loaded.isIgnoreTls());
    }

    @Test
    void concurrentLoadDoesNotCorruptData() throws Exception {
        List<DataSourceConfig> many = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            many.add(config("id-" + i, "数据源 " + i, "http://host" + i + ":9200"));
        }
        store.saveAll(many);
        try (var pool = java.util.concurrent.Executors.newFixedThreadPool(4)) {
            List<java.util.concurrent.Callable<List<DataSourceConfig>>> calls = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                calls.add(store::load);
            }
            for (var future : pool.invokeAll(calls)) {
                List<DataSourceConfig> loaded = future.get();
                assertEquals(20, loaded.size());
                assertEquals("id-0", loaded.get(0).getId());
                assertEquals("明文密码-id-19", loaded.get(19).getPassword());
            }
        }
    }
}
