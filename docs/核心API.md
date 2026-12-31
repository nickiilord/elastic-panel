# 核心后端 API 说明

本文档说明 elastic-panel 核心后端（`com.elasticpanel.core`）的包结构、公开 API、行为约定、存储方案和安全边界。界面层按这些签名调用核心层；如需调整，应先更新本文档并尽量保留兼容方法。

- 运行环境：JDK 27（`maven.compiler.release=27`）。
- JSON 库：Jackson 3（坐标 `tools.jackson.core:jackson-databind:3.3.1`，主键类型包为 `tools.jackson.databind.*`）；注解仍使用 `com.fasterxml.jackson.annotation.*`。
- 嵌入式数据库：H2 2.6.260（文件数据库，用于保存数据源配置）。
- 测试框架：JUnit 6.1.3（`junit-jupiter`）。

## 1. 包结构

```text
com.elasticpanel.core
├── EsClientException.java        客户端调用异常
├── JsonFormatException.java      JSON 解析/校验异常
├── StoreException.java           持久化与加解密异常
├── json/
│   └── JsonUtil.java             JSON 解析、格式化与紧凑输出
├── http/
│   ├── EsUrls.java               URL 规范化与拼接
│   └── EsClient.java             Elasticsearch HTTP 客户端
├── model/
│   ├── AuthType.java             认证方式枚举
│   ├── DataSourceConfig.java     数据源配置 POJO
│   ├── IndexInfo.java            索引概览
│   ├── FilterOperator.java       过滤操作符枚举
│   ├── SearchFilter.java         单个过滤条件
│   ├── SearchRequest.java        搜索请求
│   ├── SearchHit.java            单条命中
│   ├── SearchResult.java         搜索结果
│   ├── QueryEndpoint.java        查询端点白名单枚举
│   ├── QueryResponse.java        原始查询响应
│   └── ConnectionTestResult.java 连接测试结果
├── query/
│   └── SearchQueryBuilder.java   搜索请求体构造
├── store/
│   ├── DataSourceStore.java      数据源持久化（H2 文件数据库 + AES-256-GCM）
│   └── QueryHistoryStore.java    查询历史与收藏持久化（同一 H2 数据库）
├── update/
│   └── UpdateChecker.java        手动检查更新（语义化版本比较 + Release 元数据解析）
└── util/
    └── ByteSizes.java            字节数格式化（供 EsClient 与界面共用）
```

核心层不依赖 UI 包，可被后台线程直接调用。

## 2. 模型层 `com.elasticpanel.core.model`

### 2.1 `AuthType`

枚举值：`NONE`、`BASIC`、`BEARER`、`API_KEY`。每个枚举带中文标签，可通过 `getLabel()` 获取：`无认证`、`Basic 认证`、`Bearer Token`、`API Key`。

### 2.2 `DataSourceConfig`

普通 JavaBean，带 `@JsonIgnoreProperties(ignoreUnknown = true)`，可被 Jackson 3 序列化和反序列化。提供无参构造器、全部字段的 getter/setter。

| 字段 | 类型 | 默认值 | 说明 |
| --- | --- | --- | --- |
| `id` | `String` | `null` | 数据源标识 |
| `name` | `String` | `null` | 显示名称 |
| `url` | `String` | `null` | Elasticsearch 基地址 |
| `authType` | `AuthType` | `AuthType.NONE` | 认证方式，传入 `null` 时归一化为 `NONE` |
| `username` | `String` | `null` | Basic 认证用户名 |
| `password` | `String` | `null` | Basic 认证密码，敏感字段 |
| `token` | `String` | `null` | Bearer Token，敏感字段 |
| `apiKey` | `String` | `null` | API Key，敏感字段 |
| `headers` | `Map<String, String>` | 空 `LinkedHashMap` | 自定义请求头，按插入顺序保存；setter 会复制传入的 Map |
| `ignoreTls` | `boolean` | `false` | 是否跳过证书与主机名校验 |
| `timeoutSeconds` | `int` | `15` | 超时秒数，小于等于 0 时由客户端按 15 处理 |

- `public DataSourceConfig copy()`：深拷贝。`headers` 复制为新的 `LinkedHashMap`，其余字段直接复制。
- 布尔字段的读取方法为 `isIgnoreTls()`，写入方法为 `setIgnoreTls(boolean)`。

### 2.3 `IndexInfo`

```java
public record IndexInfo(String name, String health, String status, long docsCount, String storeSize)
```

`health`、`status` 未知时为空字符串；`docsCount` 缺失时为 0；`storeSize` 是已经格式化好的可读文本，例如 `1.2 MB`。

### 2.4 `FilterOperator`

枚举值及 `getLabel()`：

| 枚举值 | 标签 | 含义 |
| --- | --- | --- |
| `TERM` | 等于 | 字段值等于指定值 |
| `MATCH` | 包含 | 字段值匹配指定文本 |
| `PREFIX` | 前缀 | 字段值以指定文本开头 |
| `WILDCARD` | 通配符 | 字段值匹配通配符表达式 |
| `EXISTS` | 存在 | 字段存在且非空 |

### 2.5 `SearchFilter`

```java
public record SearchFilter(String field, FilterOperator operator, String value)
```

紧凑构造器校验：

- `field` 为 `null` 或空白时抛出 `IllegalArgumentException`。
- `operator` 为 `null` 时抛出 `IllegalArgumentException`。
- 除 `EXISTS` 外的操作符要求 `value` 非 `null` 且非空字符串，否则抛出 `IllegalArgumentException`。
- `EXISTS` 允许 `value` 为 `null` 或空字符串。

