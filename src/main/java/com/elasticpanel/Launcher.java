package com.elasticpanel;

/**
 * 启动入口。独立于 Application 子类，便于从普通 classpath 启动 JavaFX。
 */
public final class Launcher {

    private Launcher() {
    }

    public static void main(String[] args) {
        App.main(args);
    }
}
