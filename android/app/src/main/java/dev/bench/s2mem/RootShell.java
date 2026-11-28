package dev.bench.s2mem;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

public final class RootShell {

    private static final String[] CANDIDATES = {
            "su", "/system/xbin/su", "/system/bin/su", "/sbin/su"
    };

    private static String suPath = null;

    public static final class Res {
        public final int rc;
        public final String out;
        public final String err;

        Res(int rc, String out, String err) {
            this.rc = rc;
            this.out = out;
            this.err = err;
        }

        public boolean root() {
            return rc == 0 && out.contains("uid=0");
        }

        public String one() {
            String s = (out.trim() + " " + err.trim()).trim();
            s = s.replace('\n', ' ');
            return s.isEmpty() ? "(empty)" : s;
        }
    }

    /** Runs `<bin> -c id` and returns exit code + streams. */
    static Res probe(String bin) {
        Process p = null;
        try {
            p = new ProcessBuilder(bin, "-c", "id").start();
            final Process fp = p;
            final ByteArrayOutputStream o = new ByteArrayOutputStream();
            final ByteArrayOutputStream e = new ByteArrayOutputStream();
            Thread t = new Thread(() -> {
                try {
                    copy(fp.getInputStream(), o);
                } catch (Exception ignored) {
                }
                try {
                    copy(fp.getErrorStream(), e);
                } catch (Exception ignored) {
                }
            });
            t.setDaemon(true);
            t.start();
            t.join(8000);
            if (t.isAlive()) {
                fp.destroy();
                return new Res(-2, "", "timeout, su hung (waiting for a prompt?)");
            }
            return new Res(fp.exitValue(), o.toString("UTF-8"), e.toString("UTF-8"));
        } catch (Exception ex) {
            if (p != null) {
                p.destroy();
            }
            return new Res(-1, "", ex.getClass().getSimpleName() + ": " + ex.getMessage());
        }
    }

    /** First su binary that actually grants uid=0, else "su". */
    public static synchronized String su() {
        if (suPath != null) {
            return suPath;
        }
        for (String c : CANDIDATES) {
            if (c.startsWith("/") && !new File(c).exists()) {
                continue;
            }
            Res r = probe(c);
            if (r.root()) {
                suPath = c;
                return suPath;
            }
        }
        suPath = "su";
        return suPath;
    }

    public static Process exec(String cmd) throws IOException {
        return new ProcessBuilder(su(), "-c", cmd).start();
    }

    public static String run(String cmd) {
        try {
            Process p = exec(cmd);
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            copy(p.getInputStream(), bo);
            p.waitFor();
            return bo.toString("UTF-8");
        } catch (Exception e) {
            return "";
        }
    }

    public static boolean isRoot() {
        return probe(su()).root();
    }

    /** Root diagnosis for the ROOT CHECK / LOG output. */
    public static String diagnose() {
        StringBuilder sb = new StringBuilder();
        sb.append("abi=").append(android.os.Build.SUPPORTED_ABIS[0])
                .append(" sdk=").append(android.os.Build.VERSION.SDK_INT)
                .append(" uid=").append(android.os.Process.myUid()).append('\n');
        for (String c : CANDIDATES) {
            if (c.startsWith("/") && !new File(c).exists()) {
                sb.append(c).append(" -> missing\n");
                continue;
            }
            Res r = probe(c);
            sb.append(c).append(" rc=").append(r.rc)
                    .append(" -> ").append(r.one()).append('\n');
        }
        sb.append("su()=").append(su());
        return sb.toString();
    }

    static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] b = new byte[8192];
        int n;
        while ((n = in.read(b)) > 0) {
            out.write(b, 0, n);
        }
    }
}