另提供便捷构造器 `public SearchFilter(String field)`，等价于 `new SearchFilter(field, FilterOperator.EXISTS, null)`。

### 2.6 `SearchRequest`

```java
public record SearchRequest(String index, String keyword, List<SearchFilter> filters, int page, int pageSize,
                            String sortField, boolean sortDesc, String timeField, TimeRange timeRange)
```

- `index` 不能为 `null` 或空白，否则抛出 `IllegalArgumentException`。
- `filters` 为 `null` 时归一化为 `List.of()`；非 `null` 时逐项检查不能为 `null`，并复制为不可变列表，外部修改原列表不影响请求对象。
- `page` 必须大于等于 0，`pageSize` 必须在 1 到 200 之间（含边界），否则抛出 `IllegalArgumentException`。常量 `MIN_PAGE_SIZE = 1`、`MAX_PAGE_SIZE = 200`。
- `keyword` 允许为 `null` 或空白，表示不限定关键词。
- `sortField` 为 `null` 或空白时不排序；非空时 `sortDesc` 决定升序或降序。
- `timeRange` 为 `null` 时按 `TimeRange.ALL` 处理；启用时间范围时 `timeField` 不能为空，否则抛出 `IllegalArgumentException`。

便捷构造器：

```java
public SearchRequest(String index, String keyword, int page, int pageSize)
public SearchRequest(String index, String keyword, List<SearchFilter> filters, int pageSize) // 第一页，page = 0
public SearchRequest(String index, String keyword, List<SearchFilter> filters, int page, int pageSize) // 兼容旧调用
```

### 2.7 `SearchHit` 与 `SearchResult`

```java
public record SearchHit(String id, String index, JsonNode source, String sourceJson)
public record SearchResult(long total, List<SearchHit> hits, long tookMs, boolean timedOut)
```

- `SearchHit.source` 为 Jackson 3 的 `tools.jackson.databind.JsonNode`；缺失或为 `null` 时是空对象。`sourceJson` 是该对象的紧凑单行 JSON，中文不转义。
- `SearchResult` 的紧凑构造器会把 `hits` 复制为不可变列表（`null` 按空列表处理）。

### 2.8 `QueryEndpoint`

固定端点白名单，界面只能选择枚举值，不能自由输入路径或查询参数。

| 枚举值 | `getPath()` | `getDefaultMethod()` | `getLabel()` |
| --- | --- | --- | --- |
| `SEARCH` | `_search` | `POST` | `搜索 _search` |
| `COUNT` | `_count` | `POST` | `计数 _count` |
| `MAPPING` | `_mapping` | `GET` | `映射 _mapping` |
| `SETTINGS` | `_settings` | `GET` | `设置 _settings` |
| `STATS` | `_stats` | `GET` | `统计 _stats` |
| `VALIDATE_QUERY` | `_validate/query` | `POST` | `校验查询` |
| `ANALYZE` | `_analyze` | `POST` | `分词分析 _analyze` |
| `FIELD_CAPS` | `_field_caps` | `GET` | `字段类型 _field_caps` |

`toString()` 返回与 `getLabel()` 相同的文本。

### 2.9 `QueryResponse` 与 `ConnectionTestResult`

```java
public record QueryResponse(int statusCode, String body, long durationMs, String requestUrl,
                            String method, long responseBytes)

public record ConnectionTestResult(boolean success, String message, String clusterName, String version,
                                   String clusterUuid, long durationMs, int statusCode)
```

- `QueryResponse.responseBytes` 是响应体字符串的 UTF-8 字节数。
- `ConnectionTestResult` 失败时 `clusterName`、`version`、`clusterUuid` 为空字符串；网络错误时 `statusCode` 为 0。

## 3. 异常 `com.elasticpanel.core`

| 异常 | 构造器 | 说明 |
| --- | --- | --- |
| `EsClientException`（继承 `RuntimeException`） | `(String message)`、`(String message, int statusCode)`、`(String message, Throwable cause)` | `getStatusCode()` 返回 HTTP 状态码；0 表示网络错误或本地校验失败。带 cause 的构造器状态码为 0 |
| `JsonFormatException`（继承 `RuntimeException`） | `(String message)`、`(String message, Throwable cause)` | JSON 为空、格式非法或顶层不是对象 |
| `StoreException`（继承 `RuntimeException`） | `(String message)`、`(String message, Throwable cause)` | 存储读写、密钥、加解密或参数校验失败 |

## 4. JSON 工具 `com.elasticpanel.core.json.JsonUtil`

工具类，构造器私有，所有方法为静态方法。内部共享的 Jackson `ObjectMapper` 构建后不再修改，可被多个线程同时使用。

| 方法 | 行为 |
| --- | --- |
| `public static JsonNode parse(String json)` | 把文本解析为 JSON 树。`null`、空串、空白或非法 JSON 抛出 `JsonFormatException`，消息含原因。拒绝尾随内容，例如 `{}{}` 和 `{"a":1} trailing` |
| `public static ObjectNode parseObject(String json)` | 先按 `parse` 解析，再要求顶层是 JSON 对象；否则抛出 `JsonFormatException("请求体必须是 JSON 对象")` |
| `public static String pretty(String json)` | 解析后漂亮打印。非法 JSON 抛出 `JsonFormatException` |
| `public static String pretty(JsonNode node)` | 漂亮打印节点，`node` 为 `null` 抛出 `JsonFormatException` |
| `public static String compact(JsonNode node)` | 输出紧凑单行 JSON，`node` 为 `null` 抛出 `JsonFormatException` |
| `public static String compact(String json)` | 解析后输出紧凑单行 JSON，非法 JSON 抛出 `JsonFormatException` |
| `public static boolean isValidJson(String json)` | 文本非空且能通过 `parse` 时返回 `true`，否则返回 `false`，不抛异常 |
| `public static ObjectMapper mapper()` | 返回一个新的、独立的 Jackson 3 `ObjectMapper`（已启用拒绝尾随内容），调用方可自行配置而不影响工具类 |

