package dev.bench.s2mem;

import android.content.Context;
import android.os.Build;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

public final class Engine {

    private static final String PKG = "com.axlebolt.standoff2";
    private static final int PORT = 27099;

    private static MemClient client;
    private static long[] results = new long[0];
    private static int selected = -1;
    private static String lastError = "";

    public static synchronized boolean start(Context ctx) {
        if (client != null) {
            return true;
        }
        if (!RootShell.isRoot()) {
            lastError = "no root";
            return false;
        }
        try {
            String dst = deploy(ctx);
            if (dst == null) {
                return false;
            }
            RootShell.run("chmod 755 " + dst);
            RootShell.run("kill $(pidof s2mem) 2>/dev/null");
            RootShell.run("nohup " + dst + " " + PORT + " " + PKG + " >/dev/null 2>&1 &");
            Thread.sleep(800);
            client = new MemClient("127.0.0.1", PORT);
            return true;
        } catch (Exception e) {
            lastError = e.toString();
            return false;
        }
    }

    private static String deploy(Context ctx) {
        String abi = Build.SUPPORTED_ABIS[0];
        String asset = abi.contains("x86") ? "memhelper-x86_64" : "memhelper-arm64";
        try {
            File tmp = new File(ctx.getCacheDir(), "s2mem");
            try (InputStream in = ctx.getAssets().open(asset);
                 OutputStream os = new FileOutputStream(tmp)) {
                RootShell.copy(in, os);
            }
            String dst = "/data/local/tmp/s2mem";
            RootShell.run("cp " + tmp.getAbsolutePath() + " " + dst);
            return dst;
        } catch (Exception e) {
            lastError = e.toString();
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
        return client != null;
    }

    public static synchronized String err() {
        return lastError;
    }
}
