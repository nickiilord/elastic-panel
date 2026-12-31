package com.elasticpanel;

import javafx.application.Platform;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

/**
 * 同一数据目录下的单实例保护。
 *
 * <p>第一个实例在数据目录创建独占文件锁，并监听只绑定本机回环地址的端口。
 * 后续实例检测到锁被占用后，通过本地端口通知已有实例唤起窗口，然后直接退出，
 * 不再创建新的 JavaFX 窗口。</p>
 *
 * <p>锁由操作系统在进程结束时自动释放，因此进程异常退出不会阻止下次启动。</p>
 */
public final class SingleInstance {

    /** 启动前的判定结果。 */
    public enum AcquireResult {
        /** 当前进程持有锁，成为唯一实例。 */
        ACQUIRED,
        /** 已有实例在运行，当前进程应通知它后退出。 */
        ALREADY_RUNNING,
        /** 锁文件不可用，当前进程照常启动，但没有多开保护。 */
        UNPROTECTED
    }

    private static final String LOCK_FILE_NAME = "instance.lock";
    private static final String PORT_FILE_NAME = "instance.port";
    private static final String SHOW_COMMAND = "SHOW";
    private static final String REPLY_OK = "OK";
    private static final String REPLY_BUSY = "BUSY";

    private enum SendResult {
        OK,
        BUSY,
        FAILED
    }
    private static final long WAKE_RETRY_TIMEOUT_MILLIS = 3000;
    private static final long WAKE_RETRY_INTERVAL_MILLIS = 100;

    private static FileChannel lockChannel;
    private static FileLock fileLock;
    private static ServerSocket serverSocket;
    private static Path activePortFile;
    private static boolean ownsLock;

    private static final Object ACTIVATION_LOCK = new Object();
    private static Runnable activationHandler;
    private static boolean pendingActivation;
    private static boolean shuttingDown;

    private SingleInstance() {
    }