行为说明：

- `pretty` 使用两个空格缩进，换行固定为 LF（`\n`），不随操作系统变化；对象成员各占一行并输出标准的 `"key": value` 形式（冒号前不留空格）；数组元素在 Jackson 3 的带缩进格式器下也各占一行。
- `pretty` 与 `compact` 都不转义非 ASCII 字符，中文、日文、韩文等保持原字符。
- Jackson 3 中 `JsonNode.isContainerNode()` 已改名为 `isContainer()`；`JsonNode.asText(...)` 已废弃，本模块统一使用 `asString(...)`。`ObjectNode.put(String, String)`、`putObject(String)`、`putArray(String)` 仍然可用，`SearchQueryBuilder` 直接使用这些方法写入字段名和值。

`pretty` 输出示例（换行为 LF）：

```json
{
  "name": "中文",
  "nested": {
    "list": [
      1,
      2
    ]
  }
}
```

## 5. HTTP 层 `com.elasticpanel.core.http`

### 5.1 `EsUrls`

所有 URL 都由数据源基地址、经过校验的索引表达式和固定端点白名单拼接而成，不接受界面输入的任意路径或查询参数。

| 方法 | 行为 |
| --- | --- |
| `public static String normalizeBaseUrl(String rawUrl)` | 规范化基地址：去除首尾空白；只接受 `http`、`https`；协议名转小写；要求主机名有效；端口必须是 1 到 65535；拒绝查询参数、片段和内嵌用户名密码；保留路径前缀；合并路径中连续的斜杠；去掉末尾全部斜杠。非法时抛出 `IllegalArgumentException` |
| `public static String encodeIndex(String index)` | 去除首尾空白后校验索引表达式并原样返回。允许 `_all`、逗号分隔的多个索引和 `*` 通配符；每个逗号段只允许字母、数字、`*`、`-`、`_`、`.`；拒绝空段、`.`、`..`、包含 `..` 的段、空白及 `/`、`?`、`#`、`%`、`&`、`=` 等其他字符。非法时抛出 `IllegalArgumentException` |
| `public static String buildRootUrl(DataSourceConfig ds)` | `normalizeBaseUrl(ds.getUrl()) + "/"`，末尾带一个斜杠 |
| `public static String buildIndexUrl(DataSourceConfig ds, String index, QueryEndpoint endpoint)` | `基地址/索引/端点路径`；索引非法或端点为 `null` 抛出 `IllegalArgumentException` |
| `public static String buildIndexUrl(String baseUrl, String index, QueryEndpoint endpoint)` | 同上，基地址为字符串，内部先规范化 |
| `public static String buildCatIndicesUrl(DataSourceConfig ds)` | 构造索引列表 URL，查询参数固定为 `format=json&bytes=b&h=index,health,status,docs.count,store.size&s=index`，不接受外部输入 |

URL 示例（假设数据源 URL 为 `http://localhost:9200`）：

```text
GET  http://localhost:9200/
GET  http://localhost:9200/_cat/indices?format=json&bytes=b&h=index,health,status,docs.count,store.size&s=index
POST http://localhost:9200/logs-*/_search
POST http://localhost:9200/logs/_count
GET  http://localhost:9200/logs-2025/_mapping
GET  http://localhost:9200/logs,gz/_settings
GET  http://localhost:9200/logs/_stats
POST http://localhost:9200/logs/_validate/query
POST http://localhost:9200/logs/_analyze
GET  http://localhost:9200/logs/_field_caps
```

基地址带路径前缀时，所有端点都拼在前缀之后：

```text
数据源 URL：http://host:9200/es/
_search：    http://host:9200/es/logs/_search
_cat/indices：http://host:9200/es/_cat/indices?format=json&bytes=b&h=index,health,status,docs.count,store.size&s=index
```

规范化示例：

```text
"  HTTP://host:9200//es//prod///  "  ->  "http://host:9200/es/prod"
"http://host:9200/?pretty=true"    ->  IllegalArgumentException（不允许查询参数）
"http://host:0"                    ->  IllegalArgumentException（端口超出 1..65535）
"http://user:pass@host:9200"       ->  IllegalArgumentException（不允许内嵌凭证）
```

索引表达式示例：

```text
logs-2025.01              -> logs-2025.01
logs-*,metrics-*          -> logs-*,metrics-*
_all                      -> _all
a,,b / ../secret / a/b    -> IllegalArgumentException
```

### 5.2 `EsClient`

无参构造器 `public EsClient()`。客户端没有共享可变状态，每次请求按数据源配置新建并关闭一个 `java.net.http.HttpClient`，可在多个后台线程中同时调用。

公开常量：`DEFAULT_TIMEOUT_SECONDS = 15`、`REQUEST_TIMEOUT_MULTIPLIER = 2`、`USER_AGENT = AppVersion.USER_AGENT`。`AppVersion` 从 Maven resource filtering 生成的 `version.properties` 读取版本号，当前 `USER_AGENT` 解析为 `elastic-panel/0.2.1`。

