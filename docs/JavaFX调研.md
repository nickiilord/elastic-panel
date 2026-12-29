# JavaFX 调研：OpenJFX 27 与 FXGL 的选型、构建与使用要点

- 项目：elastic-panel（Elasticsearch 桌面客户端）
- 调研日期：2026-12-28
- 调研范围：JDK 27、OpenJFX 27.0.1.1、FXGL 25.0.1 的版本与许可信息，当前 `pom.xml` 的构建配置，以及与本项目相关的 JavaFX 技术要点。
- 核验方式：本地只读检查 `pom.xml`、`.tools/`、`target/lib` 和现有源码；对照 Oracle、OpenJFX、Adoptium、Maven 中央库与 FXGL 的公开资料。本次调研没有运行 Maven，也没有修改代码。

## 1. 背景与结论摘要

elastic-panel 要做的是数据源管理、索引数据浏览和独立查询控制台。界面以表格、列表、输入框、下拉框、弹窗和 JSON 文本为主，属于业务型桌面应用，不需要游戏循环、实体组件系统、物理引擎、粒子系统或音频系统。

本项目选择 OpenJFX 27.0.1.1，配合 Temurin JDK 27.0.1.1+4 和项目内的 Apache Maven 3.9.16。理由如下：

1. OpenJFX 是 JavaFX 的开源实现，直接提供本项目需要的窗口、场景、控件、布局、CSS 样式、剪贴板和后台任务接口。业务控件本身就来自 JavaFX，不需要再引入一层游戏框架。
2. FXGL 是建立在 JavaFX 之上的游戏开发框架。它提供实体组件、游戏循环、物理、粒子、动画、音频等能力，适合二维游戏和带大量游戏化交互的场景。它的业务界面控件仍然来自 JavaFX，引入 FXGL 不会替代 JavaFX 的表格、输入框或弹窗。
3. FXGL 25.0.1 的父 POM 把 JavaFX 版本固定为 25.0.1，而本项目使用 OpenJFX 27.0.1.1。两者同时引入会带来 JavaFX 版本统一和依赖冲突处理的问题，收益却很小。
4. 本项目当前只需要 JavaFX 的基础 UI 能力。后续如果确实要做游戏化的动画、粒子或物理效果，可以再单独评估 FXGL，而不是把它作为基础 UI 框架引入。

需要说明的是，FXGL 的 README 也把“带复杂 UI 控件或动画的业务应用”列为可能的使用场景。这说明 FXGL 并非绝对不能用于业务应用；但对 elastic-panel 这种以表单、表格和 JSON 文本为主的客户端，直接使用 OpenJFX 更简单，依赖更少，版本也更接近当前 JDK。

## 2. 版本与兼容性矩阵

| 组件 | 版本 | 要求或绑定关系 | 本机状态 | 结论 |
| --- | --- | --- | --- | --- |
| Temurin JDK | 27.0.1.1+4 | JDK 27 正式版于 2026-09-15 发布；27.0.1.1 是更新版，发布日期为 2026-11-17 | 已放在 `.tools/jdk/jdk-27.0.1.1+4`；`release` 文件显示 `IMPLEMENTOR_VERSION="Temurin-27.0.1.1+4"`、`JAVA_VERSION="27.0.1.1"`、`JAVA_VERSION_DATE="2026-11-17"`；`java -version` 输出 `27.0.1.1`、`Temurin-27.0.1.1+4` | 项目使用 |
| OpenJFX | 27.0.1.1 | 要求 JDK 25 或更高，推荐 JDK 27；使用 `--release 25` 编译；支持 Linux x86_64、Windows x86_64、macOS AArch64 | 当前 `pom.xml` 使用 `javafx.version=27.0.1.1`；`target/lib` 中已有 Windows 分类器 jar | 项目使用 |
| FXGL | 25.0.1 | 父 POM 设置 `maven.compiler.source/target=25`、`jfx.version=25.0.1`、`kotlin.version=2.3.0`、`attach.version=4.0.24`；依赖 JavaFX 25.0.1 | 未在本机下载或运行 | 不采用 |
| 本机默认 JDK | 21.0.10（Microsoft Build） | 低于 JavaFX 27 要求的 JDK 25 | 不满足 JavaFX 27 的运行要求 | 不能用于本项目运行 |
| Apache Maven | 3.9.16 | 在 JDK 27 上运行 | 已放在 `.tools/apache-maven-3.9.16`；`maven-core-3.9.16.jar` 内的 `pom.properties` 显示版本 3.9.16 | 项目使用 |

补充说明：

- Maven 中央库 `org.openjfx:javafx-controls` 的 `maven-metadata.xml` 中，`latest` 和 `release` 都是 `28-ea+12`。这是 early access 版本，不是稳定版。当前稳定版为 27.0.1.1，27.0.1.1 是 27.0.1 的更新版。
- JavaFX 27 的发布说明明确写明：JavaFX 27 使用 `--release 25` 编译，因此需要 JDK 25 或更高版本；如果使用更旧的 JDK 运行，Java 启动器会报错，提示无法读取 `javafx.base` 模块。JDK 27 是推荐运行时。
- FXGL 25.0.1 的字节码目标为 Java 25，JDK 27 可以运行面向 Java 25 的类；但它声明的 JavaFX 依赖是 25.0.1。把 FXGL 25.0.1 与 OpenJFX 27.0.1.1 混用是否稳定，未在本机验证，不应作为当前方案。
- 本机默认 `mvn` 使用 `JAVA_HOME` 指向 JDK 21。运行本项目时必须显式把 `JAVA_HOME` 设置为 `.tools\jdk\jdk-27.0.1.1+4`，并调用项目内的 Maven 3.9.16。

