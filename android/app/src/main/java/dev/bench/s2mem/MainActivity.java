package dev.bench.s2mem;

import android.app.Activity;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.Spinner;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Locale;

public class MainActivity extends Activity {

    private static final String PKG = "com.axlebolt.standoff2";
    private static final int PORT = 27099;

    private final Handler ui = new Handler(Looper.getMainLooper());

    private MemClient client;
    private long[] results = new long[0];
    private int selected = -1;

    private EditText valueInput;
    private Spinner typeSpin;
    private TextView status;
    private ArrayAdapter<String> adapter;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        buildUi();
        new Thread(this::bootstrap).start();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (client == null) {
            new Thread(this::connectOnly).start();
        }
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(24, 48, 24, 24);
        root.setBackgroundColor(Color.parseColor("#101418"));

        status = new TextView(this);
        status.setTextColor(Color.parseColor("#8ef0a0"));
        status.setTextSize(13);
        status.setText("init...");
        root.addView(status);

        typeSpin = new Spinner(this);
        ArrayAdapter<String> ta = new ArrayAdapter<>(
                this, android.R.layout.simple_spinner_dropdown_item,
                new String[]{"DWORD", "FLOAT"});
        typeSpin.setAdapter(ta);
        root.addView(typeSpin);

        valueInput = new EditText(this);
        valueInput.setHint("value");
        valueInput.setInputType(InputType.TYPE_CLASS_NUMBER
                | InputType.TYPE_NUMBER_FLAG_DECIMAL
                | InputType.TYPE_NUMBER_FLAG_SIGNED);
        valueInput.setTextColor(Color.WHITE);
        valueInput.setHintTextColor(Color.GRAY);
        root.addView(valueInput);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        Button scan = new Button(this);
        scan.setText("SCAN");
        Button refine = new Button(this);
        refine.setText("NEXT");
        Button write = new Button(this);
        write.setText("WRITE");
        row.addView(scan);
        row.addView(refine);
        row.addView(write);
        root.addView(row);

        adapter = new ArrayAdapter<>(this, android.R.layout.simple_list_item_1);
        ListView list = new ListView(this);
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, v, pos, id) -> {
            selected = pos;
            log("sel " + fmt(results[pos]));
        });
        root.addView(list, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(root);

        scan.setOnClickListener(v -> doScan(false));
        refine.setOnClickListener(v -> doScan(true));
        write.setOnClickListener(v -> doWrite());
    }

    private void bootstrap() {
        log("root: " + RootShell.isRoot());
        if (!RootShell.isRoot()) {
            log("no root - dead end");
            return;
        }
        try {
            String dst = deploy();
            if (dst == null) {
                return;
            }
            RootShell.run("chmod 755 " + dst);
            RootShell.run("kill $(pidof s2mem) 2>/dev/null");
            RootShell.run("nohup " + dst + " " + PORT + " " + PKG + " >/dev/null 2>&1 &");
            Thread.sleep(800);
            connectOnly();
        } catch (Exception e) {
            log("boot fail " + e);
        }
    }

    private void connectOnly() {
        try {
            if (client != null) {
                return;
            }
            client = new MemClient("127.0.0.1", PORT);
            log("connected pid " + client.pid());
        } catch (Exception e) {
            log("connect fail " + e);
        }
    }

    private String deploy() {
        String abi = Build.SUPPORTED_ABIS[0];
        String asset = abi.contains("x86") ? "memhelper-x86_64" : "memhelper-arm64";
        try {
            File tmp = new File(getCacheDir(), "s2mem");
            try (InputStream in = getAssets().open(asset);
                 OutputStream os = new FileOutputStream(tmp)) {
                RootShell.copy(in, os);
            }
            String dst = "/data/local/tmp/s2mem";
            RootShell.run("cp " + tmp.getAbsolutePath() + " " + dst);
            return dst;
        } catch (Exception e) {
            log("helper asset " + e);
            return null;
        }
    }

    private void doScan(boolean refine) {
        if (client == null) {
            log("not connected");
            return;
        }
        int type = typeSpin.getSelectedItemPosition();
        long val;
        try {
            val = parseValue(type);
        } catch (Exception e) {
            log("bad value");
            return;
        }
        final long[] prev = results;
        new Thread(() -> {
            try {
                long[] r = refine ? client.filter(type, val, prev) : client.scan(type, val);
                results = r;
                selected = -1;
                ui.post(() -> {
                    fillList();
                    log((refine ? "next" : "scan") + ": " + r.length);
                });
            } catch (Exception e) {
                ui.post(() -> log("scan err " + e));
            }
        }).start();
    }

    private void doWrite() {
        if (client == null) {
            log("not connected");
            return;
        }
        if (selected < 0 || selected >= results.length) {
            log("pick a result");
            return;
        }
        int type = typeSpin.getSelectedItemPosition();
        long val;
        try {
            val = parseValue(type);
        } catch (Exception e) {
            log("bad value");
            return;
        }
        long addr = results[selected];
        byte[] b = new byte[4];
        b[0] = (byte) val;
        b[1] = (byte) (val >> 8);
        b[2] = (byte) (val >> 16);
        b[3] = (byte) (val >> 24);
        new Thread(() -> {
            try {
                client.write(addr, b);
                ui.post(() -> log("wrote " + fmt(addr)));
            } catch (Exception e) {
                ui.post(() -> log("write err " + e));
            }
        }).start();
    }

    private long parseValue(int type) {
        String s = valueInput.getText().toString().trim();
        if (type == 1) {
            return ((long) Float.floatToIntBits(Float.parseFloat(s))) & 0xffffffffL;
        }
        return Long.parseLong(s) & 0xffffffffL;
    }

    private void fillList() {
        adapter.clear();
        int cap = Math.min(results.length, 500);
        for (int i = 0; i < cap; i++) {
            adapter.add(fmt(results[i]));
        }
        adapter.notifyDataSetChanged();
    }

    private static String fmt(long a) {
        return String.format(Locale.US, "0x%X", a);
    }

    private void log(String s) {
        ui.post(() -> status.setText(s));
    }
}