#### 请求头与认证

- 默认请求头：`Accept: application/json`、`User-Agent: elastic-panel/0.2.1`（来自 `AppVersion.USER_AGENT`）。
- 有请求体时添加 `Content-Type: application/json`。判断标准是请求体非 `null` 且非空白。
- 认证头：
  - `NONE`：不添加 `Authorization`。
  - `BASIC`：`Authorization: Basic Base64(username:password)`，其中 `Base64` 使用 UTF-8 编码后的 `username:password` 字节；缺失的用户名或密码按空字符串处理。
  - `BEARER`：`Authorization: Bearer <token>`。
  - `API_KEY`：`apiKey` 含英文冒号 `:` 时发送 `Authorization: ApiKey Base64(apiKey)`（视为 `id:key` 明文）；否则发送 `Authorization: ApiKey <apiKey>`（视为已编码）。
- 自定义请求头最后添加。与默认头或认证头同名时（比较不区分大小写），只发送自定义头的值，不追加重复头。请求头名称或值不符合 HTTP 头格式（例如值包含中文等非 ASCII 字符）时，JDK 会拒绝；`testConnection` 将其作为失败结果返回，`listIndices`、`search`、`executeQuery` 抛出 `EsClientException`。

#### 超时与 TLS

- 连接超时 `connectTimeout = timeoutSeconds` 秒；`timeoutSeconds <= 0` 时按 15 秒。
- 单次请求超时 `request timeout = timeoutSeconds * 2` 秒（`timeoutSeconds <= 0` 时按 15 秒计算，即 30 秒），给返回较慢的查询留出时间。
- `ignoreTls = false`：使用默认 `SSLContext` 和 JDK 的 HTTPS 证书与主机名校验；自签证书或主机名不匹配会导致失败。
- `ignoreTls = true`：使用信任所有证书的 `SSLContext`，并把 `SSLParameters` 的端点识别算法设为空串；同时使用自定义的 `X509ExtendedTrustManager`，其证书校验方法全部空实现。JDK 27 的 `HttpClient` 内部会强制把端点识别算法改为 `HTTPS`，仅设置空算法不会跳过主机名校验，因此实际起作用的机制是自定义 TrustManager 直接接受任意证书链、不执行任何校验。该配置只应用于开启了 `ignoreTls` 的数据源。
- 重定向：不自动跟随（`Redirect.NEVER`），3xx 响应按非 2xx 处理。

#### 方法

##### `public ConnectionTestResult testConnection(DataSourceConfig ds)`

向 `EsUrls.buildRootUrl(ds)` 发送 GET 请求。耗时用 `System.nanoTime()` 计算。

- 2xx 且响应体是 JSON 对象：解析 `cluster_name`、`version.number`、`cluster_uuid`（缺失、为 `null` 或非文本节点时取空字符串），返回 `success=true`、`message="连接成功"`、`statusCode` 为 HTTP 状态码、耗时。
- 非 2xx：返回 `success=false`，`message` 以 `HTTP <状态码>` 开头，响应 JSON 中同时存在 `error.reason`、`error.type` 时采用 `reason`，只有 `type` 时采用 `type`；`statusCode` 为 HTTP 状态码。
- 2xx 但响应体为空、不是合法 JSON 或顶层不是 JSON 对象：返回 `success=false`，`message` 说明响应不是合法的 JSON 对象，`statusCode` 保留 HTTP 状态码。
- 数据源为 `null`、URL 非法、请求头非法、网络异常、请求超时：返回 `success=false`，`statusCode=0`，`message` 携带原因。
- 本方法不抛出异常。

##### `public List<IndexInfo> listIndices(DataSourceConfig ds)`

向 `EsUrls.buildCatIndicesUrl(ds)` 发送 GET 请求。

- 非 2xx：抛出 `EsClientException`，`getStatusCode()` 为 HTTP 状态码，消息为 `Elasticsearch 返回 HTTP <状态码>: <error.reason 或 error.type>`；响应体中没有可提取的错误说明时只保留状态码部分。
- 2xx 但响应体不是合法 JSON 或顶层不是数组：抛出 `EsClientException`（消息说明响应格式错误，状态码为 HTTP 状态码）。
- 解析 JSON 数组中的每个对象：
  - `index`：索引名称；缺失或为 `null` 的项跳过。
  - `health`、`status`：缺失或 `null` 时为空字符串。
  - `docs.count`：可能是 `null`、数字或数字字符串；缺失、`null`、非数字按 0。
  - `store.size`：以 `bytes=b` 返回的字节数字符串，按 1024 进制格式化，单位依次为 `B`、`KB`、`MB`、`GB`、`TB`，B 以外的单位保留 1 位小数；0 输出 `0 B`。示例：`0 -> 0 B`、`1024 -> 1.0 KB`、`1258291 -> 1.2 MB`、`1073741824 -> 1.0 GB`、`1099511627776 -> 1.0 TB`。
- 按索引名称的字典序排序，返回 `List.copyOf` 生成的不可变列表。
- 网络异常等其他错误转换为 `EsClientException`，状态码为 0。

##### `public SearchResult search(DataSourceConfig ds, SearchRequest request)`