## 3. OpenJFX 与 FXGL 的详细对比

| 对比项 | OpenJFX | FXGL |
| --- | --- | --- |
| 定位 | JavaFX 的开源实现，面向通用桌面图形界面 | JavaFX 之上的游戏开发框架，面向二维游戏和游戏化交互 |
| 核心能力 | 窗口与场景图、控件、布局、CSS、FXML、动画、剪贴板、拖放、媒体与 Web 等模块 | 游戏循环、实体组件、场景管理、输入、物理、粒子、动画、音频、游戏存档等；业务控件仍来自 JavaFX |
| 对本项目的适用性 | 直接覆盖数据源表单、索引列表、数据表格、JSON 文本、弹窗和查询控制台 | 游戏循环、物理和粒子对本项目没有直接用途；引入后仍需使用 JavaFX 控件 |
| 依赖体积与复杂度 | 当前只需要 `javafx-controls` 及其传递依赖 `javafx-graphics`、`javafx-base`；Windows 分类器 jar 合计 9,626,028 字节（约 9.18 MiB） | 依赖 `fxgl-core`、`fxgl-io`、`fxgl-entity`、`fxgl-scene`、`fxgl-gameplay`、Gluon Attach lifecycle、`javafx-fxml`、Jackson 等，父 POM 还引入 Kotlin 标准库；依赖数量明显更多。未在本机统计 FXGL 依赖总大小 |
| 版本节奏 | 跟随 JDK 发布节奏；当前稳定版 27.0.1.1，28-ea+12 为早期访问版 | 版本线包括 11.x、17.x、21.x、25.x；当前最新 25.0.1，绑定 JavaFX 25.0.1，落后于本项目的 JavaFX 27.0.1.1 |
| 许可 | GPLv2+CE（GNU General Public License version 2 with the Classpath Exception） | FXGL 本身为 MIT；底层 JavaFX 仍为 GPLv2+CE |
| 何时考虑 FXGL | 只需要常规业务界面时直接使用 OpenJFX | 需要二维游戏、游戏循环、实体组件、物理、粒子、音频，或确实需要游戏化的动画与交互时，再考虑 FXGL |

结论：本项目选 OpenJFX，不选 FXGL。FXGL 是游戏框架，不是业务 UI 框架；它的业务控件仍来自 JavaFX，而且当前版本绑定的 JavaFX 25.0.1 与本项目使用的 JavaFX 27.0.1.1 不一致。引入 FXGL 会增加依赖数量、Kotlin 运行时和版本统一成本，对本项目的核心功能没有直接帮助。

## 4. 可用 JavaFX 包清单

### 4.1 Maven 坐标与传递依赖

当前 `pom.xml` 只声明一个 JavaFX 依赖：

```xml
<dependency>
    <groupId>org.openjfx</groupId>
    <artifactId>javafx-controls</artifactId>
    <version>27.0.1.1</version>
</dependency>
```

Maven 中央库中的 POM 显示：

- `javafx-controls:27.0.1.1` 依赖自身带 `${javafx.platform}` 分类器的 jar，并依赖 `javafx-graphics:27.0.1.1`。
- `javafx-graphics:27.0.1.1` 依赖自身带 `${javafx.platform}` 分类器的 jar，并依赖 `javafx-base:27.0.1.1`。
- `javafx-base:27.0.1.1` 依赖自身带 `${javafx.platform}` 分类器的 jar。
- 父 POM `org.openjfx:javafx:27.0.1.1` 在 Windows amd64 环境下激活 `javafx.platform.windows.x86_64` 配置，把 `javafx.platform` 设置为 `win`。因此在本机解析依赖时，实际使用的是 `-win` 分类器 jar。

### 4.2 Windows 分类器 jar 与占位 jar

以下大小来自 Maven 中央库的 HEAD 响应，并与本机 `target/lib` 中的文件大小一致：

| 文件 | 大小（字节） | 说明 |
| --- | ---: | --- |
| `javafx-base-27.0.1.1-win.jar` | 752,539 | 包含 JavaFX 基础类和 Windows 平台相关资源 |
| `javafx-graphics-27.0.1.1-win.jar` | 6,233,738 | 包含图形类与 Windows 原生动态链接库（DLL） |
| `javafx-controls-27.0.1.1-win.jar` | 2,639,751 | 包含按钮、表格、列表、文本输入等控件类 |
| `javafx-base-27.0.1.1.jar` | 302 | 无分类器占位 jar，只有清单文件，没有类 |
| `javafx-graphics-27.0.1.1.jar` | 306 | 无分类器占位 jar，只有清单文件，没有类 |
| `javafx-controls-27.0.1.1.jar` | 306 | 无分类器占位 jar，只有清单文件，没有类 |

三个 Windows 分类器 jar 合计 9,626,028 字节，约 9.18 MiB。无分类器 jar 只有 302 到 306 字节，是占位文件，不包含实际的 Java 类或原生库。真正的类和 Windows 原生库在 `-win` 分类器 jar 中。本机 `target/lib` 同时包含 `-win` jar 和占位 jar，这是 Maven 依赖解析和复制的结果；手工拼 module path 时只应选择 `-win` jar。本次检查时 `pom.xml` 还声明了 H2 依赖，但 `target/lib` 尚未出现 H2 jar；重新执行打包后，H2 jar 也会被复制到 `target/lib`。

Maven 中央库链接：

