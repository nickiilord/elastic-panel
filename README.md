# elastic-panel

基于 JDK 27 与 JavaFX 27 的 Elasticsearch 桌面客户端，使用 Maven 构建。项目聚焦三件事：管理数据源、逐条浏览索引文档、在独立控制台里编写查询 JSON 并查看响应。

## 功能

- **数据源管理**：新增、编辑、删除数据源，支持无认证、Basic 认证（基础认证）、Bearer Token、API Key、自定义请求头、连接超时和忽略 TLS 证书校验；可以测试连接并查看集群名称与版本。
- **索引浏览**：选择数据源后加载索引列表，支持按索引名搜索；点击索引进入数据浏览。
- **逐行 JSON 表格**：每条 Elasticsearch 文档占一行，行内显示 `_source` 的单行 JSON；点击行首箭头展开格式化 JSON 详情，支持语法着色。
- **一键复制**：每行提供“复制 JSON”按钮，展开区提供“复制格式化 JSON”按钮，复制结果写入系统剪贴板并给出提示。
- **筛选工具**：支持全字段关键词搜索，以及字段条件（等于 term、包含 match、前缀 prefix、通配符 wildcard、存在 exists）；条件以标签展示，可单独移除或一键清除。
- **分页**：支持每页 20、50、100 条，上一页、下一页和页码切换；超过 10,000 条时提示最多浏览前 10,000 条。
- **查询控制台**：用户只编写查询 JSON；URL 由选定的数据源、索引和端点自动拼接，只读展示，不允许手动输入。支持 `_search`、`_count`、`_mapping`、`_settings`、`_stats`、`_validate/query`、`_analyze`、`_field_caps` 八个只读端点。
- **查询辅助**：内置 match_all、全文检索、范围查询、聚合统计模板；支持 JSON 格式化、Ctrl/⌘ + Enter 发送、JSON 语法校验、响应格式化/纯文本/原始视图切换和复制响应；编辑器右上角实时显示当前行数与 JSON 校验状态，GET 端点显示“GET 端点 · 无需请求体”。
- **查询历史与收藏**：每次查询完成后自动记录最近 50 条历史，支持按关键词过滤、一键回填、命名收藏、重命名、删除单条和清空历史；历史与收藏保存在本地 H2 数据库。
- **索引浏览增强**：支持按字段升序/降序排序、最近 15 分钟/1 小时/24 小时/7 天时间范围快捷筛选（自动识别 Mapping 中的 `date` 字段并优先预选 `@timestamp`），以及“文档 / Mapping”切换直接查看已拉取的 Mapping JSON；支持导出当前页文档为 UTF-8 JSON 文件。
- **页内查找与导出**：查询响应区支持 Ctrl+F 查找条，不区分大小写，Enter / Shift+Enter 连续跳转并显示“第 n / m 处”，Esc 关闭；索引当前页文档与查询响应均可导出为 UTF-8 JSON 文件。
- **全局体验**：侧边栏可折叠；索引浏览与查询控制台使用可拖拽 `SplitPane`；支持 `Ctrl+1/2/3` 切换页面、`Ctrl+K` 聚焦当前页搜索或输入区；侧边栏版本号打开“关于”弹窗，展示版本、运行环境与隐私承诺。默认零外网请求，仅在主动连接集群或手动检查更新时发起网络通信；检查更新仅在用户主动点击时请求 Release 元数据，不自动下载或静默安装。
- **本地存储**：数据源配置保存在嵌入式 H2 数据库；密码、Token、API Key 使用 AES-256-GCM 加密后写入数据库。
- **界面字体与动画**：随应用打包 HarmonyOS Sans SC 字体，接近苹方的现代中文无衬线观感；页面切换、展开 JSON、响应出现、对话框和提示带有轻量过渡动画。

## 界面预览

### HTML 高保真原型

原型位于 [prototype/index.html](prototype/index.html)，可以直接用浏览器打开，所有示例数据内置，不发起网络请求。原型支持 `?page=datasources|indices|query`、`?expand=1`、`?filter=1`、`?sent=1`、`?dialog=1` 等参数，便于直接查看不同状态。

| 数据源管理 | 索引浏览（展开 JSON） | 查询控制台 |
| --- | --- | --- |
| ![数据源管理原型](docs/screenshots/prototype-datasources.png) | ![索引浏览原型](docs/screenshots/prototype-indices.png) | ![查询控制台原型](docs/screenshots/prototype-query.png) |

