package com.elasticpanel.core.update;

import com.elasticpanel.AppVersion;
import com.elasticpanel.core.json.JsonUtil;
import tools.jackson.databind.JsonNode;

import java.io.IOException;
import java.math.BigInteger;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * 手动检查更新。只在用户主动点击时发起网络请求，不自动下载或安装任何内容。
 */
public final class UpdateChecker {

    /** 覆盖 Release 元数据地址的系统属性，便于测试或使用内网镜像。 */
    public static final String UPDATE_URL_PROPERTY = "elasticpanel.updateUrl";

    /** 默认 GitHub 仓库，修改仓库地址时只需调整这一处。 */
    public static final String DEFAULT_REPO = "nickiilord/elastic-panel";

    /** 默认读取 GitHub 最新 Release 元数据。 */
    public static final String DEFAULT_UPDATE_URL =
            "https://api.github.com/repos/" + DEFAULT_REPO + "/releases/latest";

    /** Release 页面地址；元数据缺少 html_url 或协议不合法时使用。 */
    public static final String DEFAULT_RELEASE_PAGE_URL =
            "https://github.com/" + DEFAULT_REPO + "/releases/latest";

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(10);

    private final String url;
    private final String currentVersion;

    public UpdateChecker() {
        this(resolveUrl(), AppVersion.VERSION);
    }

    public UpdateChecker(String url, String currentVersion) {
        this.url = url == null ? "" : url.trim();
        this.currentVersion = Objects.requireNonNull(currentVersion, "currentVersion");
    }

    /**
     * 读取系统属性覆盖后的更新地址；未配置时使用默认 GitHub Release 地址。
     */
    public static String resolveUrl() {
        String override = System.getProperty(UPDATE_URL_PROPERTY);
        return override == null || override.isBlank() ? DEFAULT_UPDATE_URL : override.trim();
    }

    /**
     * 执行一次手动检查。所有网络或解析错误都转换为 {@link Failed}，不向调用方抛出。
     */
    public Result check() {
        if (url.isEmpty()) {
            return new Failed("更新地址未配置");
        }
        HttpRequest request;
        try {
            request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(REQUEST_TIMEOUT)
                    .header("Accept", "application/vnd.github+json")
                    .header("User-Agent", AppVersion.USER_AGENT)
                    .GET()
                    .build();
        } catch (IllegalArgumentException e) {
            return new Failed("更新地址无效");
        }
        try (HttpClient client = HttpClient.newBuilder()
                .connectTimeout(CONNECT_TIMEOUT)
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build()) {
            HttpResponse<String> response = client.send(request,
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                return new Failed("更新服务暂时不可用（HTTP " + response.statusCode() + "）");
            }
            return parseResponse(response.body());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new Failed("检查更新已取消");
        } catch (IOException | RuntimeException e) {
            return new Failed("暂时无法检查更新，请稍后再试");
        }
    }

    private Result parseResponse(String body) {
        try {
            JsonNode root = JsonUtil.parseObject(body);
            String tag = root.has("tag_name") ? root.get("tag_name").asString("") : "";
            if (tag.isBlank()) {
                return new Failed("更新服务返回的数据格式不正确");
            }
            String releaseUrl = root.has("html_url") ? root.get("html_url").asString("") : "";
            if (!isHttpUrl(releaseUrl)) {
                releaseUrl = DEFAULT_RELEASE_PAGE_URL;
            }
            String notes = root.has("body") ? root.get("body").asString("") : "";
            String downloadUrl = selectDownloadUrl(root.get("assets"), releaseUrl);
            if (isNewer(tag, currentVersion)) {
                return new UpdateAvailable(tag, notes, releaseUrl, downloadUrl);
            }
            return new UpToDate(currentVersion);
        } catch (RuntimeException e) {
            return new Failed("更新服务返回的数据格式不正确");
        }
    }

    /**
     * 按当前操作系统和架构从 Release 资产中选择下载链接；找不到时回退到 Release 页面。
     */
    private static String selectDownloadUrl(JsonNode assets, String fallback) {
        if (assets == null || !assets.isArray()) {
            return fallback;
        }
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        String arch = System.getProperty("os.arch", "").toLowerCase(Locale.ROOT);
        for (JsonNode asset : assets) {
            String name = asset.has("name") ? asset.get("name").asString("") : "";
            String url = asset.has("browser_download_url")
                    ? asset.get("browser_download_url").asString("") : "";
            if (isHttpUrl(url) && matchesPlatform(name.toLowerCase(Locale.ROOT), os, arch)) {
                return url;
            }
        }
        return fallback;
    }

