package com.elasticpanel.ui.dialog;

import com.elasticpanel.core.model.DataSourceConfig;

/**
 * 数据源表单校验结果。
 */
public sealed interface ValidationResult permits ValidationResult.Valid, ValidationResult.Invalid {

    record Valid(DataSourceConfig config) implements ValidationResult {
    }

    /**
     * @param message  面向用户的错误信息
     * @param advanced 错误是否位于“高级选项”中，界面可据此自动展开该区域
     */
    record Invalid(String message, boolean advanced) implements ValidationResult {
        public Invalid(String message) {
            this(message, false);
        }
    }
}
