package dev.bench.s2mem;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

public class MainActivity extends Activity {

    private TextView status;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Crash.install(this);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(40, 72, 40, 32);
        root.setBackgroundColor(Color.parseColor("#101418"));

        status = new TextView(this);
        status.setTextColor(Color.parseColor("#8EF0A0"));
        status.setTextSize(10);
        status.setTextIsSelectable(true);
        status.setText("grant overlay, then start");
        root.addView(status, lp());

        Button grant = new Button(this);
        grant.setText("OVERLAY PERMISSION");
        grant.setOnClickListener(v -> startActivity(new Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:" + getPackageName()))));
        root.addView(grant, lp());

        Button rootCheck = new Button(this);
        rootCheck.setText("ROOT CHECK");
        rootCheck.setOnClickListener(v -> {
            status.setText("checking su...");
            new Thread(() -> {
                String d = RootShell.diagnose();
                runOnUiThread(() -> status.setText(d));
            }).start();
        });
        root.addView(rootCheck, lp());

        Button start = new Button(this);
        start.setText("START");
        start.setOnClickListener(v -> {
            if (!Settings.canDrawOverlays(this)) {
                status.setText("overlay permission not granted");
                return;
            }
            Intent i = new Intent(this, OverlayService.class);
            if (Build.VERSION.SDK_INT >= 26) {
                startForegroundService(i);
            } else {
                startService(i);
            }
            status.setText("overlay started");
        });
        root.addView(start, lp());

        Button stop = new Button(this);
        stop.setText("STOP");
        stop.setOnClickListener(v -> {
            stopService(new Intent(this, OverlayService.class));
            status.setText("stopped");
        });
        root.addView(stop, lp());

        Button log = new Button(this);
        log.setText("SHOW CRASH LOG");
        log.setOnClickListener(v -> {
            String c = Crash.tail(this, 3000);
            status.setText(c.isEmpty() ? "no crash log" : c);
        });
        root.addView(log, lp());

        ScrollView scroll = new ScrollView(this);
        scroll.addView(root);

        setContentView(scroll);

        String c = Crash.tail(this, 800);
        if (!c.isEmpty()) {
            status.setText("last crash:\n" + c);
        }

        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(new String[]{
                    "android.permission.POST_NOTIFICATIONS"}, 1);
        }
    }

    private LinearLayout.LayoutParams lp() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
    }
}