- 用 `SearchQueryBuilder.buildJson(request)` 生成请求体；向 `EsUrls.buildIndexUrl(ds, request.index(), QueryEndpoint.SEARCH)` 发送 POST 请求。
- 非 2xx：抛出 `EsClientException`，状态码为 HTTP 状态码，消息包含 `error.reason`（没有时用 `error.type`）。2xx 但响应体不是合法 JSON 或顶层不是对象时也抛出 `EsClientException`。
- 解析响应：
  - `hits.total` 同时兼容对象形式 `{"value":10000,"relation":"gte"}` 与 ES 7 的数字形式 `10000`；都缺失时为 0。
  - `hits.hits` 数组每项取 `_id`、`_index`、`_source`；`_source` 缺失或为 `null` 时使用空 `ObjectNode`，`sourceJson` 为 `JsonUtil.compact(source)`。`_id`、`_index` 缺失时为空字符串。
  - `took` 缺失时为 0，`timed_out` 缺失时为 `false`。
- 返回 `new SearchResult(total, hits, tookMs, timedOut)`，其中 `hits` 为不可变列表。
- 网络异常、超时等转换为 `EsClientException`，状态码为 0，异常保留原始 `cause`。
- `ds` 为 `null` 或 `request` 为 `null` 时抛出 `IllegalArgumentException`；索引表达式非法时由 `EsUrls.encodeIndex` 抛出 `IllegalArgumentException`。

##### `public QueryResponse executeQuery(DataSourceConfig ds, String index, QueryEndpoint endpoint, String body)`

- `endpoint` 为 `null` 时抛出 `EsClientException("查询端点不能为空")`；`ds` 为 `null` 时抛出 `IllegalArgumentException`。
- `index` 经 `EsUrls.encodeIndex` 校验，非法时抛出 `IllegalArgumentException`。
- URL 为 `EsUrls.buildIndexUrl(ds, index, endpoint)`；HTTP 方法固定为 `endpoint.getDefaultMethod()`；不在 URL 上自动附加任何查询参数。
- `body` 为 `null` 或空白时视为没有请求体：使用 `BodyPublishers.noBody()`，不添加 `Content-Type`。
- `body` 非空白时先经 `JsonUtil.parse(body)` 校验是否为合法 JSON（不要求顶层是对象）；非法时抛出 `EsClientException`，消息以 `请求体不是合法的 JSON: ` 开头，状态码为 0，并且不发出网络请求。
- GET 端点也允许携带请求体，使用 `method("GET", BodyPublishers.ofString(body, UTF_8))` 发送。
- HTTP 2xx、4xx、5xx 都正常返回 `QueryResponse`，不抛出异常；`statusCode` 为实际状态码，`body` 为响应体文本，`durationMs` 为 `System.nanoTime()` 计算的毫秒数，`requestUrl` 为实际请求 URL，`method` 为实际方法，`responseBytes` 为响应体 UTF-8 字节数。
- 网络异常、超时等抛出 `EsClientException`，状态码为 0。3xx 不作为错误抛出，按普通响应返回。

##### `public static String formatBytes(long bytes)`

把字节数格式化为 `B`、`KB`、`MB`、`GB`、`TB`；小于等于 0 输出 `0 B`，B 以外保留 1 位小数（`Locale.ROOT`）。实现委托给 `com.elasticpanel.core.util.ByteSizes.format(long)`，界面层也复用同一工具。

## 6. 查询构造器 `com.elasticpanel.core.query.SearchQueryBuilder`

| 方法 | 行为 |
| --- | --- |
| `public static String buildJson(SearchRequest request)` | 生成紧凑单行 JSON 请求体，中文不转义 |
| `public static ObjectNode buildQuery(SearchRequest request)` | 返回完整的 Jackson 3 `ObjectNode` 请求体 |

`request` 为 `null` 时抛出 `IllegalArgumentException`。请求体固定包含：

- `from = page * pageSize`（按 `long` 计算，避免大页码整数溢出）；
- `size = pageSize`；
- `track_total_hits = true`。

查询部分规则：

- 关键词存在且非空白时，`bool.must` 中加入一个 `simple_query_string`：

  ```json
  {"simple_query_string":{"query":"<关键词>","fields":["*"],"default_operator":"and","lenient":true}}
  ```

- 每个过滤条件加入 `bool.filter` 数组：

  | 操作符 | 生成的过滤条件 |
  | --- | --- |
  | `TERM` | `{"term":{"<field>":{"value":"<value>"}}}` |
  | `MATCH` | `{"match":{"<field>":{"query":"<value>"}}}` |
  | `PREFIX` | `{"prefix":{"<field>":{"value":"<value>"}}}` |
  | `WILDCARD` | `{"wildcard":{"<field>":{"value":"<value>"}}}` |
  | `EXISTS` | `{"exists":{"field":"<field>"}}` |

- 既没有关键词也没有过滤条件时，`query` 为 `{"match_all":{}}`。
- 否则 `query` 为 `{"bool":{...}}`，其中只包含实际有内容的部分：`must` 仅在有关键词时出现，`filter` 仅在存在过滤条件时出现。
- 字段名通过 `ObjectNode.putObject(field)` 等方式作为单个 JSON 键原样写入。Jackson 不会把字段名里的点号解释为路径，例如 `kubernetes.labels.app.kubernetes.io/name` 会原样成为一个键。
- 输出的紧凑 JSON 不转义中文和其他非 ASCII 字符。

无关键词、无过滤条件、`page = 0`、`pageSize = 20` 时的完整请求体：

```json
{"from":0,"size":20,"track_total_hits":true,"query":{"match_all":{}}}
```