更多原型截图：[新建数据源弹窗](docs/screenshots/prototype-dialog.png)、[关键词筛选](docs/screenshots/prototype-filter.png)。

## 技术栈

| 组件 | 版本 | 说明 |
| --- | --- | --- |
| JDK | Temurin 27.0.1.1+4 | 项目内 `.tools/jdk/jdk-27.0.1.1+4` |
| JavaFX | OpenJFX 27.0.1.1 | `org.openjfx:javafx-controls`，传递 `javafx-graphics`、`javafx-base` |
| 构建 | Apache Maven 3.9.16 | 项目内 `.tools/apache-maven-3.9.16` |
| JSON | Jackson 3.3.1 | `tools.jackson.core:jackson-databind` |
| 嵌入式数据库 | H2 2.6.260 | 保存数据源配置 |
| 测试 | JUnit 6.1.3 | 核心后端单元测试 |
| HTTP | JDK `java.net.http.HttpClient` | 直接调用 Elasticsearch REST 接口，不绑定官方客户端版本 |

JavaFX 27 要求 JDK 25 或更高，推荐 JDK 27。本机默认的 JDK 21 不满足要求，因此项目把 JDK 27 与 Maven 3.9.16 放在 `.tools/` 下，仅用于本项目，不修改系统环境变量。`.tools/` 已加入 `.gitignore`。

### 界面字体

界面优先使用随应用打包的 **HarmonyOS Sans SC**（Regular、Medium、Semibold、Bold 四个字重），文件位于 `src/main/resources/com/elasticpanel/ui/fonts/`，由 `UiNodes.loadFonts()` 在启动时加载。它的字形风格接近苹方，比 Windows 默认的微软雅黑更现代、更克制，并且可以随应用分发。字体许可文本见同目录的 `LICENSE_Fonts.txt`；HarmonyOS Sans 许可允许在软件中嵌入、打包和再分发未修改的字体副本。

如果字体加载失败，CSS 会回退到 `MiSans`、`Noto Sans SC`、`Microsoft YaHei UI`、`Microsoft YaHei`。代码、JSON 和 URL 区域继续使用 `Cascadia Code`、`JetBrains Mono`、`Consolas` 等宽字体。

### 交互与动画

JavaFX 界面在以下位置使用 140–180ms 的轻量动画，统一由 `Animations` 提供：

- 页面切换：`Animations.animatePage`，内容轻微上移并淡入。
- 展开 JSON：`Animations.animateReveal`，详情从上方轻微滑入并淡入。
- 查询响应、加载遮罩、占位状态：`Animations.animateFade`，淡入显示。
- 新建/编辑数据源对话框与确认提示：`Animations.animateDialog`，轻微放大并淡入。
- Toast 提示：滑入、停留、淡出。

HTML 原型使用 CSS `transition` 与 `@keyframes` 实现按钮、卡片、弹窗、展开详情和页面切换动画，并在 `prefers-reduced-motion` 下自动关闭动画。

### 界面与交互优化

