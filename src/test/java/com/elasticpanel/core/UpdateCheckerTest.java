package com.elasticpanel.core;

import com.elasticpanel.AppVersion;
import com.elasticpanel.core.update.UpdateChecker;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * UpdateChecker 的语义化版本比较与 HTTP 响应解析测试。
 */
class UpdateCheckerTest {

    @Test
    void compareVersions_ordersMajorMinorPatchAndPrerelease() {
        assertTrue(UpdateChecker.compareVersions("0.2.0", "0.1.0") > 0);
        assertTrue(UpdateChecker.compareVersions("1.0.0", "0.9.9") > 0);
        assertTrue(UpdateChecker.compareVersions("0.1.1", "0.1.0") > 0);
        assertTrue(UpdateChecker.compareVersions("0.1.0", "0.1.0-beta.1") > 0);
        assertTrue(UpdateChecker.compareVersions("0.1.0-beta.2", "0.1.0-beta.1") > 0);
        assertTrue(UpdateChecker.compareVersions("0.1.0-beta.10", "0.1.0-beta.2") > 0);
        assertTrue(UpdateChecker.compareVersions("0.1.0-beta", "0.1.0-alpha") > 0);
        assertEquals(0, UpdateChecker.compareVersions("v0.1.0", "0.1.0"));
        assertEquals(0, UpdateChecker.compareVersions("0.1.0+build.7", "0.1.0"));
        assertTrue(UpdateChecker.isNewer("v0.2.0", "0.1.0"));
        assertTrue(!UpdateChecker.isNewer("0.1.0", "0.1.0"));
    }

    @Test
    void check_returnsUpdateAvailableWithReleaseMetadata() throws Exception {
        try (StubEsServer server = StubEsServer.start()) {
            server.respondFixed(200, """
                    {
                      "tag_name": "v0.2.0",
                      "html_url": "https://github.com/nickiilord/elastic-panel/releases/tag/v0.2.0",
                      "body": "新增查询历史与收藏",
                      "assets": []
                    }
                    """);
            UpdateChecker checker = new UpdateChecker(server.baseUrl() + "/release", "0.1.0");
            UpdateChecker.Result result = checker.check();
            UpdateChecker.UpdateAvailable available = assertInstanceOf(UpdateChecker.UpdateAvailable.class, result);
            assertEquals("v0.2.0", available.latestVersion());
            assertEquals("新增查询历史与收藏", available.releaseNotes());
            assertEquals("https://github.com/nickiilord/elastic-panel/releases/tag/v0.2.0",
                    available.releaseUrl());
            assertEquals(available.releaseUrl(), available.downloadUrl());
            assertEquals("GET", server.requests().getFirst().method());
            assertEquals(AppVersion.USER_AGENT, server.requests().getFirst().header("User-Agent"));
        }
    }

    @Test
    void check_returnsUpToDateWhenCurrentVersionIsNotOlder() throws Exception {
        try (StubEsServer server = StubEsServer.start()) {
            server.respondFixed(200, "{\"tag_name\":\"v0.1.0\",\"html_url\":\"https://example.test/release\"}");
            UpdateChecker checker = new UpdateChecker(server.baseUrl() + "/release", "0.1.0");
            UpdateChecker.UpToDate upToDate = assertInstanceOf(UpdateChecker.UpToDate.class, checker.check());
            assertEquals("0.1.0", upToDate.currentVersion());
        }
    }

    @Test
    void check_fallsBackToReleasePageWhenHtmlUrlIsNotHttp() throws Exception {
        try (StubEsServer server = StubEsServer.start()) {
            server.respondFixed(200, """
                    {
                      "tag_name": "v0.2.0",
                      "html_url": "javascript:alert(1)",
                      "assets": [
                        {"name": "elastic-panel-0.2.0.exe", "browser_download_url": "file:///tmp/app.exe"},
                        {"name": "elastic-panel-0.2.0.msi", "browser_download_url": "ftp://example.test/app.msi"}
                      ]
                    }
                    """);
            UpdateChecker checker = new UpdateChecker(server.baseUrl() + "/release", "0.1.0");
            UpdateChecker.UpdateAvailable available = assertInstanceOf(
                    UpdateChecker.UpdateAvailable.class, checker.check());
            assertEquals(UpdateChecker.DEFAULT_RELEASE_PAGE_URL, available.releaseUrl());
            assertEquals(UpdateChecker.DEFAULT_RELEASE_PAGE_URL, available.downloadUrl());
        }
    }

