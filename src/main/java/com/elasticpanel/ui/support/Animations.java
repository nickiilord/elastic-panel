package com.elasticpanel.ui.support;

import javafx.animation.FadeTransition;
import javafx.animation.Interpolator;
import javafx.animation.ParallelTransition;
import javafx.animation.ScaleTransition;
import javafx.animation.TranslateTransition;
import javafx.event.EventHandler;
import javafx.scene.Node;
import javafx.scene.control.Dialog;
import javafx.scene.control.DialogEvent;
import javafx.scene.control.DialogPane;
import javafx.util.Duration;

/**
 * 界面过渡动画。所有动画时长较短，避免干扰主要操作。
 */
public final class Animations {

    private Animations() {
    }

    public static void animatePage(Node node) {
        node.setOpacity(0);
        node.setTranslateY(8);
        var fade = new FadeTransition(Duration.millis(180), node);
        fade.setFromValue(0);
        fade.setToValue(1);
        var slide = new TranslateTransition(Duration.millis(180), node);
        slide.setFromY(8);
        slide.setToY(0);
        var transition = new ParallelTransition(fade, slide);
        transition.setInterpolator(Interpolator.EASE_OUT);
        transition.setOnFinished(_ -> {
            node.setOpacity(1);
            node.setTranslateY(0);
        });
        transition.play();
    }

    public static void animateReveal(Node node) {
        node.setOpacity(0);
        node.setTranslateY(-6);
        var fade = new FadeTransition(Duration.millis(160), node);
        fade.setFromValue(0);
        fade.setToValue(1);
        var slide = new TranslateTransition(Duration.millis(160), node);
        slide.setFromY(-6);
        slide.setToY(0);
        var transition = new ParallelTransition(fade, slide);
        transition.setInterpolator(Interpolator.EASE_OUT);
        transition.setOnFinished(_ -> {
            node.setOpacity(1);
            node.setTranslateY(0);
        });
        transition.play();
    }

    public static void animateFade(Node node) {
        node.setOpacity(0);
        var fade = new FadeTransition(Duration.millis(140), node);
        fade.setFromValue(0);
        fade.setToValue(1);
        fade.setInterpolator(Interpolator.EASE_OUT);
        fade.setOnFinished(_ -> node.setOpacity(1));
        fade.play();
    }

    /**
     * 对话框显示动画。保留对话框已有的 onShown 处理逻辑。
     */
    public static void animateDialog(Dialog<?> dialog) {
        EventHandler<DialogEvent> existing = dialog.getOnShown();
        dialog.setOnShown(event -> {
            if (existing != null) {
                existing.handle(event);
            }
            DialogPane pane = dialog.getDialogPane();
            pane.setOpacity(0);
            pane.setScaleX(0.97);
            pane.setScaleY(0.97);
            var fade = new FadeTransition(Duration.millis(160), pane);
            fade.setFromValue(0);
            fade.setToValue(1);
            var scale = new ScaleTransition(Duration.millis(160), pane);
            scale.setFromX(0.97);
            scale.setFromY(0.97);
            scale.setToX(1);
            scale.setToY(1);
            var transition = new ParallelTransition(fade, scale);
            transition.setInterpolator(Interpolator.EASE_OUT);
            transition.setOnFinished(_ -> {
                pane.setOpacity(1);
                pane.setScaleX(1);
                pane.setScaleY(1);
            });
            transition.play();
        });
    }
}
