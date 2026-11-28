package dev.bench.s2mem;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Locale;

public class OverlayService extends Service {

    private WindowManager wm;
    private LinearLayout panel;
    private WindowManager.LayoutParams lp;
    private TextView status;
    private TextView countView;
    private TextView addrView;
    private TextView logView;
    private EditText valueInput;
    private Button typeBtn;

    private int type = 0;
    private int startX;
    private int startY;
    private float touchX;
    private float touchY;

    private final Handler ui = new Handler(Looper.getMainLooper());

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        try {
            startFg();
            if (panel == null) {
                build();
            }
        } catch (Throwable e) {
            android.widget.Toast.makeText(this, "overlay fail: " + e,
                    android.widget.Toast.LENGTH_LONG).show();
            stopSelf();
            return START_NOT_STICKY;
        }
        new Thread(() -> {
            boolean ok = Engine.start(this);
            ui.post(() -> {
                setStatus(ok ? "connected" : "fail: " + Engine.err());
                if (!ok) {
                    showLog(true);
                }
            });
        }).start();
        return START_STICKY;
    }

    private void startFg() {
        String ch = "s2mem";
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel c = new NotificationChannel(
                    ch, "s2mem", NotificationManager.IMPORTANCE_MIN);
            ((NotificationManager) getSystemService(NOTIFICATION_SERVICE))
                    .createNotificationChannel(c);
        }
        Notification.Builder nb;
        if (Build.VERSION.SDK_INT >= 26) {
            nb = new Notification.Builder(this, ch);
        } else {
            nb = new Notification.Builder(this);
        }
        Notification n = nb.setContentTitle("s2mem")
                .setSmallIcon(android.R.drawable.ic_menu_view)
                .build();
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(7, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(7, n);
        }
    }

    private int dp(float v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    private void build() {
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);

        panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(10), dp(8), dp(10), dp(10));
        panel.setMinimumWidth(dp(280));

        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xE6101418);
        bg.setCornerRadius(dp(10));
        bg.setStroke(dp(1), 0xFF2A3A44);
        panel.setBackground(bg);

        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = new TextView(this);
        title.setText("s2mem");
        title.setTextColor(0xFF8EF0A0);
        title.setTextSize(14);
        title.setPadding(0, 0, 0, dp(6));
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        titleRow.addView(title, tlp);

        TextView close = new TextView(this);
        close.setText("x");
        close.setTextColor(0xFFFF6B6B);
        close.setTextSize(16);
        close.setPadding(dp(8), 0, dp(8), dp(6));
        close.setOnClickListener(v -> {
            if (panel != null) {
                wm.removeView(panel);
                panel = null;
            }
            stopSelf();
        });
        titleRow.addView(close);

        title.setOnTouchListener((v, e) -> {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    startX = lp.x;
                    startY = lp.y;
                    touchX = e.getRawX();
                    touchY = e.getRawY();
                    return true;
                case MotionEvent.ACTION_MOVE:
                    lp.x = startX + (int) (e.getRawX() - touchX);
                    lp.y = startY + (int) (e.getRawY() - touchY);
                    wm.updateViewLayout(panel, lp);
                    return true;
                default:
                    return false;
            }
        });

        panel.addView(titleRow);

        LinearLayout typeRow = new LinearLayout(this);
        typeRow.setOrientation(LinearLayout.HORIZONTAL);

        typeBtn = mkBtn("DWORD");
        typeBtn.setOnClickListener(v -> {
            type = type == 0 ? 1 : 0;
            typeBtn.setText(type == 0 ? "DWORD" : "FLOAT");
        });
        typeRow.addView(typeBtn, weight());

        Button scan = mkBtn("SCAN");
        scan.setOnClickListener(v -> runScan(false));
        typeRow.addView(scan, weight());

        Button next = mkBtn("NEXT");
        next.setOnClickListener(v -> runScan(true));
        typeRow.addView(next, weight());

        panel.addView(typeRow);

        valueInput = new EditText(this);
        valueInput.setHint("value");
        valueInput.setInputType(InputType.TYPE_CLASS_NUMBER
                | InputType.TYPE_NUMBER_FLAG_DECIMAL
                | InputType.TYPE_NUMBER_FLAG_SIGNED);
        valueInput.setTextColor(Color.WHITE);
        valueInput.setHintTextColor(0xFF667788);
        valueInput.setTextSize(14);
        valueInput.setPadding(dp(8), dp(4), dp(8), dp(4));
        GradientDrawable ib = new GradientDrawable();
        ib.setColor(0xFF1A2228);
        ib.setCornerRadius(dp(6));
        valueInput.setBackground(ib);
        panel.addView(valueInput);

        LinearLayout resRow = new LinearLayout(this);
        resRow.setOrientation(LinearLayout.HORIZONTAL);
        resRow.setGravity(Gravity.CENTER_VERTICAL);

        countView = new TextView(this);
        countView.setText("res 0");
        countView.setTextColor(0xFFCCDDEE);
        countView.setTextSize(12);
        resRow.addView(countView, weight());

        Button prev = mkBtn("<");
        prev.setOnClickListener(v -> {
            Engine.cycle(-1);
            updateResults();
        });
        resRow.addView(prev);

        addrView = new TextView(this);
        addrView.setText("-");
        addrView.setTextColor(0xFF8EF0A0);
        addrView.setTextSize(12);
        addrView.setPadding(dp(6), 0, dp(6), 0);
        resRow.addView(addrView);

        Button nxt = mkBtn(">");
        nxt.setOnClickListener(v -> {
            Engine.cycle(1);
            updateResults();
        });
        resRow.addView(nxt);

        panel.addView(resRow);

        Button write = mkBtn("WRITE");
        write.setOnClickListener(v -> runWrite());
        panel.addView(write, weight());

        LinearLayout diagRow = new LinearLayout(this);
        diagRow.setOrientation(LinearLayout.HORIZONTAL);

        Button retry = mkBtn("RETRY");
        retry.setOnClickListener(v -> {
            setStatus("retrying...");
            new Thread(() -> {
                Engine.stop();
                boolean ok = Engine.start(this);
                ui.post(() -> {
                    setStatus(ok ? "connected" : "fail: " + Engine.err());
                    if (!ok) {
                        showLog(true);
                    }
                });
            }).start();
        });
        diagRow.addView(retry, weight());

        Button logBtn = mkBtn("LOG");
        logBtn.setOnClickListener(v -> showLog(logView.getVisibility() != View.VISIBLE));
        diagRow.addView(logBtn, weight());

        panel.addView(diagRow);

        logView = new TextView(this);
        logView.setTextColor(0xFF99AABB);
        logView.setTextSize(9);
        logView.setMaxLines(14);
        logView.setPadding(0, dp(4), 0, 0);
        logView.setVisibility(View.GONE);
        panel.addView(logView);

        status = new TextView(this);
        status.setText("booting...");
        status.setTextColor(0xFF8899AA);
        status.setTextSize(11);
        status.setPadding(0, dp(4), 0, 0);
        panel.addView(status);

        lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                Build.VERSION.SDK_INT >= 26
                        ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                        : WindowManager.LayoutParams.TYPE_PHONE,
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.x = dp(24);
        lp.y = dp(120);

        wm.addView(panel, lp);
    }

    private LinearLayout.LayoutParams weight() {
        return new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
    }

    private Button mkBtn(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(12);
        b.setAllCaps(false);
        b.setTextColor(0xFFDDE8F0);
        b.setPadding(dp(6), dp(2), dp(6), dp(2));
        GradientDrawable g = new GradientDrawable();
        g.setColor(0xFF1A2228);
        g.setCornerRadius(dp(6));
        g.setStroke(dp(1), 0xFF2A3A44);
        b.setBackground(g);
        return b;
    }

    private long value() {
        String s = valueInput.getText().toString().trim();
        if (s.isEmpty()) {
            return 0;
        }
        if (type == 1) {
            return ((long) Float.floatToIntBits(Float.parseFloat(s))) & 0xffffffffL;
        }
        return Long.parseLong(s) & 0xffffffffL;
    }

    private void runScan(boolean refine) {
        if (!Engine.ok()) {
            setStatus("not connected");
            return;
        }
        final long v;
        try {
            v = value();
        } catch (Exception e) {
            setStatus("bad value");
            return;
        }
        setStatus(refine ? "filtering..." : "scanning...");
        new Thread(() -> {
            try {
                long[] r = refine ? Engine.next(type, v) : Engine.scan(type, v);
                ui.post(() -> {
                    updateResults();
                    setStatus((refine ? "next" : "scan") + ": " + r.length);
                });
            } catch (Exception e) {
                ui.post(() -> setStatus("err " + e));
            }
        }).start();
    }

    private void runWrite() {
        if (!Engine.ok()) {
            setStatus("not connected");
            return;
        }
        final long v;
        try {
            v = value();
        } catch (Exception e) {
            setStatus("bad value");
            return;
        }
        new Thread(() -> {
            try {
                Engine.write(type, v);
                ui.post(() -> setStatus("wrote " + String.format(Locale.US, "0x%X", Engine.selectedAddr())));
            } catch (Exception e) {
                ui.post(() -> setStatus("write err " + e));
            }
        }).start();
    }

    private void updateResults() {
        countView.setText("res " + Engine.count());
        long a = Engine.selectedAddr();
        addrView.setText(a < 0 ? "-" : String.format(Locale.US, "0x%X", a));
    }

    private void setStatus(String s) {
        status.setText(s);
    }

    private void showLog(boolean visible) {
        if (logView == null) {
            return;
        }
        logView.setVisibility(visible ? View.VISIBLE : View.GONE);
        if (visible) {
            String t = Engine.tailLog();
            logView.setText(t.isEmpty() ? "log empty" : t);
        }
    }

    @Override
    public void onDestroy() {
        Engine.stop();
        if (panel != null) {
            try {
                wm.removeView(panel);
            } catch (Exception ignored) {
            }
            panel = null;
        }
        super.onDestroy();
    }
}
