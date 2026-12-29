package com.elasticpanel.core.store;

import com.elasticpanel.core.StoreException;
import com.elasticpanel.core.json.JsonUtil;
import com.elasticpanel.core.model.AuthType;
import com.elasticpanel.core.model.DataSourceConfig;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 数据源配置的本地持久化存储，使用 H2 文件数据库。
 *
 * <p>数据库文件位于 {@code dataDir/elastic-panel.mv.db}，表名为 {@code datasources}。
 * password、token、apiKey 先使用 AES-256-GCM 加密再写入对应列，密钥保存在同目录的
 * {@code secret.key} 中。headers 以 JSON 文本明文保存，不加密。</p>
 *
 * <p>每次操作都独立打开并关闭数据库连接，实例不持有连接，可在不同线程中调用。</p>
 */
public class DataSourceStore {

    /** 数据源目录的系统属性名，优先于用户主目录。 */
    public static final String DATA_DIR_PROPERTY = "elasticpanel.dataDir";

    /** H2 数据库文件名（不含扩展名）。 */
    public static final String DATABASE_NAME = "elastic-panel";

    /** H2 数据库文件的实际文件名。 */
    public static final String DATABASE_FILE_NAME = DATABASE_NAME + ".mv.db";

    /** 密钥文件名。 */
    public static final String KEY_FILE_NAME = "secret.key";

    /** H2 连接使用的固定用户名，密码为空。 */
    private static final String DB_USER = "sa";
    private static final String DB_PASSWORD = "";

    private static final String ENC_PREFIX = "enc:v1:";
    private static final String CIPHER_TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int KEY_BYTES = 32;
    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;
    private static final int TAG_BYTES = TAG_BITS / 8;

    private static final ObjectMapper MAPPER = JsonUtil.mapper();
    private static final TypeReference<LinkedHashMap<String, String>> HEADERS_TYPE =
            new TypeReference<>() {
            };
    private static final SecureRandom RANDOM = new SecureRandom();

    private static final String CREATE_TABLE_SQL = """
            CREATE TABLE IF NOT EXISTS datasources (
                id VARCHAR PRIMARY KEY,
                name VARCHAR,
                url VARCHAR,
                auth_type VARCHAR,
                username VARCHAR,
                password_enc VARCHAR,
                token_enc VARCHAR,
                api_key_enc VARCHAR,
                headers_json VARCHAR,
                ignore_tls BOOLEAN,
                timeout_seconds INT,
                updated_at TIMESTAMP,
                sort_order INT
            )
            """;

    private static final String INSERT_SQL = """
            INSERT INTO datasources (
                id, name, url, auth_type, username, password_enc, token_enc, api_key_enc,
                headers_json, ignore_tls, timeout_seconds, updated_at, sort_order
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """;

    private static final String SELECT_SQL = """
            SELECT id, name, url, auth_type, username, password_enc, token_enc, api_key_enc,
                   headers_json, ignore_tls, timeout_seconds
            FROM datasources
            ORDER BY sort_order ASC
            """;

    private final Path dataDir;

    /**
     * 使用指定数据目录创建存储。目录和数据库文件在第一次保存时创建。
     */
    public DataSourceStore(Path dataDir) {
        if (dataDir == null) {
            throw new IllegalArgumentException("数据目录不能为空");
        }
        this.dataDir = dataDir;
    }

    /**
     * 默认存储：优先使用系统属性 {@code elasticpanel.dataDir}，
     * 未设置或为空白时使用 {@code 用户主目录/.elastic-panel}。
     */
    public static DataSourceStore defaultStore() {
        String override = System.getProperty(DATA_DIR_PROPERTY);
        if (override != null && !override.isBlank()) {
            return new DataSourceStore(Paths.get(override));
        }
        String userHome = System.getProperty("user.home");
        return new DataSourceStore(Paths.get(userHome, ".elastic-panel"));
    }

    /** 返回构造时传入的数据目录。 */
    public Path dataDir() {
        return dataDir;
    }

