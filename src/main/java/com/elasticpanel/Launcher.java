package com.elasticpanel;

import com.elasticpanel.core.store.DataSourceStore;
import javafx.application.Application;

import java.nio.file.Path;

/**
 * 启动入口。独立于 Application 子类，便于从普通 classpath 启动 JavaFX。
 *
 * <p>启动 JavaFX 前先做单实例检查：同一数据目录已有实例运行时，
 * 通知它把窗口带到前台，然后退出当前进程。</p>
 */
public final class Launcher {

    private Launcher() {
    }

    public static void main(String[] args) {
        Path dataDir = DataSourceStore.defaultStore().dataDir();
        SingleInstance.AcquireResult result = acquireInstance(dataDir);
        if (result == SingleInstance.AcquireResult.ALREADY_RUNNING) {
            return;
        }
        try {
            Application.launch(App.class, args);
        } finally {
            SingleInstance.release();
        }
    }

    /**
     * 尝试成为唯一实例；已有实例正在运行时通知它唤起窗口。
     * 已有实例可能刚好在关闭，此时短暂等待后重新竞争实例锁。
     */
    private static SingleInstance.AcquireResult acquireInstance(Path dataDir) {
        for (int attempt = 0; attempt < 5; attempt++) {
            SingleInstance.AcquireResult result = SingleInstance.acquire(dataDir);
            if (result != SingleInstance.AcquireResult.ALREADY_RUNNING) {
                return result;
            }
            if (SingleInstance.notifyExisting(dataDir)) {
                return result;
            }
            try {
                Thread.sleep(250);
            } catch (InterruptedException _) {
                Thread.currentThread().interrupt();
                return result;
            }
        }
        return SingleInstance.AcquireResult.ALREADY_RUNNING;
    }
}
