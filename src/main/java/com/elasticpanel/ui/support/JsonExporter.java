package com.elasticpanel.ui.support;

import javafx.application.Platform;
import javafx.stage.FileChooser;
import javafx.stage.Window;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * 统一的 JSON 导出入口：在 FX 线程选择文件，在虚拟线程中格式化并写盘，结果回调 FX 线程。
 */
public final class JsonExporter {

    private JsonExporter() {
    }

    public static void exportJson(Window owner, ExecutorService executor, String title, String initialFileName,
                                  Supplier<String> jsonSupplier, Consumer<String> onSuccess,
                                  Consumer<String> onFailure) {
        Objects.requireNonNull(executor, "executor");
        Objects.requireNonNull(jsonSupplier, "jsonSupplier");
        Objects.requireNonNull(onSuccess, "onSuccess");
        Objects.requireNonNull(onFailure, "onFailure");

        FileChooser chooser = new FileChooser();
        chooser.setTitle(title);
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("JSON 文件", "*.json"));
        chooser.setInitialFileName(initialFileName);
        File selected = chooser.showSaveDialog(owner);
        if (selected == null) {
            return;
        }
        File file = ensureJsonExtension(selected);
        try {
            executor.execute(() -> {
                try {
                    String json = jsonSupplier.get();
                    Files.writeString(file.toPath(), json, StandardCharsets.UTF_8);
                    Platform.runLater(() -> onSuccess.accept(file.getAbsolutePath()));
                } catch (IOException | RuntimeException e) {
                    String message = Formatters.messageOf(e);
                    Platform.runLater(() -> onFailure.accept(message));
                }
            });
        } catch (RuntimeException e) {
            onFailure.accept(Formatters.messageOf(e));
        }
    }

    private static File ensureJsonExtension(File file) {
        String name = file.getName();
        if (name.toLowerCase(Locale.ROOT).endsWith(".json")) {
            return file;
        }
        return new File(file.getParentFile(), name + ".json");
    }
}