- 目录：<https://repo1.maven.org/maven2/org/openjfx/javafx-controls/27.0.1.1/>
- `javafx-base-27.0.1.1-win.jar`：<https://repo1.maven.org/maven2/org/openjfx/javafx-base/27.0.1.1/javafx-base-27.0.1.1-win.jar>
- `javafx-graphics-27.0.1.1-win.jar`：<https://repo1.maven.org/maven2/org/openjfx/javafx-graphics/27.0.1.1/javafx-graphics-27.0.1.1-win.jar>
- `javafx-controls-27.0.1.1-win.jar`：<https://repo1.maven.org/maven2/org/openjfx/javafx-controls/27.0.1.1/javafx-controls-27.0.1.1-win.jar>
- 父 POM：<https://repo1.maven.org/maven2/org/openjfx/javafx/27.0.1.1/javafx-27.0.1.1.pom>

如果 `repo1.maven.org` 访问不稳定，可以使用 Maven 中央库的另一个域名 `repo.maven.apache.org`，路径相同。

### 4.3 本地 JDK 与 Maven

- JDK 路径：`.tools/jdk/jdk-27.0.1.1+4`
- JDK 来源：Adoptium API 返回的 Temurin 27.0.1.1+4 Windows x64 JDK zip。API 返回的 zip 大小为 142,778,498 字节，与本机 `.tools/jdk27.zip` 大小一致。API 地址：<https://api.adoptium.net/v3/assets/latest/27/hotspot?architecture=x64&image_type=jdk&os=windows&vendor=eclipse>
- Maven 路径：`.tools/apache-maven-3.9.16`
- Maven 来源：Maven 中央库的 Apache Maven 3.9.16 二进制发行包。发行包地址：<https://repo.maven.apache.org/maven2/org/apache/maven/apache-maven/3.9.16/apache-maven-3.9.16-bin.zip>。本机 `.tools/maven.zip` 大小为 9,395,475 字节，与 HEAD 响应一致。
- `.tools/` 已写入 `.gitignore`，不提交到版本库；`target/` 同样被忽略。JDK 和 Maven 只在项目内使用，不修改系统环境变量。

## 5. Maven 构建与运行

### 5.1 当前 pom.xml 的关键配置

本次检查时，`pom.xml` 的坐标为 `com.elasticpanel:elastic-panel:0.1.0`，打包类型为 `jar`。关键属性如下：

| 属性 | 值 | 作用 |
| --- | --- | --- |
| `maven.compiler.release` | `27` | 使用 JDK 27 编译，目标字节码版本为 27 |
| `javafx.version` | `27.0.1.1` | OpenJFX 版本 |
| `jackson.version` | `3.3.1` | Jackson 版本（3.x 坐标与包名已迁移到 `tools.jackson`） |
| `h2.version` | `2.6.260` | H2 数据库版本 |
| `junit.version` | `6.1.3` | JUnit 版本 |
| `main.class` | `com.elasticpanel.Launcher` | 启动类 |

依赖包括 `org.openjfx:javafx-controls:27.0.1.1`、`tools.jackson.core:jackson-databind:3.3.1`、`com.h2database:h2:2.6.260` 和测试范围的 `org.junit.jupiter:junit-jupiter:6.1.3`。HTTP 请求使用 JDK 自带的 `java.net.http.HttpClient`，没有引入 Elasticsearch 官方 Java 客户端；JSON 处理使用 Jackson。

插件配置如下：

- `maven-compiler-plugin:3.16.0`：`release=27`，`parameters=true`。
- `maven-surefire-plugin:3.7.0`：`useModulePath=false`，测试在 classpath 上运行。
- `javafx-maven-plugin:0.0.8`：`mainClass=com.elasticpanel.Launcher`，`options` 中包含 `--enable-native-access=javafx.graphics`。
- `maven-jar-plugin:3.5.1`：在 jar 清单中写入 `Main-Class: com.elasticpanel.Launcher`。
- `maven-dependency-plugin:3.11.0`：在 `package` 阶段执行 `copy-dependencies`，`includeScope=runtime`，输出目录为 `target/lib`。

本次检查时，`App` 仍是一个最小窗口，用于验证 JDK 27 与 JavaFX 27 的运行环境；`Launcher` 不继承 `javafx.application.Application`，只负责调用 `App.main`。这种拆分便于在需要把 JavaFX 放到 classpath 时从普通启动类启动。

### 5.2 PowerShell 命令示例

以下命令在项目根目录 `E:\vibe-coding\elastic-panel` 执行。它们显式设置 `JAVA_HOME`，并调用项目内的 Maven 3.9.16，不依赖系统默认的 JDK 21 或系统 `mvn`。

```powershell
$project = (Get-Location).Path
$env:JAVA_HOME = Join-Path $project '.tools\jdk\jdk-27.0.1.1+4'
$env:Path = (Join-Path $env:JAVA_HOME 'bin') + ';' +
            (Join-Path $project '.tools\apache-maven-3.9.16\bin') + ';' +
            $env:Path

# 确认 Maven 使用的是 JDK 27
& (Join-Path $project '.tools\apache-maven-3.9.16\bin\mvn.cmd') -version

# 编译并启动 JavaFX 应用
& (Join-Path $project '.tools\apache-maven-3.9.16\bin\mvn.cmd') javafx:run
```

说明：

- `javafx-maven-plugin:0.0.8` 的 `run` 目标声明了 `PROCESS_CLASSES` 生命周期，因此 `mvn javafx:run` 会先编译到 `process-classes` 阶段，再启动应用。这一点来自插件 0.0.8 的源码；本次调研没有实际执行该命令。
- 插件会从 `JAVA_HOME` 查找 `java` 可执行文件，所以必须设置 `JAVA_HOME`。如果只把 JDK 27 的 `bin` 加到 `Path`，Maven 本身仍可能使用系统 JDK 21，`javafx:run` 也可能找到错误的 Java。
- 本次调研没有运行 Maven，以上命令的实际输出和窗口启动结果未在本机验证。