    @Test
    void check_fallsBackToReleasePageWhenHtmlUrlIsMissing() throws Exception {
        try (StubEsServer server = StubEsServer.start()) {
            server.respondFixed(200, "{\"tag_name\":\"v0.2.0\"}");
            UpdateChecker checker = new UpdateChecker(server.baseUrl() + "/release", "0.1.0");
            UpdateChecker.UpdateAvailable available = assertInstanceOf(
                    UpdateChecker.UpdateAvailable.class, checker.check());
            assertEquals(UpdateChecker.DEFAULT_RELEASE_PAGE_URL, available.releaseUrl());
            assertEquals(UpdateChecker.DEFAULT_RELEASE_PAGE_URL, available.downloadUrl());
        }
    }

    @Test
    void check_ignoresNonHttpDownloadUrlAndUsesReleasePage() throws Exception {
        try (StubEsServer server = StubEsServer.start()) {
            server.respondFixed(200, """
                    {
                      "tag_name": "v0.2.0",
                      "html_url": "https://github.com/nickiilord/elastic-panel/releases/tag/v0.2.0",
                      "assets": [
                        {"name": "elastic-panel-0.2.0.exe", "browser_download_url": "javascript:alert(1)"}
                      ]
                    }
                    """);
            UpdateChecker checker = new UpdateChecker(server.baseUrl() + "/release", "0.1.0");
            UpdateChecker.UpdateAvailable available = assertInstanceOf(
                    UpdateChecker.UpdateAvailable.class, checker.check());
            assertEquals("https://github.com/nickiilord/elastic-panel/releases/tag/v0.2.0",
                    available.releaseUrl());
            assertEquals(available.releaseUrl(), available.downloadUrl());
        }
    }

    @Test
    void check_returnsFriendlyFailureOnHttpError() throws Exception {
        try (StubEsServer server = StubEsServer.start()) {
            server.respondFixed(503, "{}");
            UpdateChecker checker = new UpdateChecker(server.baseUrl() + "/release", "0.1.0");
            UpdateChecker.Failed failed = assertInstanceOf(UpdateChecker.Failed.class, checker.check());
            assertTrue(failed.message().contains("HTTP 503"), failed.message());
        }
    }

    @Test
    void check_returnsFriendlyFailureOnInvalidJsonOrMissingTag() throws Exception {
        try (StubEsServer server = StubEsServer.start()) {
            server.respondFixed(200, "not json");
            UpdateChecker checker = new UpdateChecker(server.baseUrl() + "/release", "0.1.0");
            assertInstanceOf(UpdateChecker.Failed.class, checker.check());

            server.respondFixed(200, "{}");
            assertInstanceOf(UpdateChecker.Failed.class, checker.check());
        }
    }

    @Test
    void check_returnsFriendlyFailureWhenServerIsUnavailable() throws Exception {
        StubEsServer server = StubEsServer.start();
        String url = server.baseUrl() + "/release";
        server.close();
        UpdateChecker checker = new UpdateChecker(url, "0.1.0");
        UpdateChecker.Failed failed = assertInstanceOf(UpdateChecker.Failed.class, checker.check());
        assertTrue(failed.message().contains("暂时无法检查更新"), failed.message());
    }

    @Test
    void resolveUrl_usesSystemPropertyOverride() {
        String previous = System.getProperty(UpdateChecker.UPDATE_URL_PROPERTY);
        try {
            System.setProperty(UpdateChecker.UPDATE_URL_PROPERTY, "http://127.0.0.1:9999/release");
            assertEquals("http://127.0.0.1:9999/release", UpdateChecker.resolveUrl());
        } finally {
            if (previous == null) {
                System.clearProperty(UpdateChecker.UPDATE_URL_PROPERTY);
            } else {
                System.setProperty(UpdateChecker.UPDATE_URL_PROPERTY, previous);
            }
        }
    }
}
