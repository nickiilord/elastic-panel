package com.elasticpanel.ui.dialog;

import com.elasticpanel.core.http.EsUrls;
import com.elasticpanel.core.model.AuthType;
import com.elasticpanel.core.model.ConnectionTestResult;
import com.elasticpanel.core.model.DataSourceConfig;
import com.elasticpanel.ui.component.Toast;
import com.elasticpanel.ui.support.AppContext;
import com.elasticpanel.ui.support.Formatters;
import com.elasticpanel.ui.support.Icons;
import com.elasticpanel.ui.support.LatestTask;
import com.elasticpanel.ui.support.UiNodes;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.event.ActionEvent;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.TitledPane;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * 新建或编辑数据源的表单对话框。调用方通过 {@link #showAndWait()} 获取保存后的配置。
 */
public final class DataSourceDialog extends Dialog<DataSourceConfig> {

    private static final int DEFAULT_TIMEOUT_SECONDS = 15;
    private static final int MIN_TIMEOUT_SECONDS = 1;
    private static final int MAX_TIMEOUT_SECONDS = 120;
    /** 自定义按钮顺序：弹性间隔后依次为取消、测试连接、保存，三个按钮靠右排列。 */
    private static final String BUTTON_ORDER = "+C_U_O";

    private final AppContext context;
    private final DataSourceConfig existing;

    private final TextField nameField = UiNodes.input("例如：本地开发集群");
    private final TextField urlField = UiNodes.input("http://localhost:9200 或 https://es.example.com:9200/prefix");
    private final ComboBox<AuthType> authCombo = new ComboBox<>();

    private final TextField usernameField = UiNodes.input("用户名");
    private final PasswordField passwordField = secretField("密码");
    private final PasswordField tokenField = secretField("Bearer Token");
    private final PasswordField apiKeyField = secretField("API Key（id:key 或已编码值）");
    private final TextArea headersArea = new TextArea();
    private final CheckBox ignoreTlsCheck = new CheckBox("忽略 TLS 证书校验（仅用于自签名证书的测试环境）");
    private final TextField timeoutField = UiNodes.input("15");

    private final VBox basicFields = new VBox(10);
    private final VBox bearerFields = new VBox(10);
    private final VBox apiKeyFields = new VBox(10);

    /** 表单顶部的校验错误提示，可随表单滚动到可见。 */
    private final Label formError = UiNodes.label("", "form-error");
    /** 测试连接的内联结果。 */
    private final Label testResultLabel = UiNodes.label("", "test-result-label");
    private final VBox testResultBox = new VBox(testResultLabel);
    private final ScrollPane formScroll = new ScrollPane();
    private TitledPane advancedPane;

    private final Button testButton;
    private final Button saveButton;

    private final LatestTask testTask;
    /** 保存校验通过后构建的配置，由 resultConverter 返回。 */
    private DataSourceConfig builtConfig;
    /** 最近一次保存校验使用的表单快照，用来判断 builtConfig 是否仍对应表单内容。 */
    private FormSnapshot builtSnapshot;

    /**
     * @param owner    对话框所属窗口，可为 null
     * @param existing 要编辑的数据源；为 null 表示新建
     * @param context  应用上下文，提供共享客户端与统一执行器
     */
    public DataSourceDialog(Window owner, DataSourceConfig existing, AppContext context) {
        this.existing = existing;
        this.context = Objects.requireNonNull(context, "context");
        this.testTask = new LatestTask(context.executor());
        UiNodes.styleDialog(this, owner, existing == null ? "新建数据源" : "编辑数据源");
        setResizable(true);

        ButtonType saveType = new ButtonType("保存", ButtonBar.ButtonData.OK_DONE);
        ButtonType testType = new ButtonType("测试连接", ButtonBar.ButtonData.OTHER);
        ButtonType cancelType = new ButtonType("取消", ButtonBar.ButtonData.CANCEL_CLOSE);
        DialogPane pane = getDialogPane();
        pane.getButtonTypes().setAll(cancelType, testType, saveType);

        testButton = (Button) pane.lookupButton(testType);
        saveButton = (Button) pane.lookupButton(saveType);
        saveButton.setDefaultButton(true);
        testButton.setDefaultButton(false);

        fillFromExisting();
        VBox form = buildForm();
        formScroll.setContent(form);
        formScroll.setFitToWidth(true);
        formScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        formScroll.setVbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        formScroll.setPrefViewportWidth(560);
        formScroll.setPrefViewportHeight(400);
        formScroll.setMaxHeight(Double.MAX_VALUE);
        formScroll.setMinHeight(0);
        formScroll.getStyleClass().add("dialog-form-scroll");
        pane.setContent(formScroll);

        wireAuthVisibility();
        wireActions(saveType);

        // 按钮栏在对话框显示后才进入节点树，因此在场景就绪、显示时各设置一次按钮顺序。
        pane.sceneProperty().addListener((_, _, newScene) -> {
            if (newScene != null) {
                Platform.runLater(this::applyButtonOrder);
            }
        });
        setOnShowing(_ -> {
            // 同一对话框再次显示时恢复按钮状态，并清掉上一次的错误与测试结果。
            testButton.setDisable(false);
            testButton.setText("测试连接");
            clearError();
            UiNodes.setVisibleManaged(testResultBox, false);
            applyButtonOrder();
        });
        setOnShown(_ -> applyButtonOrder());
    }

    private static PasswordField secretField(String prompt) {
        PasswordField field = new PasswordField();
        field.setPromptText(prompt);
        field.getStyleClass().add("input");
        field.setPrefHeight(36);
        return field;
    }

    /**
     * 密码类输入框与“显示/隐藏”切换按钮。明文输入框与密码框共享同一份文本。
     */
    private HBox secretRow(PasswordField passwordField) {
        TextField plainField = new TextField();
        plainField.setPromptText(passwordField.getPromptText());
        plainField.getStyleClass().add("input");
        plainField.setPrefHeight(36);
        plainField.setMaxWidth(Double.MAX_VALUE);
        plainField.setMinWidth(0);
        plainField.textProperty().bindBidirectional(passwordField.textProperty());
        UiNodes.setVisibleManaged(plainField, false);
        passwordField.setMaxWidth(Double.MAX_VALUE);
        passwordField.setMinWidth(0);

        Button toggle = UiNodes.iconButton("eye", "显示密码");
        toggle.setMinSize(36, 36);
        toggle.setPrefSize(36, 36);
        toggle.setOnAction(_ -> {
            boolean showPlain = !plainField.isVisible();
            UiNodes.setVisibleManaged(plainField, showPlain);
            UiNodes.setVisibleManaged(passwordField, !showPlain);
            String iconName = showPlain ? "eye-off" : "eye";
            String tooltip = showPlain ? "隐藏密码" : "显示密码";
            toggle.setGraphic(Icons.icon(iconName, 16, "#475569"));
            toggle.setTooltip(new Tooltip(tooltip));
            toggle.setAccessibleText(tooltip);
        });

        HBox row = new HBox(8, passwordField, plainField, toggle);
        row.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(passwordField, Priority.ALWAYS);
        HBox.setHgrow(plainField, Priority.ALWAYS);
        return row;
    }

    /**
     * 统一设置连接测试结果区域的视觉状态，颜色和边框由 app.css 管理。
     */
    private void setTestResultState(String state) {
        for (String styleClass : new String[]{"success", "error"}) {
            UiNodes.toggleStyleClass(testResultLabel, styleClass, styleClass.equals(state));
            UiNodes.toggleStyleClass(testResultBox, styleClass, styleClass.equals(state));
        }
    }

    // ---------- 表单构建 ----------

    private void fillFromExisting() {
        nameField.setText(existing == null ? "" : Formatters.text(existing.getName()));
        urlField.setText(existing == null ? "" : Formatters.text(existing.getUrl()));
        usernameField.setText(existing == null ? "" : Formatters.text(existing.getUsername()));
        passwordField.setText(existing == null ? "" : Formatters.text(existing.getPassword()));
        tokenField.setText(existing == null ? "" : Formatters.text(existing.getToken()));
        apiKeyField.setText(existing == null ? "" : Formatters.text(existing.getApiKey()));
        ignoreTlsCheck.setSelected(existing != null && existing.isIgnoreTls());

        int timeout = existing == null ? DEFAULT_TIMEOUT_SECONDS : existing.getTimeoutSeconds();
        timeoutField.setText(String.valueOf(timeout));

        if (existing != null && existing.getHeaders() != null) {
            StringBuilder builder = new StringBuilder();
            for (Map.Entry<String, String> entry : existing.getHeaders().entrySet()) {
                if (builder.length() > 0) {
                    builder.append('\n');
                }
                builder.append(entry.getKey()).append(": ").append(Formatters.text(entry.getValue()));
            }
            headersArea.setText(builder.toString());
        }

        AuthType authType = existing == null || existing.getAuthType() == null
                ? AuthType.NONE : existing.getAuthType();
        authCombo.setItems(FXCollections.observableArrayList(AuthType.values()));
        UiNodes.configureEnumCombo(authCombo, AuthType::getLabel);
        authCombo.setValue(authType);
        authCombo.setMaxWidth(Double.MAX_VALUE);
        authCombo.setPrefHeight(36);
    }

    private VBox buildForm() {
        nameField.setMaxWidth(Double.MAX_VALUE);
        urlField.setMaxWidth(Double.MAX_VALUE);
        usernameField.setMaxWidth(Double.MAX_VALUE);
        passwordField.setMaxWidth(Double.MAX_VALUE);
        tokenField.setMaxWidth(Double.MAX_VALUE);
        apiKeyField.setMaxWidth(Double.MAX_VALUE);
        timeoutField.setMaxWidth(Double.MAX_VALUE);

        formError.setWrapText(true);
        formError.setMaxWidth(Double.MAX_VALUE);
        formError.setFocusTraversable(true);
        UiNodes.setVisibleManaged(formError, false);

        testResultLabel.setWrapText(true);
        testResultLabel.setMaxWidth(Double.MAX_VALUE);
        testResultBox.getStyleClass().add("test-result-box");
        UiNodes.setVisibleManaged(testResultBox, false);

        VBox nameGroup = new VBox(6, UiNodes.formLabel("名称"), nameField);
        nameGroup.getStyleClass().add("form-field");

        VBox addressGroup = new VBox(6,
                UiNodes.formLabel("地址"), urlField,
                UiNodes.hint("支持 http 与 https，可包含路径前缀；末尾斜杠会自动去掉。"));
        addressGroup.getStyleClass().add("form-field");

        VBox authGroup = new VBox(6, UiNodes.formLabel("认证方式"), authCombo);
        authGroup.getStyleClass().add("form-field");

        basicFields.getChildren().addAll(
                new VBox(6, UiNodes.formLabel("用户名"), usernameField),
                new VBox(6, UiNodes.formLabel("密码"), secretRow(passwordField)));
        basicFields.getStyleClass().add("form-field");

        bearerFields.getChildren().add(new VBox(6, UiNodes.formLabel("Token"), secretRow(tokenField)));
        bearerFields.getStyleClass().add("form-field");

        apiKeyFields.getChildren().add(
                new VBox(6, UiNodes.formLabel("API Key"), secretRow(apiKeyField),
                        UiNodes.hint("填写 id:key 时会自动进行 Base64 编码；也可直接填写已编码的 API Key。")));
        apiKeyFields.getStyleClass().add("form-field");

        headersArea.setPromptText("每行一个，例如 X-Environment: staging");
        headersArea.setPrefRowCount(3);
        headersArea.setWrapText(false);
        headersArea.getStyleClass().add("input");
        headersArea.setMaxWidth(Double.MAX_VALUE);
        VBox headersGroup = new VBox(6,
                UiNodes.formLabel("自定义请求头"), headersArea,
                UiNodes.hint("每行一个 Key: Value；同名请求头会覆盖默认值。自定义请求头按明文保存，请不要在这里填写密码或令牌。"));
        headersGroup.getStyleClass().add("form-field");

        VBox tlsGroup = new VBox(6,
                UiNodes.formLabel("TLS 证书校验"),
                ignoreTlsCheck,
                UiNodes.hint("开启后将跳过证书与主机名校验，请勿在生产环境随意使用。"));
        tlsGroup.getStyleClass().add("form-field");

        VBox timeoutGroup = new VBox(6,
                UiNodes.formLabel("超时"), timeoutField,
                UiNodes.hint("连接超时，单位秒，范围 1–120。"));
        timeoutGroup.getStyleClass().add("form-field");

        VBox advancedContent = new VBox(12, headersGroup, tlsGroup, timeoutGroup);
        advancedContent.getStyleClass().add("advanced-content");
        advancedPane = new TitledPane("高级选项", advancedContent);
        advancedPane.setExpanded(shouldExpandAdvanced(existing));
        advancedPane.setAnimated(true);
        advancedPane.setMaxWidth(Double.MAX_VALUE);
        advancedPane.getStyleClass().add("advanced-pane");

        VBox root = new VBox(14,
                formError,
                nameGroup,
                addressGroup,
                authGroup,
                basicFields,
                bearerFields,
                apiKeyFields,
                advancedPane,
                testResultBox);
        root.getStyleClass().add("dialog-root");
        root.setPrefWidth(560);
        root.setMinWidth(0);
        root.setMaxWidth(Double.MAX_VALUE);
        return root;
    }

    /**
     * 编辑已有数据源时，如果高级选项中有非默认配置，打开弹窗就展开该区域，方便直接查看。
     */
    private static boolean shouldExpandAdvanced(DataSourceConfig existing) {
        if (existing == null) {
            return false;
        }
        boolean hasHeaders = existing.getHeaders() != null && !existing.getHeaders().isEmpty();
        return hasHeaders || existing.isIgnoreTls() || existing.getTimeoutSeconds() != DEFAULT_TIMEOUT_SECONDS;
    }

    private void applyButtonOrder() {
        Node bar = getDialogPane().lookup(".button-bar");
        if (bar instanceof ButtonBar buttonBar) {
            buttonBar.setButtonOrder(BUTTON_ORDER);
        }
    }

    private void wireAuthVisibility() {
        authCombo.valueProperty().addListener((_, _, value) -> applyAuthVisibility(value));
        applyAuthVisibility(authCombo.getValue());
    }

    private void applyAuthVisibility(AuthType type) {
        AuthType effective = type == null ? AuthType.NONE : type;
        UiNodes.setVisibleManaged(basicFields, effective == AuthType.BASIC);
        UiNodes.setVisibleManaged(bearerFields, effective == AuthType.BEARER);
        UiNodes.setVisibleManaged(apiKeyFields, effective == AuthType.API_KEY);
    }

    // ---------- 校验与配置构建 ----------

    /**
     * 校验表单并构建配置。
     *
     * @param nameFallback 名称允许为空时使用的占位名称，用于“测试连接”；为 null 表示名称必填
     * @return 校验结果；失败时带有中文错误信息
     */
    private ValidationResult validateAndBuild(String nameFallback) {
        String name = Formatters.text(nameField.getText()).trim();
        if (name.isEmpty()) {
            if (nameFallback == null) {
                return new ValidationResult.Invalid("请输入数据源名称");
            }
            name = nameFallback;
        }

        String normalizedUrl;
        try {
            normalizedUrl = EsUrls.normalizeBaseUrl(urlField.getText());
        } catch (IllegalArgumentException e) {
            return new ValidationResult.Invalid("地址无效：" + Formatters.messageOf(e));
        }

        AuthType authType = authCombo.getValue() == null ? AuthType.NONE : authCombo.getValue();
        String username = "";
        String password = "";
        String token = "";
        String apiKey = "";
        switch (authType) {
            case BASIC -> {
                username = Formatters.text(usernameField.getText()).trim();
                if (username.isEmpty()) {
                    return new ValidationResult.Invalid("使用基础认证时请输入用户名");
                }
                password = Formatters.text(passwordField.getText());
            }
            case BEARER -> {
                token = Formatters.text(tokenField.getText()).trim();
                if (token.isEmpty()) {
                    return new ValidationResult.Invalid("使用 Bearer Token 认证时请输入 Token");
                }
            }
            case API_KEY -> {
                apiKey = Formatters.text(apiKeyField.getText()).trim();
                if (apiKey.isEmpty()) {
                    return new ValidationResult.Invalid("使用 API Key 认证时请输入 API Key");
                }
            }
            case NONE -> {
                // 无认证：其余凭据字段保持为空。
            }
        }

        Map<String, String> headers = new LinkedHashMap<>();
        String headersText = headersArea.getText();
        if (headersText != null) {
            // 保留空行，使报错中的行号与用户看到的物理行号一致。
            String[] lines = headersText.split("\\r?\\n", -1);
            for (int i = 0; i < lines.length; i++) {
                String line = lines[i];
                if (line.isBlank()) {
                    continue;
                }
                int colon = line.indexOf(':');
                if (colon < 0) {
                    return new ValidationResult.Invalid(
                            "请求头第 " + (i + 1) + " 行缺少冒号，格式应为 Key: Value", true);
                }
                String key = line.substring(0, colon).trim();
                String value = line.substring(colon + 1).trim();
                if (key.isEmpty()) {
                    return new ValidationResult.Invalid(
                            "请求头第 " + (i + 1) + " 行的名称不能为空", true);
                }
                headers.put(key, value);
            }
        }

        String timeoutText = Formatters.text(timeoutField.getText()).trim();
        int timeout;
        try {
            timeout = Integer.parseInt(timeoutText);
        } catch (NumberFormatException _) {
            return new ValidationResult.Invalid("超时时间必须是 1–120 之间的整数", true);
        }
        if (timeout < MIN_TIMEOUT_SECONDS || timeout > MAX_TIMEOUT_SECONDS) {
            return new ValidationResult.Invalid("超时时间必须在 1–120 秒之间", true);
        }

        DataSourceConfig config = new DataSourceConfig();
        config.setId(existing == null ? null : existing.getId());
        config.setName(name);
        config.setUrl(normalizedUrl);
        config.setAuthType(authType);
        // 只保留当前认证方式对应的凭据，其余字段显式置空，避免保存无用密钥。
        config.setUsername(username);
        config.setPassword(password);
        config.setToken(token);
        config.setApiKey(apiKey);
        config.setHeaders(headers);
        config.setIgnoreTls(ignoreTlsCheck.isSelected());
        config.setTimeoutSeconds(timeout);
        return new ValidationResult.Valid(config);
    }

    /**
     * 表单内容快照。替代拼接分隔符字符串的判断方式，语义更明确。
     */
    private record FormSnapshot(String name, String url, AuthType auth, String username, String password,
                                String token, String apiKey, String headers, boolean ignoreTls, String timeout) {
    }

    private FormSnapshot snapshot() {
        return new FormSnapshot(
                Formatters.text(nameField.getText()),
                Formatters.text(urlField.getText()),
                authCombo.getValue(),
                Formatters.text(usernameField.getText()),
                Formatters.text(passwordField.getText()),
                Formatters.text(tokenField.getText()),
                Formatters.text(apiKeyField.getText()),
                Formatters.text(headersArea.getText()),
                ignoreTlsCheck.isSelected(),
                Formatters.text(timeoutField.getText()));
    }

    // ---------- 按钮行为 ----------

    private void wireActions(ButtonType saveType) {
        // 保存前校验：失败时消费事件，对话框保持打开并显示内联错误。
        saveButton.addEventFilter(ActionEvent.ACTION, event -> {
            clearError();
            switch (validateAndBuild(null)) {
                case ValidationResult.Invalid(var message, var advanced) -> {
                    event.consume();
                    showError(message, advanced);
                }
                case ValidationResult.Valid(var config) -> {
                    builtConfig = config;
                    builtSnapshot = snapshot();
                }
            }
        });

        // 测试连接不关闭对话框：先校验，再在后台线程测试。
        testButton.addEventFilter(ActionEvent.ACTION, event -> {
            event.consume();
            runConnectionTest();
        });

        setResultConverter(button -> {
            if (button == null || button != saveType) {
                return null;
            }
            // 处理以下情况：未经过保存按钮的校验与构建，或者通过键盘修改了表单内容但未重新触发保存。
            if (builtConfig == null || !Objects.equals(builtSnapshot, snapshot())) {
                switch (validateAndBuild(null)) {
                    case ValidationResult.Invalid(_, _) -> {
                        return null;
                    }
                    case ValidationResult.Valid(var config) -> {
                        builtConfig = config;
                        builtSnapshot = snapshot();
                    }
                }
            }
            return builtConfig;
        });

        // 对话框关闭（保存、取消或标题栏关闭）时作废在途测试回调，执行器由 AppContext 统一关闭。
        setOnHidden(_ -> testTask.cancel());
    }

    private void runConnectionTest() {
        clearError();
        DataSourceConfig temporary;
        switch (validateAndBuild("未命名数据源")) {
            case ValidationResult.Invalid(var message, var advanced) -> {
                showError(message, advanced);
                return;
            }
            case ValidationResult.Valid(var config) -> temporary = config;
        }
        FormSnapshot testSnapshot = snapshot();
        testButton.setDisable(true);
        testButton.setText("测试中…");
        setTestResultState("neutral");
        showTestResult("正在测试连接…");

        testTask.run(() -> {
            try {
                ConnectionTestResult result = context.client().testConnection(temporary);
                return result == null
                        ? new ConnectionTestResult(false, "连接失败：返回结果为空", "", "", "", 0L, 0)
                        : result;
            } catch (RuntimeException e) {
                return new ConnectionTestResult(false, "连接失败：" + Formatters.messageOf(e),
                        "", "", "", 0L, 0);
            }
        }, testResult -> {
            if (!Objects.equals(testSnapshot, snapshot())) {
                // 测试期间表单被修改，旧结果不再对应当前配置。
                testButton.setDisable(false);
                testButton.setText("测试连接");
                setTestResultState("neutral");
                showTestResult("测试期间配置已修改，请重新测试");
                return;
            }
            onTestFinished(testResult);
        }, error -> {
            testButton.setDisable(false);
            testButton.setText("测试连接");
            setTestResultState("error");
            showTestResult("连接失败：" + Formatters.messageOf(error));
        });
    }

    /** 测试完成后的界面更新，总是在 FX 线程调用。 */
    private void onTestFinished(ConnectionTestResult result) {
        // 对话框已关闭时不再更新界面。
        if (!isShowing()) {
            return;
        }
        testButton.setDisable(false);
        testButton.setText("测试连接");
        if (result.success()) {
            String detail = "连接成功 · " + Formatters.text(result.clusterName()) + " " + Formatters.text(result.version())
                    + " · " + Formatters.formatDuration(result.durationMs());
            setTestResultState("success");
            showTestResult(detail);
            Toast.show(window(), "连接成功 · " + Formatters.text(result.clusterName()) + " " + Formatters.text(result.version()));
        } else {
            String detailText = Formatters.failureDetail(result.message());
            setTestResultState("error");
            showTestResult("连接失败：" + Formatters.truncate(detailText, 200));
            Toast.show(window(), "连接失败：" + Formatters.truncate(detailText, 80));
        }
    }

    private void showTestResult(String message) {
        testResultLabel.setText(message);
        UiNodes.setVisibleManaged(testResultBox, true);
        // 结果位于表单末尾，显示后滚动到底部使其可见。
        Platform.runLater(() -> formScroll.setVvalue(formScroll.getVmax()));
    }

    private void showError(String message, boolean expandAdvanced) {
        if (expandAdvanced) {
            advancedPane.setExpanded(true);
        }
        formError.setText(message);
        UiNodes.setVisibleManaged(formError, true);
        // 校验失败后将焦点移到错误提示，并滚回表单顶部使其可见。
        Platform.runLater(() -> {
            formError.requestFocus();
            formScroll.setVvalue(0);
        });
    }

    private void clearError() {
        formError.setText("");
        UiNodes.setVisibleManaged(formError, false);
    }

    private Window window() {
        return getDialogPane().getScene() == null ? null : getDialogPane().getScene().getWindow();
    }
}