打包命令：

```powershell
$project = (Get-Location).Path
$env:JAVA_HOME = Join-Path $project '.tools\jdk\jdk-27.0.1.1+4'
& (Join-Path $project '.tools\apache-maven-3.9.16\bin\mvn.cmd') clean package
```

`clean package` 会执行编译、测试、jar 打包，并在 `package` 阶段把运行时依赖复制到 `target/lib`。生成的 `target/elastic-panel-0.1.0.jar` 不是包含全部依赖的 fat jar，运行时还需要 `target/lib` 中的依赖。本次调研同样没有实际执行打包命令。

### 5.3 classpath 与 module path 的差异

Java 的 classpath 和 module path 是两种不同的类加载方式：

- classpath 上的 jar 通常被当作未命名模块（unnamed module）的一部分。JavaFX 官方支持把 JavaFX 作为命名模块加载；把 JavaFX 全部放在 classpath 上属于不受支持的配置，JavaFX 会给出警告，某些情况下还可能无法启动继承 `Application` 的主类。
- module path 上的 jar 按模块描述符加载。JavaFX 的 jar 带有模块描述符，可以按 `javafx.base`、`javafx.graphics`、`javafx.controls` 等模块加载，并通过 `--add-modules` 引入所需模块。
- 当前项目没有 `module-info.java`。`javafx-maven-plugin:0.0.8` 对非模块化项目的处理方式是：把 JavaFX 相关 jar 放到 module path，并通过 `--add-modules` 引入；把应用类和 Jackson 等非 JavaFX 依赖放到 classpath。这样既保留了非模块化项目的简单结构，又让 JavaFX 以命名模块加载。
- 插件 0.0.8 的 `runtimePathOption` 可以强制把所有依赖放到 module path 或 classpath。当前 `pom.xml` 没有设置这个选项，使用默认的路径解析。若显式设置为 `CLASSPATH`，主类不能继承 `Application`，必须使用类似 `Launcher` 的启动类；插件源码会对这种情况做检查。
- `--enable-native-access=javafx.graphics` 针对的是命名模块 `javafx.graphics`。在 `mvn javafx:run` 的默认路径解析下，`javafx.graphics` 位于 module path，这个选项有明确的模块目标。若直接用 `java -cp` 把 JavaFX 放到 classpath，`javafx.graphics` 不再以命名模块加载，该选项是否生效、是否仍出现原生访问警告，未在本机验证。

### 5.4 运行打包后的应用

如果要用打包后的 jar 和 `target/lib` 启动，建议仍然把 JavaFX 放在 module path，把应用 jar、Jackson 和 H2 放在 classpath。以下命令使用本次检查时 `target/lib` 中的文件名，并加入 `pom.xml` 中声明的 H2 依赖；重新打包后 H2 jar 应位于 `target/lib`，依赖版本变化后需要相应调整：

```powershell
$project = (Get-Location).Path
$env:JAVA_HOME = Join-Path $project '.tools\jdk\jdk-27.0.1.1+4'

$fxModulePath = @(
    'target\lib\javafx-base-27.0.1.1-win.jar',
    'target\lib\javafx-graphics-27.0.1.1-win.jar',
    'target\lib\javafx-controls-27.0.1.1-win.jar'
) -join ';'

$appClassPath = @(
    'target\elastic-panel-0.1.0.jar',
    'target\lib\jackson-databind-3.3.1.jar',
    'target\lib\jackson-core-3.3.1.jar',
    'target\lib\jackson-annotations-2.23.jar',
    'target\lib\h2-2.6.260.jar'
) -join ';'

& (Join-Path $env:JAVA_HOME 'bin\java.exe') `
    --module-path $fxModulePath `
    --add-modules javafx.controls `
    --enable-native-access=javafx.graphics `
    -cp $appClassPath `
    com.elasticpanel.Launcher
