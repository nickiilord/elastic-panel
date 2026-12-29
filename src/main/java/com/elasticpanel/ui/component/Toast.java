package com.elasticpanel.ui.component;

import com.elasticpanel.ui.support.UiNodes;
import javafx.animation.Animation;
import javafx.animation.FadeTransition;
import javafx.animation.Interpolator;
import javafx.animation.ParallelTransition;
import javafx.animation.PauseTransition;
import javafx.animation.SequentialTransition;
import javafx.animation.TranslateTransition;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.stage.Popup;
import javafx.stage.Window;
import javafx.util.Duration;

/**
 * 非阻塞的轻量提示。新提示会替换旧提示，避免连续操作时重叠。
 */
public final class Toast {

    private static Popup activeToast;
    private static Animation activeToastAnimation;

    private Toast() {
    }

    public static void show(Window owner, String message) {
        if (owner == null) {
            return;
        }
        if (activeToastAnimation != null) {
            activeToastAnimation.stop();
            activeToastAnimation = null;
        }
        if (activeToast != null) {
            activeToast.hide();
            activeToast = null;
        }
        var label = new Label(message);
        label.getStyleClass().add("toast-label");
        label.setOpacity(0);
        label.setTranslateY(8);
        var popup = new Popup();
        popup.setAutoHide(true);
        popup.getContent().add(label);
        popup.show(owner, owner.getX() + owner.getWidth() / 2, owner.getY() + owner.getHeight() - 96);
        Scene popupScene = popup.getScene();
        if (popupScene != null && popupScene.getRoot() != null) {
            popupScene.getStylesheets().add(UiNodes.css());
            var popupRoot = popupScene.getRoot();
            if (!popupRoot.getStyleClass().contains("root")) {
                popupRoot.getStyleClass().add("root");
            }
            popupRoot.getStyleClass().add("toast-root");
        }
        label.applyCss();
        label.layout();
        popup.setX(owner.getX() + (owner.getWidth() - label.getWidth()) / 2);
        Platform.runLater(() -> popup.setX(owner.getX() + (owner.getWidth() - label.getWidth()) / 2));
        activeToast = popup;

        var fadeIn = new FadeTransition(Duration.millis(160), label);
        fadeIn.setFromValue(0);
        fadeIn.setToValue(1);
        var slideIn = new TranslateTransition(Duration.millis(160), label);
        slideIn.setFromY(8);
        slideIn.setToY(0);
        var enter = new ParallelTransition(fadeIn, slideIn);
        enter.setInterpolator(Interpolator.EASE_OUT);
        var stay = new PauseTransition(Duration.millis(2000));
        var fadeOut = new FadeTransition(Duration.millis(160), label);
        fadeOut.setFromValue(1);
        fadeOut.setToValue(0);
        var sequence = new SequentialTransition(enter, stay, fadeOut);
        sequence.setOnFinished(_ -> {
            popup.hide();
            if (activeToast == popup) {
                activeToast = null;
                activeToastAnimation = null;
            }
        });
        activeToastAnimation = sequence;
        sequence.play();
    }
}