- **侧边栏可折叠**：左侧导航栏顶部提供收起/展开按钮，收起后宽度约 64px，只保留图标，为索引浏览和查询控制台释放横向空间。
- **可拖拽分栏**：索引浏览页的“索引列表 | 文档表”和查询控制台的“请求区 | 响应区”使用 `SplitPane`，可以拖动中间分隔条调整左右宽度。
- **索引浏览页**：页面标题与数据源选择器合并为紧凑顶部栏；筛选卡片内集成全文搜索、字段条件、字段排序与时间范围快捷筛选，自动识别 Mapping 中的 `date` 字段；分页条移到表格底部；展开某一行时只切换当前行的详情节点，不再重建整张表；双击行空白区域也可以展开/收起；详情区提供“纯文本”切换；提供“文档 / Mapping”Tab 与当前页 JSON 导出。
- **查询控制台**：数据源、索引、端点改为等宽三列；左右代码区统一为深色高对比风格；行号右对齐并带 1px 分隔线，随编辑器滚动同步；模板栏移除重复的“清空”按钮，`match_all` 下划线正常显示；切换到 `_mapping`、`_settings`、`_stats`、`_field_caps` 等 GET 端点时自动禁用 JSON 编辑器并显示“GET 端点 · 无需请求体”；响应区提供“格式化 / 纯文本 / 原始”三个标签页，支持 Ctrl+F 不区分大小写查找、进度显示和 JSON 导出；顶部提供“收藏当前”与“历史 / 收藏”入口。
- **数据源页**：顶部统计改为轻量胶囊，冷启动仅显示“数据源”，至少存在一条已测试状态后才显示“在线 / 离线”；增加数据源搜索框；卡片操作区统一右对齐，并增加直达“查询控制台”的入口；点击卡片空白区域可以切换当前选中的数据源。
- **数据源弹窗**：自定义请求头、TLS 校验和超时收纳到默认折叠的“高级选项”中；密码、Token、API Key 输入框增加显示/隐藏切换按钮；错误提示和测试结果样式统一由 CSS 管理。
- **JSON 格式化**：`JsonUtil.pretty` 输出标准的 `"key": value` 形式，冒号前不再保留空格。
- **快捷键**：`Ctrl+1` 数据源、`Ctrl+2` 索引浏览、`Ctrl+3` 查询控制台、`Ctrl+K` 聚焦当前页面的搜索框或主要输入区。
- **Toast**：新提示会替换旧提示，避免连续操作时重叠；首次弹出时重新计算居中位置。

### 分辨率与缩放

应用没有按 768p、1080p、1440p、2.5K、4K 等固定分辨率档位渲染，而是使用 JavaFX 的逻辑像素和系统 DPI 缩放，并配合自适应布局：

- 初始窗口大小根据当前屏幕可用区域计算：宽度取 `min(1600, max(1100, 屏幕可用宽度 × 0.8))`，高度取 `min(1000, max(600, 屏幕可用高度 × 0.8))`。
- 最小窗口尺寸为 1100×600；在 1366×768 等较低分辨率屏幕上，窗口会缩小到屏幕可用区域内。
- 数据源页面本身使用滚动容器；索引浏览页和查询控制台使用紧凑头部与可伸缩内容区，通过 `SplitPane` 分配剩余空间，避免标题、筛选区、编辑器或响应区被截断。
- 索引表格和查询响应区仍保留各自的内部滚动条；切换索引或重新查询时，表格会回到顶部。
- 在 4K 屏幕且系统缩放为 200% 时，JavaFX 看到的逻辑分辨率接近 1920×1080，界面会按逻辑像素正常显示；在 4K 且缩放为 100% 时，初始窗口会放大到 1600×1000，避免界面显得过小。

## 快速开始

在 Windows 上，项目根目录提供三个脚本：

```bat
run.cmd     :: 启动应用（mvn javafx:run）
build.cmd   :: 清理、编译、运行测试并打包（mvn clean package）
test.cmd    :: 只运行测试（mvn test）
```

如果 `.tools/` 不存在，先执行：

```powershell
powershell -ExecutionPolicy Bypass -File scripts\setup-tools.ps1
```

想直接看带示例数据的完整界面，可以先执行 `build.cmd`，然后运行：

```powershell
powershell -ExecutionPolicy Bypass -File scripts\run-demo.ps1
```

该脚本会启动本地模拟 Elasticsearch（`127.0.0.1:9200`）、把演示数据源写入 `.demo-data`，再打开应用；退出应用后会停止它自己启动的模拟服务。它只用于演示，不连接真实集群。

也可以手动执行 Maven：

```powershell
$env:JAVA_HOME = 'E:\vibe-coding\elastic-panel\.tools\jdk\jdk-27.0.1.1+4'
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
& 'E:\vibe-coding\elastic-panel\.tools\apache-maven-3.9.16\bin\mvn.cmd' -B -ntp javafx:run
```

运行测试：

```powershell
& 'E:\vibe-coding\elastic-panel\.tools\apache-maven-3.9.16\bin\mvn.cmd' -B -ntp test
```

打包：

```powershell
& 'E:\vibe-coding\elastic-panel\.tools\apache-maven-3.9.16\bin\mvn.cmd' -B -ntp clean package
```

打包产物在 `target/` 下：`elastic-panel-0.2.0.jar` 与 `target/lib/` 运行时依赖。当前版本仍可用 `mvn javafx:run` 启动；Windows `app-image` 已在本机验证，其他平台的安装包由 GitHub Actions 在对应系统上构建。

## 打包与发布

