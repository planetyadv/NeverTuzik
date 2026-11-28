package dev.bench.s2mem;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

public final class RootShell {

    private static final String[] CANDIDATES = {
            "su", "/system/xbin/su", "/system/bin/su", "/sbin/su"
    };

    private static String suPath = null;

    /** Shell command without root, stderr merged. */
    private static String raw(String cmd) {
        try {
            Process p = new ProcessBuilder("sh", "-c", cmd)
                    .redirectErrorStream(true)
                    .start();
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            copy(p.getInputStream(), bo);
            p.waitFor();
            return bo.toString("UTF-8");
        } catch (Exception e) {
            return "";
        }
    }

    /** First su binary that actually grants uid=0, else "su". */
    public static synchronized String su() {
        if (suPath != null) {
            return suPath;
        }
        for (String c : CANDIDATES) {
            if (raw(c + " -c id").contains("uid=0")) {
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
        return run("id").contains("uid=0");
    }

    /** Human readable root diagnosis for the LOG button. */
    public static String diagnose() {
        StringBuilder sb = new StringBuilder();
        sb.append("abi=").append(android.os.Build.SUPPORTED_ABIS[0])
                .append(" sdk=").append(android.os.Build.VERSION.SDK_INT).append('\n');
        for (String c : CANDIDATES) {
            String o = raw(c + " -c id").trim().replace('\n', ' ');
            sb.append(c).append(" -> ").append(o.isEmpty() ? "(no output)" : o).append('\n');
        }
        String which = raw("which su").trim();
        sb.append("which su: ").append(which.isEmpty() ? "(none)" : which).append('\n');
        sb.append("ls: ").append(raw("ls -l /system/xbin/su /system/bin/su /sbin/su 2>&1")
                .trim().replace('\n', ' '));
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