    /**
     * 尝试获取指定数据目录的单实例锁，必须在 JavaFX 启动前调用。
     */
    public static AcquireResult acquire(Path dataDir) {
        Objects.requireNonNull(dataDir, "dataDir");
        try {
            Files.createDirectories(dataDir);
        } catch (IOException e) {
            System.err.println("无法创建数据目录，单实例保护不可用：" + e.getMessage());
            return AcquireResult.UNPROTECTED;
        }
        Path lockFile = dataDir.resolve(LOCK_FILE_NAME);
        FileChannel opened = null;
        try {
            opened = FileChannel.open(lockFile, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
            FileLock lock = opened.tryLock();
            if (lock == null) {
                closeChannel(opened);
                return AcquireResult.ALREADY_RUNNING;
            }
            lockChannel = opened;
            fileLock = lock;
        } catch (OverlappingFileLockException _) {
            closeChannel(opened);
            return AcquireResult.ALREADY_RUNNING;
        } catch (IOException e) {
            closeChannel(opened);
            System.err.println("无法获取单实例锁文件，继续启动但无法阻止多开：" + e.getMessage());
            return AcquireResult.UNPROTECTED;
        }
        ownsLock = true;
        startListener(dataDir);
        return AcquireResult.ACQUIRED;
    }

    /**
     * 注册唤起窗口的回调，回调在 JavaFX 应用线程执行。
     * 如果注册前已经收到唤醒请求，注册时立即执行一次。
     */
    public static void onActivate(Runnable handler) {
        Objects.requireNonNull(handler, "handler");
        boolean activateNow;
        synchronized (ACTIVATION_LOCK) {
            activationHandler = handler;
            shuttingDown = false;
            activateNow = pendingActivation;
            pendingActivation = false;
        }
        if (activateNow) {
            handler.run();
        }
    }

    /**
     * 注销唤起窗口的回调，用于窗口关闭后不再响应后续唤起请求。
     */
    public static void clearActivation() {
        synchronized (ACTIVATION_LOCK) {
            activationHandler = null;
            pendingActivation = false;
            shuttingDown = true;
        }
    }

    /**
     * 通知已运行的实例唤起窗口，等待对方确认；已有实例正在关闭或无法连接时返回 false，
     * 由调用方重新竞争实例锁。最多等待 3 秒，以覆盖已有实例仍在启动中的情况。
     */
    public static boolean notifyExisting(Path dataDir) {
        Path portFile = dataDir.resolve(PORT_FILE_NAME);
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(WAKE_RETRY_TIMEOUT_MILLIS);
        while (System.nanoTime() < deadline) {
            int port = readPort(portFile);
            if (port > 0) {
                SendResult sent = sendShow(port);
                if (sent == SendResult.OK) {
                    return true;
                }
                if (sent == SendResult.BUSY) {
                    return false;
                }
            }
            try {
                Thread.sleep(WAKE_RETRY_INTERVAL_MILLIS);
            } catch (InterruptedException _) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return false;
    }

    /**
     * 释放锁和监听端口。锁文件保留在磁盘上，避免删除锁文件引发新的竞争。
     */
    public static void release() {
        clearActivation();
        ServerSocket socket = serverSocket;
        serverSocket = null;
        if (socket != null) {
            try {
                socket.close();
            } catch (IOException _) {
                // 关闭监听失败不影响退出。
            }
        }
        Path portFile = activePortFile;
        activePortFile = null;
        if (portFile != null) {
            try {
                Files.deleteIfExists(portFile);
            } catch (IOException _) {
                // 残留端口文件不影响下次启动，新实例会覆盖它。
            }
        }
        if (!ownsLock) {
            synchronized (ACTIVATION_LOCK) {
                shuttingDown = false;
            }
            return;
        }
        ownsLock = false;
        FileLock lock = fileLock;
        fileLock = null;
        if (lock != null) {
            try {
                lock.release();
            } catch (IOException _) {
                // 进程退出时操作系统仍会释放锁。
            }
        }
        FileChannel channel = lockChannel;
        lockChannel = null;
        closeChannel(channel);
        synchronized (ACTIVATION_LOCK) {
            shuttingDown = false;
        }
    }

    private static void startListener(Path dataDir) {
        Path portFile = dataDir.resolve(PORT_FILE_NAME);
        ServerSocket socket = null;
        try {
            socket = new ServerSocket();
            socket.bind(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0));
            Files.writeString(portFile, Integer.toString(socket.getLocalPort()),
                    StandardCharsets.UTF_8, StandardOpenOption.CREATE,
                    StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
            serverSocket = socket;
            activePortFile = portFile;
            ServerSocket listener = socket;
            Thread.ofVirtual().name("single-instance-listener").start(() -> listen(listener));
        } catch (IOException e) {
            if (socket != null) {
                try {
                    socket.close();
                } catch (IOException _) {
                    // socket 未能启动，无需再关闭。
                }
            }
            try {
                Files.deleteIfExists(portFile);
            } catch (IOException _) {
                // 旧端口文件无法删除时，由锁文件继续保证单实例。
            }
            System.err.println("无法监听窗口唤醒端口，再次启动时不会唤起已有窗口：" + e.getMessage());
        }
    }

    private static void listen(ServerSocket socket) {
        while (!socket.isClosed()) {
            Socket client;
            try {
                client = socket.accept();
            } catch (IOException _) {
                return;
            }
            try (Socket connection = client) {
                connection.setSoTimeout(2000);
                BufferedReader reader = new BufferedReader(
                        new InputStreamReader(connection.getInputStream(), StandardCharsets.UTF_8));
                if (SHOW_COMMAND.equals(reader.readLine())) {
                    boolean accepted = requestActivation();
                    BufferedWriter writer = new BufferedWriter(
                            new OutputStreamWriter(connection.getOutputStream(), StandardCharsets.UTF_8));
                    writer.write(accepted ? REPLY_OK : REPLY_BUSY);
                    writer.newLine();
                    writer.flush();
                }
            } catch (IOException _) {
                // 单个连接异常或超时，不影响后续唤醒请求。
            }
        }
    }

    private static boolean requestActivation() {
        Runnable handler;
        synchronized (ACTIVATION_LOCK) {
            handler = activationHandler;
            if (handler == null) {
                if (shuttingDown) {
                    return false;
                }
                pendingActivation = true;
                return true;
            }
        }
        try {
            Platform.runLater(handler);
            return true;
        } catch (IllegalStateException _) {
            // JavaFX 已停止，本次唤醒请求无需处理。
            return false;
        }
    }

    private static int readPort(Path portFile) {
        try {
            return Integer.parseInt(Files.readString(portFile, StandardCharsets.UTF_8).trim());
        } catch (IOException | NumberFormatException _) {
            return -1;
        }
    }

    private static SendResult sendShow(int port) {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(InetAddress.getLoopbackAddress(), port), 500);
            socket.setSoTimeout(1000);
            socket.getOutputStream().write((SHOW_COMMAND + "\n").getBytes(StandardCharsets.UTF_8));
            socket.getOutputStream().flush();
            BufferedReader reader = new BufferedReader(
                    new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
            String reply = reader.readLine();
            if (REPLY_OK.equals(reply)) {
                return SendResult.OK;
            }
            if (REPLY_BUSY.equals(reply)) {
                return SendResult.BUSY;
            }
            return SendResult.FAILED;
        } catch (IOException _) {
            return SendResult.FAILED;
        }
    }

    private static void closeChannel(FileChannel channel) {
        if (channel == null) {
            return;
        }
        try {
            channel.close();
        } catch (IOException _) {
            // 关闭失败时由进程退出兜底。
        }
    }
}