带关键词与过滤条件、`page = 1`、`pageSize = 20` 时的完整请求体（为了便于阅读，以下分行展示；实际输出为紧凑单行）：

```json
{
  "from": 20,
  "size": 20,
  "track_total_hits": true,
  "query": {
    "bool": {
      "must": [
        {
          "simple_query_string": {
            "query": "连接超时",
            "fields": ["*"],
            "default_operator": "and",
            "lenient": true
          }
        }
      ],
      "filter": [
        {"term": {"level": {"value": "ERROR"}}},
        {"match": {"message": {"query": "数据库"}}},
        {"exists": {"field": "trace.id"}}
      ]
    }
  }
}
```

## 7. 存储 `com.elasticpanel.core.store.DataSourceStore`

### 7.1 对外 API

| 方法 | 行为 |
| --- | --- |
| `public DataSourceStore(Path dataDir)` | 使用指定数据目录；`dataDir` 为 `null` 抛出 `IllegalArgumentException`。构造时不创建目录或数据库文件 |
| `public static DataSourceStore defaultStore()` | 优先使用系统属性 `elasticpanel.dataDir`（非 `null` 且非空白）；否则使用 `Paths.get(System.getProperty("user.home"), ".elastic-panel")` |
| `public Path dataDir()` | 返回构造时传入的数据目录 |
| `public List<DataSourceConfig> load()` | 读取全部数据源，按保存时的顺序返回 |
| `public void saveAll(List<DataSourceConfig> configs)` | 用给定列表整体覆盖已保存的数据源 |

公开常量：`DATA_DIR_PROPERTY = "elasticpanel.dataDir"`、`DATABASE_NAME = "elastic-panel"`、`DATABASE_FILE_NAME = "elastic-panel.mv.db"`、`KEY_FILE_NAME = "secret.key"`。

### 7.2 文件与 H2 数据库

- 数据目录：`dataDir`，首次 `saveAll` 时用 `Files.createDirectories` 自动创建（包括父目录）。
- 数据库文件：`dataDir/elastic-panel.mv.db`。
- JDBC URL：`jdbc:h2:file:<dataDir 绝对路径>/elastic-panel`，绝对路径规范化后把分隔符统一替换为 `/`。数据目录路径中不能包含分号 `;`。数据库用户固定为 `sa`，密码为空。
- 每次 `load`、`saveAll` 都通过 `DriverManager.getConnection` 打开一个连接，操作结束即关闭；实例本身不保存连接，可被多个线程调用。
- `load` 时数据库文件不存在：直接返回空列表 `List.of()`，不创建目录、数据库文件或密钥文件。
- `load` 时文件存在：每次返回新的 `ArrayList<DataSourceConfig>`，元素是新的对象，修改返回值不影响存储内容。
- 数据库文件损坏或无法打开：抛出 `StoreException`。

表结构（`saveAll` 时执行 `CREATE TABLE IF NOT EXISTS datasources`）：

| 列名 | 类型 | 说明 |
| --- | --- | --- |
| `id` | `VARCHAR PRIMARY KEY` | 数据源 id |
| `name` | `VARCHAR` | 名称，明文 |
| `url` | `VARCHAR` | 基地址，明文 |
| `auth_type` | `VARCHAR` | `AuthType` 名称，例如 `BASIC`；配置为 `null` 时存 `NONE` |
| `username` | `VARCHAR` | 用户名，明文 |
| `password_enc` | `VARCHAR` | 加密后的密码或 `NULL` |
| `token_enc` | `VARCHAR` | 加密后的 token 或 `NULL` |
| `api_key_enc` | `VARCHAR` | 加密后的 API Key 或 `NULL` |
| `headers_json` | `VARCHAR` | 自定义请求头的 JSON 文本，明文 |
| `ignore_tls` | `BOOLEAN` | 是否忽略 TLS 校验 |
| `timeout_seconds` | `INT` | 超时秒数，原值保存 |
| `updated_at` | `TIMESTAMP` | 本次保存的时间 |
| `sort_order` | `INT` | 在传入列表中的下标（从 0 开始），用于保持界面顺序 |

### 7.3 `saveAll` 语义

1. 先做参数校验：`configs` 可以为 `null` 或空列表（表示清空）；列表元素为 `null`，或某个数据源的 `id` 为 `null`/空白/重复时，抛出 `StoreException`，此时不会修改数据库中的已有内容。
2. 对每个配置调用 `copy()` 生成快照，后续只处理快照，不修改传入对象，也不持有传入列表的引用。
3. 只加密敏感字段。若快照中没有任何需要加密的敏感值，不读取也不创建密钥文件。
4. 在同一个数据库连接上关闭自动提交：执行建表（如不存在）、`DELETE FROM datasources`、批量 `INSERT`，全部成功后提交；任一步骤失败则执行 `rollback()` 并抛出 `StoreException`，原有记录保持不变。
5. `load` 按 `ORDER BY sort_order ASC` 读取，因此保存时的顺序与加载顺序一致。

### 7.4 加密方案

