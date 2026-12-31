package com.elasticpanel;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SingleInstanceTest {

    @TempDir
    Path tempDir;

    @AfterEach
    void releaseLock() {
        SingleInstance.release();
    }

    @Test
    void secondAcquireInSameJvmIsRejected() throws IOException {
        Path dataDir = Files.createDirectory(tempDir.resolve("first"));
        assertEquals(SingleInstance.AcquireResult.ACQUIRED, SingleInstance.acquire(dataDir));
        assertTrue(Files.exists(dataDir.resolve("instance.lock")));
        assertTrue(Files.exists(dataDir.resolve("instance.port")));

        assertEquals(SingleInstance.AcquireResult.ALREADY_RUNNING, SingleInstance.acquire(dataDir));

        SingleInstance.release();
        // 锁文件保留，端口文件在正常退出时清理。
        assertTrue(Files.exists(dataDir.resolve("instance.lock")));
        assertTrue(Files.notExists(dataDir.resolve("instance.port")));
    }

    @Test
    void releaseAllowsRestart() throws IOException {
        Path dataDir = Files.createDirectory(tempDir.resolve("restart"));
        assertEquals(SingleInstance.AcquireResult.ACQUIRED, SingleInstance.acquire(dataDir));
        SingleInstance.release();
        assertEquals(SingleInstance.AcquireResult.ACQUIRED, SingleInstance.acquire(dataDir));
    }

    @Test
    void stalePortFileIsReplaced() throws IOException {
        Path dataDir = Files.createDirectory(tempDir.resolve("stale"));
        Path portFile = dataDir.resolve("instance.port");
        Files.writeString(portFile, "stale", StandardCharsets.UTF_8);

        assertEquals(SingleInstance.AcquireResult.ACQUIRED, SingleInstance.acquire(dataDir));
        String port = Files.readString(portFile, StandardCharsets.UTF_8).trim();
        assertNotEquals("stale", port);
        int parsed = Integer.parseInt(port);
        assertTrue(parsed > 0);
    }
}
