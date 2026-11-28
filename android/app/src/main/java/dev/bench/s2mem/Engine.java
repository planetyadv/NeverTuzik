package dev.bench.s2mem;

import android.content.Context;
import android.os.Build;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;

public final class Engine {

    private static final String PKG = "com.axlebolt.standoff2";

    private static Process proc;
    private static MemClient client;
    private static long[] results = new long[0];
    private static int selected = -1;
    private static String lastError = "";
    private static final StringBuilder log = new StringBuilder();

    public static synchronized boolean start(Context ctx) {
        if (client != null && proc != null && proc.isAlive()) {
            return true;
        }
        stop();
        if (!RootShell.isRoot()) {
            lastError = "no root";
            append("root check failed:");
            append(RootShell.diagnose());
            return false;
        }
        try {
            String dst = deploy(ctx);
            if (dst == null) {
                return false;
            }
            RootShell.run("chmod 755 " + dst);
            proc = RootShell.exec(dst + " " + PKG);
            drain(proc.getErrorStream());
            client = new MemClient(proc.getInputStream(), proc.getOutputStream());
            int pid = client.pid();
            lastError = "";
            append("connected pid " + pid + " via " + RootShell.su());
            return true;
        } catch (Exception e) {
            lastError = e.toString();
            append("start fail: " + e);
            client = null;
            if (proc != null) {
                proc.destroy();
                proc = null;
            }
            return false;
        }
    }

    public static synchronized void stop() {
        try {
            if (client != null) {
                client.close();
            }
        } catch (Exception ignored) {
        }
        client = null;
        if (proc != null) {
            proc.destroy();
            proc = null;
        }
    }

    private static void drain(final InputStream err) {
        Thread t = new Thread(() -> {
            try (BufferedReader r = new BufferedReader(new InputStreamReader(err))) {
                String line;
                while ((line = r.readLine()) != null) {
                    append("helper: " + line);
                }
            } catch (Exception ignored) {
            }
        });
        t.setDaemon(true);
        t.start();
    }

    private static void append(String s) {
        synchronized (log) {
            log.append(s).append('\n');
            if (log.length() > 6000) {
                log.delete(0, log.length() - 6000);
            }
        }
    }

    public static synchronized String tailLog() {
        synchronized (log) {
            return log.toString();
        }
    }

    private static String deploy(Context ctx) {
        String abi = Build.SUPPORTED_ABIS[0];
        String asset;
        switch (abi) {
            case "x86_64":
                asset = "memhelper-x86_64";
                break;
            case "x86":
                asset = "memhelper-x86";
                break;
            case "arm64-v8a":
                asset = "memhelper-arm64";
                break;
            default:
                asset = "memhelper-arm";
                break;
        }
        try {
            File tmp = new File(ctx.getCacheDir(), "s2mem");
            try (InputStream in = ctx.getAssets().open(asset);
                 OutputStream os = new FileOutputStream(tmp)) {
                RootShell.copy(in, os);
            }
            String dst = "/data/local/tmp/s2mem";
            RootShell.run("cp " + tmp.getAbsolutePath() + " " + dst);
            append("deployed " + asset + " (" + abi + ")");
            return dst;
        } catch (Exception e) {
            lastError = e.toString();
            append("deploy fail: " + e);
            return null;
        }
    }

    public static synchronized long[] scan(int type, long value) throws IOException {
        results = client.scan(type, value);
        selected = results.length > 0 ? 0 : -1;
        return results;
    }

    public static synchronized long[] next(int type, long value) throws IOException {
        results = client.filter(type, value, results);
        selected = results.length > 0 ? 0 : -1;
        return results;
    }

    public static synchronized void write(int type, long value) throws IOException {
        if (selected < 0 || selected >= results.length) {
            throw new IOException("no result selected");
        }
        byte[] b = new byte[4];
        b[0] = (byte) value;
        b[1] = (byte) (value >> 8);
        b[2] = (byte) (value >> 16);
        b[3] = (byte) (value >> 24);
        client.write(results[selected], b);
    }

    public static synchronized long selectedAddr() {
        return selected >= 0 && selected < results.length ? results[selected] : -1;
    }

    public static synchronized int count() {
        return results.length;
    }

    public static synchronized void cycle(int d) {
        if (results.length == 0) {
            return;
        }
        selected = (selected + d + results.length) % results.length;
    }

    public static synchronized boolean ok() {
        return client != null && proc != null && proc.isAlive();
    }

    public static synchronized String err() {
        return lastError;
    }
}