项目使用 JDK 27 自带的 `jpackage` 生成自带运行时的原生应用镜像和安装包。`jpackage` 不能交叉编译，因此每个平台都必须在对应系统上构建。

### 本地打包

Windows（需要 WiX Toolset v3.14 或 v4/v5）：

```powershell
powershell -ExecutionPolicy Bypass -File scripts\package-windows.ps1
```

macOS（需要 Xcode Command Line Tools）：

```bash
bash scripts/package-macos.sh
```

Linux（生成 deb 需要 `fakeroot`，生成 rpm 需要 `rpm-build` / `rpmbuild`）：

```bash
bash scripts/package-linux.sh
```

输出位于 `dist/`：

- Windows：`elastic-panel/` 便携版（zip-6）、`elastic-panel-0.2.0.exe`、`elastic-panel-0.2.0.msi`。
- macOS：`elastic-panel.app` 便携版（zip-6）、`elastic-panel-0.2.0-macos-arm64.dmg`、`elastic-panel-0.2.0-macos-x64.dmg`。
- Linux：`elastic-panel/` 便携版（zip-6）、`elastic-panel_0.2.0_amd64.deb`、`elastic-panel-0.2.0-1.x86_64.rpm`。

打包脚本会先执行 `mvn clean package`，再把主 jar 和非 JavaFX 依赖复制到 `target/package-input`，JavaFX 模块通过 `--module-path target/lib` 和 `--add-modules` 链接进运行时。当前使用最小模块集；便携版 app-image 通过 jlink 的 `--compress zip-6` 压缩运行时，EXE/MSI/DMG/DEB/RPM 安装包不预压缩运行时，避免安装包二次压缩效率下降：

```text
javafx.controls,java.sql,java.net.http
```

### GitHub Actions

[package.yml](.github/workflows/package.yml) 会在以下原生 runner 上构建并上传安装包：

- `windows-latest`：Windows x64 的 app-image、EXE、MSI。
- `macos-15`：macOS arm64 的 DMG。
- `macos-15-intel`：macOS x64 的 DMG。
- `ubuntu-latest`：Linux x64 的 DEB、RPM。

工作流在推送到 `master`、推送 `v*` 标签或手动触发时运行，产物通过 Actions 的 Artifacts 下载。推送 `v*` 标签时，`release` 任务还会把四个平台的安装包汇总并创建 GitHub Release，同时把 Windows 便携版目录压缩为 `elastic-panel-<version>-windows-portable.zip`。

默认生成的是未签名安装包。配置以下 Secrets 后会自动签名：

- Windows：`WINDOWS_CERTIFICATE`（Base64 编码的 PFX）、`WINDOWS_CERTIFICATE_PASSWORD`。
- macOS：`MACOS_CERTIFICATE`（Base64 编码的 p12）、`MACOS_CERTIFICATE_PASSWORD`、`MACOS_SIGN_IDENTITY`。
- macOS 公证：`MACOS_NOTARY_APPLE_ID`、`MACOS_NOTARY_PASSWORD`、`MACOS_NOTARY_TEAM_ID`。

未配置 macOS 签名和公证时，生成的 DMG 会被 Gatekeeper 拦截，只适合内部测试。Windows 未签名安装包可能触发 SmartScreen 提示。

## 使用说明

### 1. 添加数据源

打开应用后进入“数据源”页面，点击“新建数据源”，填写名称和地址（例如 `http://localhost:9200`），选择认证方式并填写对应凭据。可以点击“测试连接”验证地址与认证信息，再保存。

认证方式：

- 无认证：不发送 `Authorization` 请求头。
- Basic 认证（基础认证）：发送 `Authorization: Basic Base64(username:password)`。
- Bearer Token：发送 `Authorization: Bearer <token>`。
- API Key：填写 `id:key` 时自动进行 Base64 编码；也可以直接填写已编码的 API Key，此时发送 `Authorization: ApiKey <apiKey>`。

“忽略 TLS 证书校验”只建议用于自签名证书的测试环境。开启后会跳过证书与主机名校验，不适合生产环境。

### 2. 浏览索引与文档

进入“索引浏览”，在顶部选择数据源，左侧会列出索引及其健康状态、文档数和存储大小。点击索引后，右侧按行展示文档：