    /**
     * 只接受 http/https 绝对地址，防止把远端数据直接交给浏览器打开。
     */
    private static boolean isHttpUrl(String value) {
        if (value == null || value.isBlank()) {
            return false;
        }
        try {
            URI uri = URI.create(value.trim());
            String scheme = uri.getScheme();
            return scheme != null
                    && ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))
                    && uri.getHost() != null
                    && !uri.getHost().isBlank();
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static boolean matchesPlatform(String name, String os, String arch) {
        if (os.contains("win")) {
            return name.endsWith(".exe") || name.endsWith(".msi");
        }
        if (os.contains("mac")) {
            if (!name.endsWith(".dmg")) {
                return false;
            }
            boolean arm = arch.contains("aarch64") || arch.contains("arm64");
            return arm ? name.contains("arm64") || name.contains("aarch64")
                    : name.contains("x64") || name.contains("x86_64") || name.contains("intel");
        }
        if (os.contains("linux")) {
            return name.endsWith(".deb") || name.endsWith(".rpm");
        }
        return false;
    }

    /**
     * 比较两个语义化版本号，忽略前导 v 和构建元数据。
     *
     * @return 负数表示 left 较旧，0 表示相同，正数表示 left 较新
     */
    public static int compareVersions(String left, String right) {
        SemVer a = parseVersion(left);
        SemVer b = parseVersion(right);
        int result = Integer.compare(a.major(), b.major());
        if (result != 0) {
            return result;
        }
        result = Integer.compare(a.minor(), b.minor());
        if (result != 0) {
            return result;
        }
        result = Integer.compare(a.patch(), b.patch());
        if (result != 0) {
            return result;
        }
        if (a.preRelease().isEmpty() && b.preRelease().isEmpty()) {
            return 0;
        }
        if (a.preRelease().isEmpty()) {
            return 1;
        }
        if (b.preRelease().isEmpty()) {
            return -1;
        }
        int count = Math.min(a.preRelease().size(), b.preRelease().size());
        for (int i = 0; i < count; i++) {
            result = compareIdentifier(a.preRelease().get(i), b.preRelease().get(i));
            if (result != 0) {
                return result;
            }
        }
        return Integer.compare(a.preRelease().size(), b.preRelease().size());
    }

    public static boolean isNewer(String candidate, String current) {
        return compareVersions(candidate, current) > 0;
    }

    private static int compareIdentifier(String left, String right) {
        boolean leftNumeric = isNumeric(left);
        boolean rightNumeric = isNumeric(right);
        if (leftNumeric && rightNumeric) {
            return new BigInteger(left).compareTo(new BigInteger(right));
        }
        if (leftNumeric) {
            return -1;
        }
        if (rightNumeric) {
            return 1;
        }
        return left.compareTo(right);
    }

    private static boolean isNumeric(String value) {
        return !value.isEmpty() && value.chars().allMatch(Character::isDigit);
    }

    private static SemVer parseVersion(String version) {
        if (version == null || version.isBlank()) {
            throw new IllegalArgumentException("版本号不能为空");
        }
        String value = version.trim();
        if (value.startsWith("v") || value.startsWith("V")) {
            value = value.substring(1);
        }
        int plus = value.indexOf('+');
        if (plus >= 0) {
            value = value.substring(0, plus);
        }
        String[] preParts = value.split("-", 2);
        String[] core = preParts[0].split("\\.");
        if (core.length == 0 || core.length > 3) {
            throw new IllegalArgumentException("版本号格式无效：" + version);
        }
        int major = parsePart(core, 0, version);
        int minor = parsePart(core, 1, version);
        int patch = parsePart(core, 2, version);
        List<String> preRelease = new ArrayList<>();
        if (preParts.length > 1 && !preParts[1].isEmpty()) {
            for (String identifier : preParts[1].split("\\.")) {
                if (identifier.isEmpty()) {
                    throw new IllegalArgumentException("版本号格式无效：" + version);
                }
                preRelease.add(identifier);
            }
        }
        return new SemVer(major, minor, patch, List.copyOf(preRelease));
    }

    private static int parsePart(String[] parts, int index, String original) {
        if (index >= parts.length) {
            return 0;
        }
        String part = parts[index];
        if (!isNumeric(part)) {
            throw new IllegalArgumentException("版本号格式无效：" + original);
        }
        try {
            return Integer.parseInt(part);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("版本号格式无效：" + original, e);
        }
    }

    private record SemVer(int major, int minor, int patch, List<String> preRelease) {
    }

    /**
     * 更新检查结果。
     */
    public sealed interface Result permits UpdateAvailable, UpToDate, Failed {
    }

    public record UpdateAvailable(String latestVersion, String releaseNotes, String releaseUrl,
                                  String downloadUrl) implements Result {
    }

    public record UpToDate(String currentVersion) implements Result {
    }

    public record Failed(String message) implements Result {
    }
}
