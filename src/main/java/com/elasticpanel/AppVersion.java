package com.elasticpanel;

import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;

/**
 * 应用版本信息。版本号由 Maven resource filtering 从 pom.xml 注入，避免多处硬编码。
 */
public final class AppVersion {

    public static final String VERSION = loadVersion();
    public static final String USER_AGENT = "elastic-panel/" + VERSION;

    private AppVersion() {
    }

    private static String loadVersion() {
        var properties = new Properties();
        try (InputStream input = AppVersion.class.getResourceAsStream("/version.properties")) {
            if (input == null) {
                return "dev";
            }
            properties.load(input);
            return properties.getProperty("version", "dev");
        } catch (IOException | RuntimeException _) {
            return "dev";
        }
    }
}