- 每行显示 `_id` 和 `_source` 的单行 JSON。
- 点击行首箭头展开格式化 JSON；可以同时展开多条。
- 点击“复制 JSON”复制该条 `_source` 的紧凑 JSON；展开区可以复制格式化 JSON。
- 在筛选栏输入关键词并回车，或填写字段、操作符和值后点击“添加条件”。条件会以标签展示，可单独移除或点击“清除筛选”。
- 字段下拉来自索引 mapping；也可以直接输入字段名，例如 `level`、`status_code`、`@timestamp`。
- 分页支持每页 20、50、100 条。Elasticsearch 默认 `index.max_result_window` 为 10,000，界面会提示最多浏览前 10,000 条。

### 3. 查询控制台

进入“查询控制台”，依次选择数据源、索引和端点。URL 预览条会显示自动拼接出的完整地址，例如：

```text
POST http://localhost:9200/logs-app-2026.12.28/_search
```

URL 不可手动编辑，也不能在界面里输入任意路径或查询参数。请求方法由端点决定：`_search`、`_count`、`_validate/query`、`_analyze` 使用 POST；`_mapping`、`_settings`、`_stats`、`_field_caps` 使用 GET。

在 JSON 编辑器中编写查询体，例如：

```json
{
  "query": {
    "bool": {
      "must": [
        {
          "simple_query_string": {
            "query": "error timeout",
            "fields": ["*"],
            "default_operator": "and",
            "lenient": true
          }
        }
      ],
      "filter": [
        { "term": { "level": { "value": "error" } } }
      ]
    }
  },
  "from": 0,
  "size": 20,
  "track_total_hits": true
}
```

点击“发送请求”或按 Ctrl/⌘ + Enter。右侧显示状态码、耗时、响应大小和命中数，可在“格式化”“纯文本”和“原始”视图之间切换，也可以复制响应。

## 数据存储与安全

- 数据目录默认为 `%USERPROFILE%\.elastic-panel`，可以通过 JVM 系统属性 `-Delasticpanel.dataDir=<目录>` 覆盖。
- 数据源配置保存在 H2 文件数据库 `elastic-panel.mv.db` 的 `datasources` 表中。
- 密码、Token、API Key 使用 AES-256-GCM 加密后存入 `password_enc`、`token_enc`、`api_key_enc` 列；密钥保存在数据目录的 `secret.key` 文件中。
- 密钥与密文位于同一数据目录，这种方案只能避免敏感字段以明文直接出现在数据库文件中，不能替代操作系统凭据管理器或硬件密钥库。请限制数据目录的访问权限，不要把 `secret.key` 与数据库文件一起提交到版本库或发送给他人。
- 自定义请求头、用户名和 URL 不加密保存。
- 查询控制台只提供只读端点，不提供写入、删除索引或执行脚本的入口。

## 开发与测试

### 模拟 Elasticsearch 服务

仓库提供 [scripts/mock_es.py](scripts/mock_es.py)，用于本地开发和界面验证。它模拟了根信息、`_cat/indices`、`_search`、`_count`、`_mapping`、`_settings`、`_stats`、`_validate/query`、`_analyze`、`_field_caps` 等只读接口，以及常见的查询 DSL 子集。

```powershell
python scripts\mock_es.py --port 9200
```

模拟服务内置 6 个索引，其中 `logs-app-2026.12.28` 有 24 条日志文档，便于验证筛选、展开和分页。

### 写入演示数据源

```powershell
$env:JAVA_HOME = 'E:\vibe-coding\elastic-panel\.tools\jdk\jdk-27.0.1.1+4'
& "$env:JAVA_HOME\bin\java.exe" -Delasticpanel.dataDir='E:\vibe-coding\elastic-panel\.demo-data' `
  -cp 'target\classes;target\lib\*' scripts\SeedDemoData.java
```

然后使用相同的数据目录启动应用（需要把 JavaFX 模块放到 module path，其余依赖放到 classpath）。也可以直接在应用界面里新建一个指向 `http://127.0.0.1:9200` 的数据源。

### 单元测试

核心后端测试使用 JDK 自带的 `com.sun.net.httpserver.HttpServer` 模拟 Elasticsearch，不依赖真实集群。测试覆盖 URL 拼接、查询 DSL 构造、JSON 工具、HTTP 客户端、数据源存储加密、查询历史与收藏、更新检查与 H2 持久化。当前共 164 个测试，全部通过（`Tests run: 164, Failures: 0, Errors: 0, Skipped: 0`）。