```

这条命令没有在本机执行，仅作为打包后运行方式的示例。它只把三个 `-win` jar 放进 module path，避免把无分类器占位 jar、Jackson 或 H2 混入 JavaFX 模块路径。

### 5.5 后续 jpackage 与 jlink 建议

- 当前项目是非模块化项目，直接使用 `javafx:jlink` 需要 `module-info.java` 和 JavaFX jmods，暂时不建议把它作为第一步。可以先把应用打包成普通 jar 加 `target/lib` 的形式，确认功能稳定后再考虑模块化。
- `jpackage` 可以把应用和运行时镜像打成自带运行时的应用镜像或安装包。Windows 上生成 `exe` 或 `msi` 安装包需要安装 WiX Toolset；生成 `app-image` 通常不需要 WiX。JDK 27 的 `jpackage` 文档包含 WiX v3 到 v4 的转换资源，说明它支持较新的 WiX 版本；具体版本以本机 `jpackage` 的实际检测为准，本次未在本机验证。
- `jpackage` 不能跨平台打包：Windows 包要在 Windows 上构建，Linux 包要在 Linux 上构建，macOS 包要在 macOS 上构建。JavaFX 27 支持 Windows x86_64、Linux x86_64 和 macOS AArch64；macOS Intel 不在 JavaFX 27 的支持列表中。
- 打包时要把 `--enable-native-access=javafx.graphics` 写入启动器的 Java 选项，避免安装后运行时丢失该参数。若使用 `jpackage` 的 `--java-options`，应把该选项传给应用启动器。
- 本次调研没有执行 `jpackage` 或 `jlink`，以上为后续建议，不是已验证的打包结果。

## 6. 与本项目相关的 JavaFX 技术要点

### 6.1 常用控件

- `TableView`：用于索引数据表格。通过 `TableColumn` 和 `cellValueFactory` 提供每列的值，通过 `cellFactory` 控制单元格显示。`TableView` 只渲染可见区域，适合分页后的数据；但单元格取值不应在每次刷新时重复解析整条 JSON，最好先在后台把每条文档整理成行模型，再交给表格。JavaFX 的 `TableView` 没有类似网页表格的内置“行展开列”，要实现“可展开格式化详情”，可以采用选中行后在下方显示详情区、使用 `TreeTableView`，或自定义可展开的单元格。建议先用选中行加详情区，逻辑简单，也便于复制。
- `ListView`：用于索引列表、数据源列表或端点列表。它同样是虚拟化控件，适合上千个索引项；不要把每个索引都做成一个普通按钮再放进 `VBox`，否则节点数量会随索引数量增长。
- `TextArea`：用于查询 JSON 编辑、JSON 文本显示和只读详情。它是纯文本控件，不提供语法高亮、代码折叠或 JSON 树。JavaFX 27 对 `RichTextArea` 增加了制表位、嵌入图片、文本背景和波浪下划线等能力，但 `RichTextArea` 面向富文本，不是代码编辑器；本项目的查询 JSON 编辑仍建议从 `TextArea` 起步，后续再评估第三方代码编辑器控件。
- `ComboBox`：用于数据源、索引和端点选择。数据源和索引建议使用不可自由输入的 `ComboBox`，避免用户输入不存在的值；端点使用固定列表。若需要按名称过滤，可以使用可编辑的 `ComboBox` 配合监听器，或在上方放一个 `TextField` 做过滤。索引数量很大时，应使用虚拟化列表或分页加载，避免一次性把所有索引放进下拉框。
- `Dialog` 与 `Alert`：用于确认删除、显示错误和提示。创建对话框时设置 owner 和模态类型，避免对话框出现在主窗口后面。长耗时操作不要用模态对话框阻塞 JavaFX 应用线程；应先在后台执行，再回到应用线程显示结果。
- `TextField`：用于筛选输入、搜索和只读 URL 预览。URL 预览可以设置为 `setEditable(false)`，只展示由数据源、索引和端点拼接出的地址，不接受手工输入。筛选输入可以加短暂延迟再触发查询，避免每输入一个字符就发一次请求。

### 6.2 CSS 主题与限制

JavaFX 使用自己的 CSS 实现，不是浏览器 CSS 的完整复制。它支持通过样式表设置控件外观、颜色、字体、边框、背景、内边距和部分效果，但属性通常带有 `-fx-` 前缀，例如 `-fx-background-color`、`-fx-text-fill`、`-fx-background-radius`、`-fx-border-color`。它不支持浏览器 CSS 的全部布局模型和全部选择器，也没有浏览器那样完整的自定义属性体系。编写主题时，应以 JavaFX CSS 参考文档和实际控件皮肤结构为准，不能直接照搬网页 CSS。

常用做法：

- 通过 `Scene.getStylesheets().add(...)` 加载应用样式表；通过 `Application.setUserAgentStylesheet(...)` 可以替换全局默认主题。
- 使用 JavaFX 的“查找颜色”（looked-up colors）定义主题色，例如在根节点定义 `-fx-base`、`-fx-accent`、`-fx-control-inner-background` 等，再在子控件中引用。这样切换明暗主题时不需要逐个控件改颜色。
- 用伪类（`PseudoClass`）表示选中、禁用、错误等状态，再在 CSS 中写对应样式，避免在业务代码里大量设置内联样式。
- JavaFX 27 新增了条件样式表导入、条件特性媒体查询和平台媒体查询等能力。这些能力可以用于按平台或特性加载样式，但本项目的核心界面不应依赖它们才能工作；具体语法应以 JavaFX 27 CSS 参考文档为准。
- 表格和列表的单元格样式需要针对 `TableCell`、`ListCell` 等皮肤节点设置，不能假设网页表格的 `td`、`tr` 选择器可以直接使用。

### 6.3 后台线程与 Platform.runLater

JavaFX 应用线程负责处理界面事件和场景图更新。HTTP 请求、JSON 解析、文件读写等耗时操作不能放在 JavaFX 应用线程上，否则窗口会卡住，用户无法点击或滚动。

推荐做法：

- 使用 `java.net.http.HttpClient` 的 `sendAsync`，或使用自己的 `ExecutorService` 执行阻塞的 `send`。`HttpClient` 是线程安全的，可以复用，不要为每个请求新建一个客户端。
- 在后台线程完成 HTTP 响应读取、Jackson 解析、行模型构建和必要的格式化，再把不可变的结果交给 JavaFX 应用线程。
- 使用 `Platform.runLater(() -> { ... })` 把界面更新切回 JavaFX 应用线程。`Platform.runLater` 只负责把任务排到应用线程，不是共享数据的同步机制；后台线程和界面线程之间应通过不可变快照或并发安全的数据结构传递结果。
- 也可以使用 JavaFX 的 `Task<T>` 或 `Service<T>`。`Task.call()` 在后台线程执行，`updateMessage`、`updateProgress` 和 `succeeded` 等回调在应用线程执行，适合需要进度显示的查询。无论使用哪种方式，都不要在后台线程直接修改绑定到 `TableView` 或 `ListView` 的 `ObservableList`。
- 处理异常时，在后台任务里捕获并转换成用户能理解的错误信息，再回到应用线程显示。不要只把异常打印到控制台。
- 应用退出时关闭自己创建的线程池，避免后台线程阻止进程退出。如果使用 `HttpClient` 的默认执行器，也要确认其线程生命周期符合应用的退出方式；自定义执行器需要自行管理生命周期。

### 6.4 剪贴板与 JavaFX 27 的变化

复制 JSON 的基本做法是在 JavaFX 应用线程中调用：

```java
Clipboard clipboard = Clipboard.getSystemClipboard();
ClipboardContent content = new ClipboardContent();
content.putString(jsonText);
clipboard.setContent(content);
```

`ClipboardContent.putString` 写入的是字符串，不涉及对象图反序列化。JavaFX 27 的发布说明指出：从剪贴板或拖放读取数据时，对象图的反序列化默认被禁用；对于自定义 `DataFormat`，直接序列化的字符串默认仍可解码，其他序列化对象会以 `ByteBuffer` 返回。应用可以通过系统属性 `javafx.dnd.deserializeObjectGraph=true` 恢复旧行为，但本项目不应为了复制 JSON 而打开这个选项。

对本项目的影响：

- 一键复制 JSON 使用字符串即可，不受对象图反序列化默认禁用影响。
- 如果后续要支持自定义 `DataFormat` 或拖放复杂对象，应显式使用 JSON 或文本序列化，不要依赖 JavaFX 自动反序列化任意对象。
- 剪贴板操作必须在 JavaFX 应用线程执行；后台线程不能直接调用 `Clipboard.setContent`。

### 6.5 高 DPI

JavaFX 在 Windows 上会跟随系统缩放，按逻辑像素布局。高 DPI 下需要注意：

- 使用布局面板和相对尺寸，不要大量写死像素宽高；表格列宽可以设置最小宽度和可调整宽度。
- 图标优先使用矢量图形或足够清晰的多种尺寸资源，避免在 150% 或 200% 缩放下发虚。
- 需要读取缩放比例时，可以使用 `Screen.getPrimary().getOutputScaleX()` 和 `getOutputScaleY()`；多显示器场景可以使用 `Screen.getScreens()`。
- 在 100%、125%、150%、200% 等常见缩放下实际检查表格、弹窗和文本区域。JavaFX 27 的发布说明包含若干图形渲染修复，但具体显示效果仍取决于 Windows 版本、显卡驱动和远程桌面环境，本次未在本机做多缩放验证。

### 6.6 TextArea 的大文本性能

`TextArea` 不是虚拟化控件，所有文本都会参与布局和渲染。几 MB 甚至更大的 JSON 直接放进 `TextArea`，可能导致界面卡顿、内存占用升高和滚动不流畅。

建议：

- 只对当前选中的文档做格式化显示，不要一次性格式化整个结果集。
- 对详情显示设置长度上限；超过上限时显示前一部分并提示用户，或提供“在外部编辑器中打开”等后续能力。
- 在后台线程完成 JSON 解析和格式化，应用线程只负责设置最终文本。
- 如果确实需要浏览很长的 JSON，可以评估按行虚拟化的列表、分页显示或第三方代码编辑器控件；不要假设 `TextArea` 能像浏览器代码编辑器一样处理超大文本。
- 查询控制台的 JSON 输入通常比结果集小，但仍应避免在每次按键时做完整解析和校验；可以使用延迟校验。

### 6.7 无头与远程环境

JavaFX 需要图形环境才能创建窗口。没有桌面会话的持续集成环境通常不能直接运行 JavaFX 界面测试；可以把不依赖界面的逻辑（URL 拼接、查询 JSON 校验、响应解析、行模型转换）写成普通 Java 类，用 JUnit 6.1.3 测试。界面测试需要可用的桌面会话，或另行评估适合当前平台的测试工具。

远程桌面、虚拟机和部分服务器环境可能使用软件渲染，显示效果和性能与本地桌面不同。必要时可以尝试 `-Dprism.order=sw` 切换到软件渲染管线，但这不是解决所有远程显示问题的通用方法；具体效果未在本机验证。

### 6.8 TLS 自签证书跳过校验的风险

Elasticsearch 开发环境经常使用自签证书。直接关闭 TLS 证书校验或主机名校验，会让客户端接受任意证书，带来中间人攻击风险，可能导致数据源账号、密码和查询数据被窃取或篡改。

建议：

- 默认保持证书校验和主机名校验开启。
- 为自签证书提供“导入并信任该证书”的方式：把服务器证书导入项目专用信任库，使用该信任库创建 `SSLContext`，再传给 `HttpClient.newBuilder().sslContext(...)`。不要修改 JDK 全局的 `cacerts`。
- 如果确实要提供“跳过证书校验”的开关，应把它作为单个数据源的显式选项，默认关闭，并在界面上说明风险；不要把它做成全局默认，也不要在日志中记录证书细节或认证头。
- 不要使用 `jdk.internal.httpclient.disableHostnameVerification` 这类内部系统属性来全局关闭主机名校验。
- 本次调研没有实现或验证信任库导入流程，以上是设计建议。

### 6.9 数据源密码本地加密的边界

如果客户端把 Elasticsearch 密码保存在本地，需要明确加密的边界。把加密密钥和密文放在同一个目录，只能防止密码以明文形式直接出现在配置文件中；任何能读取该目录的人都可以同时拿到密钥和密文并解密。这不是强隔离，也不等于操作系统级的凭据保护。

更稳妥的方向：

- 使用操作系统提供的凭据保护机制，例如 Windows 数据保护接口（DPAPI）或 Windows 凭据管理器，把解密能力绑定到当前 Windows 用户。
- 或者要求用户设置主口令，用口令派生密钥（例如 PBKDF2 或 Argon2），再用认证加密算法（例如 AES-GCM）保存密文。主口令不应与密文保存在同一位置，并需要设计忘记口令后的恢复方式。
- 无论采用哪种方式，都不要把密码写入日志、异常信息、URL 预览或剪贴板内容；复制 JSON 时只复制文档内容，不复制认证信息。
- 本次调研没有实现或验证任何密码存储方案。在具体方案确定前，文档和界面应明确说明本地保存密码的保护边界，避免让用户误以为“同目录加密”等于强隔离。

### 6.10 HTTP 与 JSON 的配合

项目使用 JDK 自带的 `java.net.http.HttpClient` 直接访问 Elasticsearch REST 接口，使用 Jackson 3.3.1 处理 JSON。这样不绑定 Elasticsearch 官方 Java 客户端的版本，适合查询控制台直接发送用户编写的查询 JSON。

实现时注意：

- `ObjectMapper` 配置完成后是线程安全的，可以复用；不要为每个请求创建新的 `ObjectMapper`。
- 解析大响应时在后台线程进行，只把界面需要的字段和原始 JSON 文本传到应用线程。
- 查询控制台只允许用户编辑查询 JSON；URL 由选定的数据源、索引和端点自动拼接，并以只读方式预览。不要把 URL 输入框做成可编辑状态。
- 拼接 URL 时对索引名做必要的编码和校验，端点使用固定枚举，不接受用户自由输入路径。认证信息放在请求头中，不要拼进 URL。
- 对 HTTP 非 2xx 响应、超时、连接失败和 JSON 解析失败分别给出清晰提示，不要把 Elasticsearch 的原始错误堆栈直接展示给普通用户。

## 7. 风险与后续建议

| 风险或事项 | 现状 | 建议 |
| --- | --- | --- |
| JavaFX 27 在 classpath 上运行的警告 | 当前 `mvn javafx:run` 由插件把 JavaFX 放到 module path；若直接用 `java -cp` 启动，JavaFX 会以未命名模块加载，通常会出现“Unsupported JavaFX configuration: classes were loaded from unnamed module”警告。具体警告文本和是否出现，本次未在本机验证 | 开发时使用 `mvn javafx:run`；打包后运行时也把 JavaFX 放在 module path。不要把 classpath 启动作为正式运行方式 |
| JDK 27 的 native access | JDK 24 起对受限原生方法发出警告，JavaFX 官方要求通过 `--enable-native-access=javafx.graphics` 显式授权；未来 JDK 可能默认阻止未授权的原生访问。当前 `pom.xml` 已配置该选项 | 保留该选项，并在打包后的启动器中继续传递。实际在 JDK 27 上是否仍只警告、是否出现其他原生访问警告，本次未在本机验证 |
| `javafx-maven-plugin:0.0.8` 版本较旧 | 官方 README 仍以 0.0.8 为示例；插件源码显示其 `run` 目标会编译到 `process-classes`，并对非模块化项目把 JavaFX 放到 module path。是否与 JDK 27、JavaFX 27 完全兼容，本次未运行 Maven 验证 | 先用项目内 Maven 3.9.16 和 JDK 27 实际执行 `mvn javafx:run` 验证；若遇到插件兼容问题，再评估升级插件或改用其他启动方式 |
| 跨平台打包 | JavaFX 27 支持 Windows x86_64、Linux x86_64、macOS AArch64；macOS Intel 不在支持列表。`jpackage` 不能跨平台打包 | 先以 Windows x64 为主；其他平台在对应系统上分别构建和验证。不要假设 macOS Intel 可以直接使用 JavaFX 27 |
| `jpackage` 需要 WiX | Windows 上生成 `exe` 或 `msi` 安装包需要 WiX Toolset；`app-image` 通常不需要 | 后续打包前安装并验证 WiX；把 `--enable-native-access=javafx.graphics` 写入启动器 Java 选项。本次未在本机验证打包 |
| 大文本与界面卡顿 | `TextArea` 不虚拟化，大 JSON 直接显示可能卡顿 | 后台解析、限制详情长度、只格式化选中文档；必要时评估虚拟化列表或第三方编辑器 |
| TLS 与密码安全 | 自签证书跳过校验有中间人风险；同目录保存密钥和密文不是强隔离 | 默认校验证书，优先使用专用信任库；密码使用操作系统凭据保护或主口令派生密钥，并明确保护边界 |
| 无头与远程环境 | JavaFX 需要图形环境；远程桌面和虚拟机可能使用软件渲染 | 把非界面逻辑做成可单元测试的普通 Java 类；界面测试在可用桌面会话中进行；远程显示效果单独验证 |
| 与 FXGL 混用 | 当前不采用 FXGL；若后续引入 FXGL 25.0.1，需要处理其 JavaFX 25.0.1 依赖与本项目 JavaFX 27.0.1.1 的版本关系 | 只有确实需要游戏化能力时再评估；引入前先验证版本统一和运行结果，本次未验证混用 |

## 8. 参考来源

- JavaFX 27 Release Notes（Oracle）：<https://docs.oracle.com/en/java/java-components/javafx/27/release-notes/>
- Getting Started with JavaFX（OpenJFX）：<https://openjfx.io/openjfx-docs/index.html>
- JavaFX 27.0.1.1 Release（jdk.java.net）：<https://jdk.java.net/javafx27/>
- JDK 27 Release Notes（Oracle，发布日期 2026-09-15）：<https://www.oracle.com/java/technologies/javase/27-relnote-issues.html>
- JDK 27.0.1.1 Release Notes（Oracle，发布日期 2026-11-17）：<https://www.oracle.com/java/technologies/javase/27-0-1-1-relnotes.html>
- Adoptium API（Temurin 27.0.1.1+4 Windows x64 JDK）：<https://api.adoptium.net/v3/assets/latest/27/hotspot?architecture=x64&image_type=jdk&os=windows&vendor=eclipse>
- Maven 中央库 OpenJFX `javafx-controls` 元数据：<https://repo.maven.apache.org/maven2/org/openjfx/javafx-controls/maven-metadata.xml>
- Maven 中央库 OpenJFX `javafx-controls:27.0.1.1` POM：<https://repo.maven.apache.org/maven2/org/openjfx/javafx-controls/27.0.1.1/javafx-controls-27.0.1.1.pom>
- Maven 中央库 OpenJFX 父 POM：<https://repo.maven.apache.org/maven2/org/openjfx/javafx/27.0.1.1/javafx-27.0.1.1.pom>
- Maven 中央库 OpenJFX `javafx-graphics:27.0.1.1` POM：<https://repo.maven.apache.org/maven2/org/openjfx/javafx-graphics/27.0.1.1/javafx-graphics-27.0.1.1.pom>
- Maven 中央库 OpenJFX `javafx-base:27.0.1.1` POM：<https://repo.maven.apache.org/maven2/org/openjfx/javafx-base/27.0.1.1/javafx-base-27.0.1.1.pom>
- Maven 中央库 OpenJFX `javafx-controls:27.0.1.1` 目录：<https://repo1.maven.org/maven2/org/openjfx/javafx-controls/27.0.1.1/>
- Maven 中央库 Apache Maven 3.9.16 二进制发行包：<https://repo.maven.apache.org/maven2/org/apache/maven/apache-maven/3.9.16/apache-maven-3.9.16-bin.zip>
- FXGL GitHub 仓库：<https://github.com/AlmasB/FXGL>
- Maven 中央库 FXGL 元数据：<https://repo.maven.apache.org/maven2/com/github/almasb/fxgl/maven-metadata.xml>
- Maven 中央库 FXGL 父 POM 25.0.1：<https://repo.maven.apache.org/maven2/com/github/almasb/fxgl-framework/25.0.1/fxgl-framework-25.0.1.pom>
- Maven 中央库 FXGL 25.0.1 POM：<https://repo.maven.apache.org/maven2/com/github/almasb/fxgl/25.0.1/fxgl-25.0.1.pom>
- javafx-maven-plugin README：<https://github.com/openjfx/javafx-maven-plugin>
- javafx-maven-plugin 0.0.8 源码：<https://github.com/openjfx/javafx-maven-plugin/tree/0.0.8>
- JavaFX 25 用户指南“Compiling and Running a JavaFX Application”：<https://docs.oracle.com/en/java/java-components/javafx/25/javafx-users-guide/compiling-running-javafx-application.html>
- JDK-8347745“JavaFX Applications Must Use --enable-native-access”：<https://bugs.openjdk.org/browse/JDK-8347745>
- JDK 27 `jpackage` 命令文档：<https://docs.oracle.com/en/java/javase/27/docs/specs/man/jpackage.html>
- OpenJFX 许可（GPLv2+CE）：<https://openjdk.org/legal/gplv2+ce.html>

## 9. 后续验证结果（2026-12-28）

调研完成后，主 agent 在项目内完成了以下实际验证，作为对前文“未在本机验证”事项的补充：

- 使用项目内 Temurin JDK 27.0.1.1+4 与 Maven 3.9.16 执行 `mvn -B -ntp javafx:run`，最小 JavaFX 窗口成功启动，窗口标题为 `elastic-panel`。
- 完整应用通过 module path 加载 JavaFX 27.0.1.1、classpath 加载 Jackson 3.3.1 与 H2 2.6.260 启动，连接本地模拟 Elasticsearch 服务后验证了：数据源测试连接、索引列表加载、逐行 JSON 展示、展开格式化 JSON、关键词筛选、字段条件筛选、分页、复制 JSON、查询控制台自动拼接 URL、发送 match_all 查询、非法 JSON 内联校验。
- `mvn -B -ntp test` 运行 141 个测试，全部通过（`Tests run: 141, Failures: 0, Errors: 0, Skipped: 0`）。
- Jackson 已升级到 3.3.1（`tools.jackson.core:jackson-databind`），核心代码与测试不再引用 `com.fasterxml.jackson.databind` 或 `com.fasterxml.jackson.core`；`JsonUtil` 使用 `MAPPER.writer().with(new DefaultPrettyPrinter(...))` 固定两空格缩进与 LF 换行。
- 数据源存储使用 H2 文件数据库 `elastic-panel.mv.db`，敏感字段使用 AES-256-GCM 加密；密钥文件为同目录的 `secret.key`，安全边界见 [核心 API](核心API.md)。
- 界面字体改为随应用打包的 HarmonyOS Sans SC（Regular、Medium、Semibold、Bold），由 `UiNodes.loadFonts()` 加载；代码与 JSON 区域保留 Cascadia Code/Consolas 等宽字体。
- 界面加入页面切换、展开 JSON、响应出现、加载遮罩、对话框和 toast 的轻量动画，统一由 `Animations.animatePage`、`Animations.animateReveal`、`Animations.animateFade`、`Animations.animateDialog` 提供。
- 实际界面截图见 [docs/screenshots](screenshots)；HTML 高保真原型见 [prototype/index.html](../prototype/index.html)。
- 使用测试机 `http://10.30.110.148:9200`（Elasticsearch 7.5.1，无认证）完成只读联调：测试连接、索引列表、`dili-business-logger` 文档浏览与展开、`operationType=edit` 筛选（4,414 条）、分页、查询控制台 `_search`（默认 `gte` 显示“≥ 10,000 条”，`track_total_hits: true` 显示 26,940 条）和 `_count`（4,414）均正常。未对测试机执行任何写入操作。