    /**
     * 加载全部数据源，按保存时的列表顺序返回。
     *
     * <p>数据库文件不存在时返回空列表。文件损坏、表结构异常、headers 不是合法 JSON 对象、
     * 或敏感字段密文无法解密时抛出 {@link StoreException}，消息不包含明文。</p>
     */
    public List<DataSourceConfig> load() {
        if (!Files.isRegularFile(dataDir.resolve(DATABASE_FILE_NAME))) {
            return List.of();
        }
        List<RawRow> rows = new ArrayList<>();
        try (Connection connection = openConnection(); Statement statement = connection.createStatement()) {
            try (ResultSet resultSet = statement.executeQuery(SELECT_SQL)) {
                while (resultSet.next()) {
                    rows.add(new RawRow(
                            resultSet.getString("id"),
                            resultSet.getString("name"),
                            resultSet.getString("url"),
                            resultSet.getString("auth_type"),
                            resultSet.getString("username"),
                            resultSet.getString("password_enc"),
                            resultSet.getString("token_enc"),
                            resultSet.getString("api_key_enc"),
                            resultSet.getString("headers_json"),
                            resultSet.getBoolean("ignore_tls"),
                            resultSet.getInt("timeout_seconds")));
                }
            }
        } catch (SQLException e) {
            throw new StoreException("读取数据源失败：" + e.getMessage(), e);
        }

        boolean hasCipherText = false;
        for (RawRow row : rows) {
            if (isNonEmpty(row.passwordEnc) || isNonEmpty(row.tokenEnc) || isNonEmpty(row.apiKeyEnc)) {
                hasCipherText = true;
                break;
            }
        }
        SecretKey key = hasCipherText ? readExistingKey() : null;

        List<DataSourceConfig> result = new ArrayList<>(rows.size());
        for (RawRow row : rows) {
            DataSourceConfig config = new DataSourceConfig();
            config.setId(row.id);
            config.setName(row.name);
            config.setUrl(row.url);
            config.setAuthType(parseAuthType(row.authType));
            config.setUsername(row.username);
            config.setPassword(decrypt(row.passwordEnc, key, "password"));
            config.setToken(decrypt(row.tokenEnc, key, "token"));
            config.setApiKey(decrypt(row.apiKeyEnc, key, "apiKey"));
            config.setHeaders(parseHeaders(row.headersJson));
            config.setIgnoreTls(row.ignoreTls);
            config.setTimeoutSeconds(row.timeoutSeconds);
            result.add(config);
        }
        return result;
    }

    /**
     * 用给定列表整体覆盖已保存的数据源。
     *
     * <p>先对传入列表做深拷贝再加密，不修改调用方对象。删除旧记录与插入新记录在同一个事务中完成，
     * 任何一步失败都会回滚并抛出 {@link StoreException}。列表顺序通过 sort_order 列保留。</p>
     *
     * @param configs 新的数据源列表，可为 null 或空列表（表示清空）
     * @throws StoreException 数据源 id 为空或重复、密钥读写失败、或数据库写入失败
     */
    public void saveAll(List<DataSourceConfig> configs) {
        List<DataSourceConfig> snapshot = new ArrayList<>();
        if (configs != null) {
            for (DataSourceConfig config : configs) {
                if (config == null) {
                    throw new StoreException("保存数据源失败：列表不能包含 null");
                }
                snapshot.add(config.copy());
            }
        }
        Set<String> ids = new HashSet<>();
        for (DataSourceConfig config : snapshot) {
            String id = config.getId();
            if (id == null || id.isBlank()) {
                throw new StoreException("保存数据源失败：数据源 id 不能为空");
            }
            if (!ids.add(id)) {
                throw new StoreException("保存数据源失败：数据源 id 重复: " + id);
            }
        }
        try {
            Files.createDirectories(dataDir);
        } catch (IOException e) {
            throw new StoreException("创建数据目录失败：" + exceptionMessage(e), e);
        }
        boolean needsKey = false;
        for (DataSourceConfig config : snapshot) {
            if (isNonEmpty(config.getPassword()) || isNonEmpty(config.getToken())
                    || isNonEmpty(config.getApiKey())) {
                needsKey = true;
                break;
            }
        }
        SecretKey key = needsKey ? loadOrCreateKey() : null;
        Timestamp now = Timestamp.from(Instant.now().truncatedTo(ChronoUnit.MILLIS));

        Connection connection = null;
        boolean committed = false;
        try {
            connection = openConnection();
            connection.setAutoCommit(false);
            try (Statement statement = connection.createStatement()) {
                statement.execute(CREATE_TABLE_SQL);
            }
            try (PreparedStatement delete = connection.prepareStatement("DELETE FROM datasources")) {
                delete.executeUpdate();
            }
            try (PreparedStatement insert = connection.prepareStatement(INSERT_SQL)) {
                for (int i = 0; i < snapshot.size(); i++) {
                    DataSourceConfig config = snapshot.get(i);
                    insert.setString(1, config.getId());
                    insert.setString(2, config.getName());
                    insert.setString(3, config.getUrl());
                    insert.setString(4, (config.getAuthType() == null ? AuthType.NONE : config.getAuthType()).name());
                    insert.setString(5, config.getUsername());
                    insert.setString(6, encrypt(config.getPassword(), key, "password"));
                    insert.setString(7, encrypt(config.getToken(), key, "token"));
                    insert.setString(8, encrypt(config.getApiKey(), key, "apiKey"));
                    insert.setString(9, serializeHeaders(config.getHeaders()));
                    insert.setBoolean(10, config.isIgnoreTls());
                    insert.setInt(11, config.getTimeoutSeconds());
                    insert.setTimestamp(12, now);
                    insert.setInt(13, i);
                    insert.addBatch();
                }
                insert.executeBatch();
            }
            connection.commit();
            committed = true;
        } catch (SQLException | RuntimeException e) {
            rollbackQuietly(connection, e);
            if (e instanceof StoreException storeException) {
                throw storeException;
            }
            throw new StoreException("保存数据源失败：" + exceptionMessage(e), e);
        } finally {
            if (connection != null) {
                try {
                    connection.close();
                } catch (SQLException e) {
                    if (committed) {
                        throw new StoreException("关闭数据库连接失败：" + exceptionMessage(e), e);
                    }
                    // 事务已回滚或提交失败，关闭连接时的异常不覆盖原始错误。
                }
            }
        }
    }

