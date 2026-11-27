package dev.bench.s2mem;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

public final class RootShell {

    public static Process exec(String cmd) throws IOException {
        return Runtime.getRuntime().exec(new String[]{"su", "-c", cmd});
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

    static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] b = new byte[8192];
        int n;
        while ((n = in.read(b)) > 0) {
            out.write(b, 0, n);
        }
    }
}