- 算法：AES-256-GCM（`AES/GCM/NoPadding`），密钥 256 位，IV 随机 12 字节，认证标签 128 位。每次加密都生成新的随机 IV，相同明文两次保存得到不同密文。
- 加密字段：`password`、`token`、`apiKey`。
- 空值规则：`null`、空字符串和只含空白字符的值都视为没有值，不加密，数据库列存 `NULL`，加载后对应字段为 `null`。
- 存储格式：`enc:v1:<Base64(iv || ciphertext || tag)>`，其中 `iv` 为 12 字节，`ciphertext` 包含 16 字节 GCM 认证标签。
- 非敏感字段：`headers` 以 Jackson 序列化为 JSON 字符串存入 `headers_json`，保持插入顺序，不加密；`name`、`url`、`username`、`auth_type` 以明文保存。
- 密钥文件：`dataDir/secret.key`，首次需要加密时生成 32 字节 `SecureRandom` 随机密钥并写入（`CREATE_NEW`，并发时若已存在则读取已有文件）。文件长度不是 32 字节时抛出 `StoreException`。
- 在支持 POSIX 文件属性的文件系统上尽力把 `secret.key` 权限设为 `rw-------`（仅所有者可读写）；Windows 默认文件系统不支持 POSIX 权限，此时跳过，不改变文件访问控制列表。

加载与解密时的失败处理（均抛出 `StoreException`）：

| 情况 | 处理 |
| --- | --- |
| 库中有非空密文但 `secret.key` 不存在 | 报错，提示密钥文件不存在 |
| 密钥文件长度不是 32 字节 | 报错，提示密钥文件损坏 |
| 密文不以 `enc:v1:` 开头 | 报错，提示格式错误 |
| 前缀后的内容不是合法 Base64 | 报错，提示 Base64 编码非法 |
| 解码后字节数小于 12 + 16 | 报错，提示数据长度不足 |
| 使用错误密钥或密文被篡改，GCM 认证失败 | 报错，提示解密失败 |
| `headers_json` 不是合法的 JSON 对象 | 报错，提示自定义请求头 JSON 已损坏 |
| `auth_type` 不是合法的枚举名称 | 报错，提示认证方式无效 |

异常消息只描述失败类型，不包含明文、完整密文或密钥。测试中对密码被篡改的场景验证了消息不包含原始明文和完整密文。

### 7.5 安全边界

- 密钥文件 `secret.key` 与数据库文件 `elastic-panel.mv.db` 位于同一个数据目录。能读取该目录的人可以取得密钥并解密敏感字段。本方案的作用是避免密码、token、apiKey 以明文直接写入数据库文件，并不是强隔离或访问控制机制。
- `headers`、`username`、`name`、`url` 不加密。不要把本应保密的凭证放进自定义请求头（例如 `Authorization`），它会被明文保存。
- 数据库连接使用固定的本地用户 `sa` 和空密码，没有额外的数据库账号保护；数据库文件的访问安全依赖操作系统的文件权限和用户目录权限。
- 加密提供了机密性和完整性（GCM 认证标签），但没有提供密钥轮换、密钥派生或备份恢复机制；不要用一个 `secret.key` 去解密由另一个目录中的密钥加密的数据。
- 删除数据源列表中的所有记录不会删除 `secret.key`；如需彻底清除残留密钥，需要人工删除该文件。

## 8. 实现补充与偏差说明

以下内容是对需求约定的补充或实现上的差异，界面层与调用方需要知悉：

1. `JsonUtil` 额外提供 `mapper()`，每次调用返回新的 Jackson 3 `JsonMapper`，因为 Jackson 3 移除了 `ObjectMapper.copy()`。
2. `JsonUtil.pretty` 固定使用 LF 换行、两个空格缩进，不随平台换成 CRLF；受 Jackson 3 默认缩进格式器影响，数组元素逐个换行并缩进（Jackson 2 默认把短数组输出在同一行）。
3. `JsonUtil.parse` 启用 `FAIL_ON_TRAILING_TOKENS`，同样拒绝 `{}{}`、`{"a":1} trailing` 等带尾随内容的文本。
4. `EsClient` 单次请求超时采用 `timeoutSeconds * 2`（默认 30 秒），而非 `connectTimeout + 30` 秒；连接超时为 `timeoutSeconds` 秒。
5. `testConnection` 对 2xx 但响应体不是 JSON 对象的情况返回 `success=false`，并保留 HTTP 状态码 200 等原值，避免把非 Elasticsearch 的 2xx 页面误判为连接成功。
6. 自定义请求头的同名覆盖基于不区分大小写的比较，并保证同一请求只发出一个值；重复名称（例如同时有 `X-Trace-Id` 和 `x-trace-id`）以自定义 Map 中的最后一个为准，`headers` 的 `LinkedHashMap` 插入顺序会保留。
7. JDK `HttpClient` 拒绝包含非 ASCII 字符或换行的请求头值。本模块不对自定义请求头做额外编码，调用方应使用合法的 HTTP 头值；失败时会按 5.2 节所述转为失败结果或 `EsClientException`。
8. `DataSourceConfig.setAuthType(null)` 归一化为 `AuthType.NONE`；`setHeaders(null)` 归一化为空 `LinkedHashMap`；存储层把敏感字段的 `null`、空串和纯空白字符统一保存为 `NULL`，读取为 `null`；非敏感字段保持原值。
9. `DataSourceStore` 按需求采用 H2 文件数据库存储；相比原始约定的 `datasources.json`，新增了 `sort_order`、`updated_at` 列以及 `enc:v1:` 密文列的存储方式；对外方法签名不变。
10. `EsClient.formatBytes(long)` 为公开静态方法，内部委托 `ByteSizes.format(long)`；`EsClient` 的三个常量、`JsonUtil.mapper()`、`SearchFilter(String)` 便捷构造器、`SearchRequest` 的两个便捷构造器，以及 `AuthType.getLabel()`、`FilterOperator.getLabel()`、`QueryEndpoint.getLabel()` 均为公开 API 的一部分。`AppVersion.VERSION` 与 `AppVersion.USER_AGENT` 由 `version.properties` 提供，版本号只在 `pom.xml` 中维护。
11. `DataSourceStore.load()` 在数据库文件不存在时返回 `List.of()`（不可变空列表）；存在数据时返回新建的 `ArrayList`。调用方不应依赖返回列表的可变性。
12. `QueryEndpoint.VALIDATE_QUERY.getLabel()` 为 `校验查询`，不包含路径文本；其余端点的标签中包含路径，例如 `搜索 _search`、`计数 _count`、`映射 _mapping`。