### 真实 Elasticsearch 联调

2026-12-28 使用测试机 `http://10.30.110.148:9200`（无认证，Elasticsearch 7.5.1）完成了只读联调，重点验证索引 `dili-business-logger`（26,940 条文档，8.9 MB）：

- 数据源测试连接成功，界面显示 `Elasticsearch 7.5.1 · elasticsearch`。
- 索引列表加载出 4 个索引，文档数、健康状态和存储大小显示正常。
- 打开 `dili-business-logger` 后按行展示文档，展开第一条文档可以看到格式化 JSON 和中文内容。
- 字段筛选 `operationType` 等于 `edit` 返回 4,414 条；分页切换到第 2 页显示第 21–40 条。
- 查询控制台自动拼接出 `POST http://10.30.110.148:9200/dili-business-logger/_search`；`match_all` 查询返回 200 OK，默认 `hits.total` 为 `gte` 时界面显示“命中 ≥ 10,000 条”，加上 `track_total_hits: true` 后显示精确的 26,940 条。
- 切换端点到 `_count` 后 URL 自动变为 `.../dili-business-logger/_count`，查询 `operationType=edit` 返回 `count: 4414`，与数据浏览筛选结果一致。

联调只发送了只读请求，没有写入、修改或删除测试机数据。测试机数据源通过 [scripts/SeedRealData.java](scripts/SeedRealData.java) 写入独立数据目录 `.real-data`，不会影响默认数据目录。执行 `build.cmd` 后，可以运行下面的脚本直接使用这个数据源启动应用：

```powershell
powershell -ExecutionPolicy Bypass -File scripts\run-real.ps1
```

## 代码结构与现代 Java 用法

界面代码按职责拆分为四个包，页面视图只负责编排与状态流转，可复用组件和工具各自独立：

- `ui/view`：`DataSourceView`、`IndexView`、`QueryView` 三个页面，以及连接状态模型 `ConnectionState`。
- `ui/dialog`：`DataSourceDialog` 与表单校验结果 `ValidationResult`。
- `ui/component`：`JsonViewer`、`FilterBar`、`DocumentRow`、`Toast`、`ResponseFindBar` 五个可复用组件。
- `ui/support`：`AppContext`、`Page`、`LatestTask`、`UiNodes`、`Icons`、`Animations`、`Formatters`、`JsonHighlighter`、`JsonExporter`。

重构中使用的现代 Java 语法与工程约定：

- **枚举路由**：页面路由使用 `Page` 枚举，标题、图标名、快捷键和提示文案都挂在枚举上；`App` 对 `Page` 使用穷尽 `switch`，不写兜底分支。
- **强类型下拉框**：筛选操作符使用 `ComboBox<FilterOperator>`，查询端点使用 `ComboBox<QueryEndpoint>`，通过 `UiNodes.configureEnumCombo` 复用枚举自身的标签，不再维护下标映射。
- **sealed interface 与 record**：`ConnectionState` 建模未测试、测试中、在线、离线四种连接状态；`ValidationResult` 建模表单校验成功与失败；`DataSourceDialog` 用私有 `FormSnapshot` record 比较表单内容，替代拼接分隔符字符串。
- **switch 模式匹配与 Record Patterns**：渲染连接状态、处理校验结果时直接解构 record 字段，例如 `case Online(var version, var cluster, var durationMs)`。
- **未命名变量 `_`**：事件处理器、监听器、确实需要忽略的异常变量统一使用 `_`，减少无意义的参数名。
- **异步任务封装**：`LatestTask` 统一处理虚拟线程执行、`Platform.runLater` 回调、过期结果丢弃和 `CompletionException` 解包，替代各视图手写的代际计数模板。
- **统一资源生命周期**：`AppContext` 持有唯一的 `EsClient` 和虚拟线程执行器，`DataSourceDialog` 通过注入的客户端测试连接，应用退出时在 `App.stop()` 中统一关闭执行器。
- **版本号单一来源**：`pom.xml` 中的 `project.version` 通过 Maven resource filtering 写入 `version.properties`，`AppVersion` 读取后供主窗口和 `EsClient.USER_AGENT` 共用。
- **CSS 设计变量**：`app.css` 的 `.root` 定义 `-ep-*` looked-up colors，界面颜色统一引用这些变量；Java 代码中不再保留内联 `setStyle(...)`。
- **标准库现代用法**：合理使用 `var`、`List.copyOf`、`Stream.toList()`、`try-with-resources`、文本块和方法引用；`ByteSizes` 统一字节格式化，`Formatters` 统一界面文本与数值格式化。