    // ------------------------------------------------------------------
    // 数据库连接
    // ------------------------------------------------------------------

    /**
     * 打开到 H2 文件数据库的连接。数据目录路径分隔符统一为 /，并转为绝对路径。
     */
    private Connection openConnection() {
        String url = jdbcUrl();
        try {
            return DriverManager.getConnection(url, DB_USER, DB_PASSWORD);
        } catch (SQLException e) {
            throw new StoreException("无法打开数据源数据库：" + exceptionMessage(e), e);
        }
    }

    private String jdbcUrl() {
        Path absolute = dataDir.toAbsolutePath().normalize();
        String path = absolute.toString().replace('\\', '/');
        if (path.indexOf(';') >= 0) {
            throw new StoreException("数据目录路径不能包含分号: " + path);
        }
        return "jdbc:h2:file:" + path + "/" + DATABASE_NAME;
    }

    private static void rollbackQuietly(Connection connection, Exception original) {
        if (connection == null) {
            return;
        }
        try {
            connection.rollback();
        } catch (SQLException rollbackError) {
            original.addSuppressed(rollbackError);
        }
    }

    // ------------------------------------------------------------------
    // 密钥文件与 AES-256-GCM
    // ------------------------------------------------------------------

    private Path keyFile() {
        return dataDir.resolve(KEY_FILE_NAME);
    }