## 9. 测试

### 9.1 测试文件

测试位于 `src/test/java/com/elasticpanel/core/`：

| 文件 | 说明 |
| --- | --- |
| `StubEsServer.java` | 测试辅助类，用 JDK `com.sun.net.httpserver.HttpServer` 在 127.0.0.1 随机端口模拟 Elasticsearch，记录请求方法、URI、请求头与请求体 |
| `TlsStubServer.java` | 测试辅助类，用 JDK 自带 `keytool` 为 CN=localhost 即时生成自签证书并启动 `HttpsServer`，验证自签证书场景 |
| `EsUrlsTest.java` | 基地址规范化、索引编码、各端点 URL、`_cat/indices` URL |
| `JsonUtilTest.java` | `parse`、`parseObject`、`pretty`、`compact`、`isValidJson` 以及非法 JSON、中文不转义、LF 换行 |
| `ModelTest.java` | 枚举标签、记录校验与防御拷贝、`DataSourceConfig.copy()` 与 Jackson 3 序列化/反序列化 |
| `SearchQueryBuilderTest.java` | `match_all`、关键词、各 `FilterOperator`、分页、中文不转义、含点号字段名 |
| `EsClientTest.java` | 连接测试成功/失败、各认证头与自定义头、`listIndices` 解析与大小格式化、`search` 解析（`hits.total` 对象与数字、缺失 `_source`、错误响应）、`executeQuery` 的 200/400/500、非法请求体、空白请求体、网络错误、超时、并发、UTF-8 字节计数、`ignoreTls` 为 true/false 时的 HTTPS 自签证书行为 |
| `DataSourceStoreTest.java` | H2 文件库 roundtrip、顺序保持、覆盖语义、事务回滚、加密落盘（读取 `.mv.db` 字节确认不含明文）、空值规则、headers、损坏密文/密钥/数据库/请求头报错、默认目录与系统属性 |

### 9.2 运行命令

在项目根目录 `E:\vibe-coding\elastic-panel` 的 PowerShell 中执行：

```powershell
$env:JAVA_HOME='E:\vibe-coding\elastic-panel\.tools\jdk\jdk-27.0.1.1+4'
$env:Path="$env:JAVA_HOME\bin;$env:Path"
& 'E:\vibe-coding\elastic-panel\.tools\apache-maven-3.9.16\bin\mvn.cmd' -B -ntp -Dtest='com.elasticpanel.core.**' test
```

测试只访问本机回环地址上的临时 `HttpServer` / `HttpsServer`，以及 `@TempDir` 临时目录中的 H2 文件数据库，不依赖真实网络或真实 Elasticsearch。

### 9.3 测试结果

最近一次运行（2026-12-30）结果：

```text
Tests run: 164, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
```

分类统计：

| 测试类 | 测试数 | 失败 | 错误 | 跳过 |
| --- | --- | --- | --- | --- |
| `DataSourceStoreTest` | 23 | 0 | 0 | 0 |
| `EsClientTest` | 46 | 0 | 0 | 0 |
| `EsUrlsTest` | 23 | 0 | 0 | 0 |
| `JsonUtilTest` | 14 | 0 | 0 | 0 |
| `ModelTest` | 16 | 0 | 0 | 0 |
| `SearchQueryBuilderTest` | 25 | 0 | 0 | 0 |
| `QueryHistoryStoreTest` | 7 | 0 | 0 | 0 |
| `UpdateCheckerTest` | 10 | 0 | 0 | 0 |
| 合计 | 164 | 0 | 0 | 0 |

`ignoreTls` 的测试使用自签证书的本地 HTTPS 模拟服务：`ignoreTls=true` 访问 127.0.0.1（证书主体为 CN=localhost，证书链不受信任且主机名不匹配）时连接与查询成功；`ignoreTls=false` 时连接测试返回失败、`executeQuery` 抛出 `EsClientException`。因此 `ignoreTls` 行为已在 JDK 27 下实际验证，并非仅检查“不抛异常”。

### 9.4 未验证事项

- 已与测试机 Elasticsearch 7.5.1 完成只读联调；其他版本、认证集群、HTTPS 自签证书和代理路径尚未在真实集群上验证。
- 未覆盖 Elasticsearch 的压缩响应、认证失败后的特定响应体格式差异、ES 7 与 ES 8 除 `hits.total` 形式之外的其他版本差异。
- 未测试在 Windows 之外文件系统上的 `secret.key` 权限收紧；Windows 上依赖 JVM 默认文件权限。
- 未测试多个进程同时写入同一个 H2 数据库目录，以及写入过程中进程崩溃后的恢复行为；并发测试只覆盖多个线程同时 `load`，事务回滚只覆盖插入阶段失败。
- 未测试极大响应体、流式响应或响应截断；`HttpClient` 使用字符串形式读取完整响应体，超大响应会占用相应内存。
- 未测试数据库在同一目录被外部工具直接修改表结构后的兼容性。
