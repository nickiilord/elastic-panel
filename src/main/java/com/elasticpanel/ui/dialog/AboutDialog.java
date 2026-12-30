package com.elasticpanel.ui.dialog;

import com.elasticpanel.AppVersion;
import com.elasticpanel.core.update.UpdateChecker;
import com.elasticpanel.ui.component.Toast;
import com.elasticpanel.ui.support.AppContext;
import com.elasticpanel.ui.support.Formatters;
import com.elasticpanel.ui.support.Icons;
import com.elasticpanel.ui.support.LatestTask;
import com.elasticpanel.ui.support.UiNodes;
import javafx.application.HostServices;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.stage.Window;

/**
 * 关于弹窗：展示版本、运行环境、隐私承诺，并提供手动检查更新。
 */
public final class AboutDialog extends Dialog<Void> {

    private final HostServices hostServices;
    private final LatestTask updateTask;
    private final Button checkButton = UiNodes.button("检查更新", "refresh", "btn-sm");
    private final Button copyDownloadButton = UiNodes.button("复制下载链接", "copy", "btn-sm");
    private final Button openReleaseButton = UiNodes.button("打开下载页", "external", "btn-sm");
    private final Label updateStatus = UiNodes.label("", "muted", "about-update-status");

    private String downloadUrl;
    private String releaseUrl;

    public AboutDialog(Window owner, AppContext context, HostServices hostServices) {
        this.hostServices = hostServices;
        this.updateTask = new LatestTask(context.executor());
        UiNodes.styleDialog(this, owner, "关于 elastic-panel");
        setResizable(false);
        getDialogPane().getButtonTypes().add(new ButtonType("关闭", ButtonBar.ButtonData.CANCEL_CLOSE));

        var brand = Icons.brandMark(48);
        var title = UiNodes.label("elastic-panel", "about-title");
        var subtitle = UiNodes.label("Elasticsearch 桌面客户端", "about-subtitle");
        var version = UiNodes.label("版本 v" + AppVersion.VERSION, "about-version");
        var runtime = UiNodes.label("运行环境：JDK " + System.getProperty("java.version")
                + " · JavaFX " + javafxVersion(), "about-runtime");
        var description = UiNodes.label(
                "基于 JDK 27 与 JavaFX 27 的 Elasticsearch 桌面客户端，支持数据源管理、索引浏览与只读查询控制台。",
                "about-description");
        description.setWrapText(true);
        var privacy = UiNodes.label(
                "默认零外网请求，仅在主动连接集群或手动检查更新时发起网络通信",
                "about-privacy");
        privacy.setWrapText(true);

        updateStatus.setWrapText(true);
        updateStatus.setMaxWidth(Double.MAX_VALUE);
        UiNodes.setVisibleManaged(copyDownloadButton, false);
        UiNodes.setVisibleManaged(openReleaseButton, false);
        checkButton.setOnAction(_ -> checkForUpdates());
        copyDownloadButton.setOnAction(_ -> copyDownloadUrl());
        openReleaseButton.setOnAction(_ -> openReleasePage());

        var actions = new HBox(8, copyDownloadButton, openReleaseButton);
        actions.setAlignment(Pos.CENTER_LEFT);
        var updateBox = new VBox(8,
                UiNodes.label("版本更新", "section-title"),
                checkButton,
                updateStatus,
                actions);
        updateBox.getStyleClass().add("about-update-box");

        var header = new HBox(12, brand, new VBox(4, title, subtitle, version));
        header.setAlignment(Pos.CENTER_LEFT);
        var root = new VBox(14, header, runtime, description, privacy, updateBox);
        root.getStyleClass().add("about-root");
        root.setPrefWidth(520);
        getDialogPane().setContent(root);

        setOnHidden(_ -> updateTask.cancel());
    }

    private void checkForUpdates() {
        checkButton.setDisable(true);
        updateStatus.setText("正在检查更新…");
        UiNodes.setVisibleManaged(copyDownloadButton, false);
        UiNodes.setVisibleManaged(openReleaseButton, false);
        updateTask.run(() -> new UpdateChecker().check(), result -> {
            checkButton.setDisable(false);
            switch (result) {
                case UpdateChecker.UpdateAvailable(var latest, var notes, var releaseUrl, var downloadUrl) -> {
                    this.releaseUrl = releaseUrl;
                    this.downloadUrl = downloadUrl;
                    String note = notes == null || notes.isBlank() ? "" : "\n" + Formatters.truncate(notes, 300);
                    updateStatus.setText("发现新版本 " + latest + note);
                    UiNodes.setVisibleManaged(copyDownloadButton, true);
                    UiNodes.setVisibleManaged(openReleaseButton, true);
                }
                case UpdateChecker.UpToDate(var current) ->
                        updateStatus.setText("当前已是最新版本 v" + current);
                case UpdateChecker.Failed(var message) -> updateStatus.setText(message);
            }
            resizeToContent();
        }, error -> {
            checkButton.setDisable(false);
            updateStatus.setText("暂时无法检查更新，请稍后再试。");
            resizeToContent();
        });
    }

    private void resizeToContent() {
        Platform.runLater(() -> {
            if (window() instanceof Stage stage) {
                stage.sizeToScene();
            }
        });
    }

    private void copyDownloadUrl() {
        if (downloadUrl == null || downloadUrl.isBlank()) {
            return;
        }
        if (UiNodes.copy(downloadUrl)) {
            Toast.show(window(), "下载链接已复制");
        } else {
            Toast.show(window(), "复制失败，请检查剪贴板权限");
        }
    }

    private void openReleasePage() {
        if (releaseUrl == null || releaseUrl.isBlank()) {
            return;
        }
        if (hostServices == null) {
            Toast.show(window(), "无法打开浏览器");
            return;
        }
        hostServices.showDocument(releaseUrl);
    }

    private static String javafxVersion() {
        String version = System.getProperty("javafx.runtime.version");
        if (version == null || version.isBlank()) {
            version = System.getProperty("javafx.version");
        }
        return version == null || version.isBlank() ? "27" : version;
    }

    private Window window() {
        return getDialogPane().getScene() == null ? null : getDialogPane().getScene().getWindow();
    }
}