    /**
     * 读取已有密钥，不存在时生成 32 字节随机密钥并写入 secret.key。
     */
    private SecretKey loadOrCreateKey() {
        Path keyFile = keyFile();
        if (Files.isRegularFile(keyFile)) {
            return readKeyFile(keyFile);
        }
        byte[] keyBytes = new byte[KEY_BYTES];
        RANDOM.nextBytes(keyBytes);
        try {
            Files.write(keyFile, keyBytes, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
        } catch (FileAlreadyExistsException e) {
            // 其他线程或实例已经先生成，使用已有的密钥。
            return readKeyFile(keyFile);
        } catch (IOException e) {
            throw new StoreException("写入密钥文件失败：" + exceptionMessage(e), e);
        }
        restrictKeyPermissions(keyFile);
        return new SecretKeySpec(keyBytes, "AES");
    }

    /**
     * 解密时读取已有密钥。密钥不存在说明密文来源与当前目录不匹配，应报错而不是生成新密钥。
     */
    private SecretKey readExistingKey() {
        Path keyFile = keyFile();
        if (!Files.isRegularFile(keyFile)) {
            throw new StoreException("密钥文件不存在，无法解密数据源密码：" + keyFile.getFileName());
        }
        return readKeyFile(keyFile);
    }

    private static SecretKey readKeyFile(Path keyFile) {
        byte[] keyBytes;
        try {
            keyBytes = Files.readAllBytes(keyFile);
        } catch (IOException e) {
            throw new StoreException("读取密钥文件失败：" + exceptionMessage(e), e);
        }
        if (keyBytes.length != KEY_BYTES) {
            throw new StoreException("密钥文件损坏：长度应为 " + KEY_BYTES + " 字节，实际为 " + keyBytes.length + " 字节");
        }
        return new SecretKeySpec(keyBytes, "AES");
    }

    /**
     * 在支持 POSIX 权限的文件系统上把密钥文件权限收紧为仅所有者可读写。
     * Windows 默认文件系统不支持 POSIX 权限，此时跳过。
     */
    private static void restrictKeyPermissions(Path keyFile) {
        try {
            if (keyFile.getFileSystem().supportedFileAttributeViews().contains("posix")) {
                Set<PosixFilePermission> permissions = PosixFilePermissions.fromString("rw-------");
                Files.setPosixFilePermissions(keyFile, permissions);
            }
        } catch (IOException | UnsupportedOperationException e) {
            // 权限收紧属于尽力而为，失败不影响加密数据写入。
        }
    }

    /**
     * 敏感字段的统一空值判断：null、空字符串和只有空白字符都视为没有值，不参与加密。
     */
    private static boolean isNonEmpty(String value) {
        return value != null && !value.isBlank();
    }

    /**
     * 加密敏感字段。null 或空字符串返回 null（写入 NULL）；非空值输出
     * {@code enc:v1:<Base64(iv + ciphertext + tag)>}，IV 为 12 字节随机数，认证标签 128 位。
     */
    private static String encrypt(String plainText, SecretKey key, String fieldName) {
        if (!isNonEmpty(plainText)) {
            return null;
        }
        if (key == null) {
            throw new StoreException("保存数据源失败：缺少加密密钥，字段 " + fieldName);
        }
        try {
            byte[] iv = new byte[IV_BYTES];
            RANDOM.nextBytes(iv);
            Cipher cipher = Cipher.getInstance(CIPHER_TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            byte[] cipherText = cipher.doFinal(plainText.getBytes(StandardCharsets.UTF_8));
            byte[] combined = new byte[iv.length + cipherText.length];
            System.arraycopy(iv, 0, combined, 0, iv.length);
            System.arraycopy(cipherText, 0, combined, iv.length, cipherText.length);
            return ENC_PREFIX + Base64.getEncoder().encodeToString(combined);
        } catch (GeneralSecurityException e) {
            throw new StoreException("加密敏感字段 " + fieldName + " 失败：" + e.getClass().getSimpleName(), e);
        }
    }

    /**
     * 解密敏感字段。null 或空字符串返回 null；非空值必须带有 enc:v1: 前缀并能通过认证标签校验，
     * 否则抛出 {@link StoreException}。异常消息只包含格式问题描述，不包含密文或明文。
     */
    private static String decrypt(String stored, SecretKey key, String fieldName) {
        if (!isNonEmpty(stored)) {
            return null;
        }
        if (!stored.startsWith(ENC_PREFIX)) {
            throw new StoreException("敏感字段 " + fieldName + " 的密文格式错误：缺少 " + ENC_PREFIX + " 前缀");
        }
        byte[] combined;
        try {
            combined = Base64.getDecoder().decode(stored.substring(ENC_PREFIX.length()));
        } catch (IllegalArgumentException e) {
            throw new StoreException("敏感字段 " + fieldName + " 的密文格式错误：不是合法的 Base64 编码", e);
        }
        if (combined.length < IV_BYTES + TAG_BYTES) {
            throw new StoreException("敏感字段 " + fieldName + " 的密文格式错误：数据长度不足");
        }
        if (key == null) {
            throw new StoreException("无法解密敏感字段 " + fieldName + "：缺少密钥");
        }
        try {
            byte[] iv = new byte[IV_BYTES];
            System.arraycopy(combined, 0, iv, 0, IV_BYTES);
            Cipher cipher = Cipher.getInstance(CIPHER_TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            byte[] plainText = cipher.doFinal(combined, IV_BYTES, combined.length - IV_BYTES);
            return new String(plainText, StandardCharsets.UTF_8);
        } catch (GeneralSecurityException e) {
            throw new StoreException("敏感字段 " + fieldName + " 解密失败：密钥不匹配或密文已损坏", e);
        }
    }

    // ------------------------------------------------------------------
    // 字段转换
    // ------------------------------------------------------------------

    private static AuthType parseAuthType(String stored) {
        if (stored == null || stored.isBlank()) {
            return AuthType.NONE;
        }
        try {
            return AuthType.valueOf(stored);
        } catch (IllegalArgumentException e) {
            throw new StoreException("数据源认证方式无效：" + stored, e);
        }
    }

    private static String serializeHeaders(Map<String, String> headers) {
        Map<String, String> safe = headers == null ? new LinkedHashMap<>() : new LinkedHashMap<>(headers);
        try {
            return MAPPER.writeValueAsString(safe);
        } catch (JacksonException e) {
            throw new StoreException("序列化自定义请求头失败：" + exceptionMessage(e), e);
        }
    }

    private static Map<String, String> parseHeaders(String headersJson) {
        if (headersJson == null || headersJson.isBlank()) {
            return new LinkedHashMap<>();
        }
        try {
            LinkedHashMap<String, String> headers = MAPPER.readValue(headersJson, HEADERS_TYPE);
            return headers == null ? new LinkedHashMap<>() : headers;
        } catch (JacksonException e) {
            throw new StoreException("自定义请求头 JSON 已损坏：" + e.getOriginalMessage(), e);
        }
    }

    private static String exceptionMessage(Throwable e) {
        String message = e.getMessage();
        if (message == null || message.isBlank()) {
            return e.getClass().getSimpleName();
        }
        return message;
    }

    /**
     * 从数据库读出的原始一行，敏感字段仍是密文。
     */
    private record RawRow(String id, String name, String url, String authType, String username,
                          String passwordEnc, String tokenEnc, String apiKeyEnc, String headersJson,
                          boolean ignoreTls, int timeoutSeconds) {
    }
}