## 项目结构

```text
elastic-panel/
├─ pom.xml                         Maven 构建配置
├─ run.cmd / build.cmd / test.cmd  常用脚本
├─ .github/workflows/package.yml   GitHub Actions 多平台打包
├─ packaging/                      平台图标与 macOS entitlements
├─ prototype/                      HTML 高保真原型（单文件 index.html）
├─ docs/                           调研文档、原型说明、核心 API 说明、原型截图
├─ scripts/                        工具下载、模拟 ES、演示数据、各平台打包脚本
├─ src/main/java/com/elasticpanel/
│  ├─ App.java / Launcher.java     应用入口与主窗口
│  ├─ AppVersion.java              从 version.properties 读取版本号
│  ├─ core/
│  │  ├─ model/                    数据源、搜索、查询历史与收藏模型
│  │  ├─ http/                     EsClient、EsUrls
│  │  ├─ json/                     JsonUtil
│  │  ├─ query/                    SearchQueryBuilder
│  │  ├─ store/                    DataSourceStore、QueryHistoryStore
│  │  ├─ update/                   UpdateChecker
│  │  └─ util/ByteSizes.java       字节数格式化
│  └─ ui/
│     ├─ view/                     DataSourceView、IndexView、QueryView、ConnectionState
│     ├─ dialog/                   DataSourceDialog、QueryLibraryDialog、AboutDialog、ValidationResult
│     ├─ component/                JsonViewer、FilterBar、DocumentRow、Toast、ResponseFindBar
│     └─ support/                  AppContext、Page、LatestTask、UiNodes、Icons、Animations、Formatters、JsonHighlighter、JsonExporter
├─ src/main/resources/             样式表、version.properties 与 HarmonyOS Sans SC 字体
└─ src/test/java/                  单元测试
```

## 文档

- [JavaFX 调研](docs/JavaFX调研.md)：OpenJFX 与 FXGL 选型、版本矩阵、可用 Maven 包、构建与运行要点。
- [核心 API](docs/核心API.md)：核心后端类与方法说明。
- [原型设计说明](docs/原型设计说明.md)：HTML 原型的页面结构、交互与设计 token。

## 已知限制

- 查询控制台只提供只读端点，不包含写入、删除、索引管理、ILM、模板向导、集群诊断、SQL 编辑器、AI 助手等功能。
- 数据浏览最多展示前 10,000 条，不支持游标分页或全量导出。
- 数据浏览的筛选条件之间是 AND 关系；关键词使用 `simple_query_string` 搜索全部字段，可能受字段类型和分词方式影响。
- 忽略 TLS 校验会跳过证书与主机名校验，只适合测试环境。
- 当前只验证了 Windows 11 x64 上的运行；其他平台需要替换对应的 JavaFX 分类器依赖。
- 真实 Elasticsearch 只验证了测试机的 7.5.1 版本；其他版本、认证集群、HTTPS 自签证书和代理路径尚未在真实集群上验证。
- 当前版本仍以 Maven 的 `javafx:run` 作为开发启动方式；安装包通过 `scripts/` 和 GitHub Actions 构建，macOS 与 Windows 的正式分发需要配置签名证书。
- JavaFX 动画目前没有独立的“减少动态效果”开关；HTML 原型在 `prefers-reduced-motion` 下会自动关闭动画。
- 界面字体随应用打包，但 HTML 原型通过相对路径引用字体文件；如果浏览器限制本地字体加载，会回退到系统已安装的 HarmonyOS Sans SC 或 Noto Sans SC、微软雅黑。

## 参考

- [es-client](https://github.com/q2316367743/es-client)：仅借鉴交互思路，不复制其代码或图片素材。
- [OpenJFX 27 Release Notes](https://docs.oracle.com/en/java/java-components/javafx/27/release-notes/)
- [OpenJFX 文档](https://openjfx.io/openjfx-docs/)
- [Maven 中央库：javafx-controls 27.0.1.1](https://repo1.maven.org/maven2/org/openjfx/javafx-controls/27.0.1.1/)
