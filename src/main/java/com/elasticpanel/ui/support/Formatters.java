package com.elasticpanel.ui.support;

import com.elasticpanel.core.util.ByteSizes;

import java.util.Locale;
import java.util.concurrent.CompletionException;

/**
 * 界面文本与数值格式化工具。
 */
public final class Formatters {

    private Formatters() {
    }

    public static String text(Object value) {
        return value == null ? "" : value.toString();
    }

    public static String messageOf(Throwable error) {
        return errorMessage(error);
    }

    /**
     * 解包 CompletionException，返回适合展示的错误消息。
     */
    public static String errorMessage(Throwable error) {
        Throwable cause = error;
        while (cause instanceof CompletionException && cause.getCause() != null) {
            cause = cause.getCause();
        }
        String message = cause.getMessage();
        return message == null || message.isBlank() ? cause.getClass().getSimpleName() : message;
    }

    /**
     * 去掉 EsClient 失败信息中已有的“连接失败：”前缀，供界面统一拼接。
     */
    public static String failureDetail(String message) {
        String detail = text(message).trim();
        if (detail.startsWith("连接失败：")) {
            detail = detail.substring("连接失败：".length()).trim();
        }
        return detail.isEmpty() ? "未知错误" : detail;
    }

    public static String formatCount(long value) {
        return String.format(Locale.US, "%,d", value);
    }

    public static String formatDuration(long millis) {
        return millis < 1000 ? millis + " ms" : String.format(Locale.US, "%.2f s", millis / 1000.0);
    }

    public static String formatBytes(long bytes) {
        return ByteSizes.format(bytes);
    }

    public static String truncate(String text, int maxLength) {
        if (text == null) {
            return "";
        }
        return text.length() <= maxLength ? text : text.substring(0, Math.max(0, maxLength - 1)) + "…";
    }
}
