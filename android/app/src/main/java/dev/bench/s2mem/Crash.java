package dev.bench.s2mem;

import android.content.Context;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileWriter;
import java.io.PrintWriter;
import java.text.SimpleDateFormat;
import java.util.Date;

public final class Crash {

    public static void install(final Context ctx) {
        final Context app = ctx.getApplicationContext();
        final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
            try {
                File f = new File(app.getFilesDir(), "crash.txt");
                try (PrintWriter w = new PrintWriter(new FileWriter(f, true))) {
                    w.println(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date()));
                    w.println("thread=" + t.getName());
                    e.printStackTrace(w);
                    w.println("---");
                }
            } catch (Throwable ignored) {
            }
            if (prev != null) {
                prev.uncaughtException(t, e);
            }
        });
    }

    public static String tail(Context ctx, int max) {
        try {
            File f = new File(ctx.getFilesDir(), "crash.txt");
            if (!f.exists()) {
                return "";
            }
            byte[] b = new byte[(int) f.length()];
            try (FileInputStream in = new FileInputStream(f)) {
                int off = 0;
                while (off < b.length) {
                    int n = in.read(b, off, b.length - off);
                    if (n <= 0) {
                        break;
                    }
                    off += n;
                }
            }
            String s = new String(b, "UTF-8");
            return s.length() > max ? s.substring(s.length() - max) : s;
        } catch (Exception e) {
            return "";
        }
    }

    public static void clear(Context ctx) {
        File f = new File(ctx.getFilesDir(), "crash.txt");
        if (f.exists()) {
            f.delete();
        }
    }
}
