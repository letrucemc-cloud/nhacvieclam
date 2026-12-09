package com.nhacviec.app;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.widget.*;
import org.json.JSONArray;
import org.json.JSONObject;

public class MainActivity extends Activity {
    EditText eUrl, eTok;
    TextView tvStatus, tvNote, tvDate;
    LinearLayout list;
    Handler h = new Handler(Looper.getMainLooper());
    boolean resumed;
    String curDate = "";
    Runnable loop = new Runnable() {
        public void run() {
            if (!resumed) return;
            refresh();
            h.postDelayed(this, 5000);
        }
    };

    int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density); }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        SharedPreferences sp = getSharedPreferences("cfg", 0);
        ScrollView sv = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(16), dp(16), dp(16));
        sv.addView(root);

        TextView title = new TextView(this);
        title.setText("NHẮC VIỆC");
        title.setTextSize(22);
        root.addView(title);

        eUrl = new EditText(this);
        eUrl.setHint("http://10.147.17.5:8765");
        eUrl.setSingleLine(true);
        eUrl.setText(sp.getString("url", ""));
        root.addView(eUrl);

        eTok = new EditText(this);
        eTok.setHint("Mã bí mật (token)");
        eTok.setSingleLine(true);
        eTok.setText(sp.getString("token", ""));
        root.addView(eTok);

        Button save = new Button(this);
        save.setText("Lưu & kết nối");
        save.setOnClickListener(v -> saveAndStart());
        root.addView(save);

        tvStatus = new TextView(this);
        tvStatus.setPadding(0, dp(8), 0, dp(8));
        root.addView(tvStatus);

        tvDate = new TextView(this);
        tvDate.setTextSize(18);
        root.addView(tvDate);

        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        root.addView(list);

        tvNote = new TextView(this);
        tvNote.setPadding(0, dp(12), 0, 0);
        root.addView(tvNote);

        setContentView(sv);
        if (Api.configured(this)) startForegroundService(new Intent(this, PollService.class));
    }

    void saveAndStart() {
        getSharedPreferences("cfg", 0).edit()
                .putString("url", eUrl.getText().toString().trim())
                .putString("token", eTok.getText().toString().trim()).apply();
        startForegroundService(new Intent(this, PollService.class));
        PowerManager pm = getSystemService(PowerManager.class);
        if (!pm.isIgnoringBatteryOptimizations(getPackageName())) {
            try {
                startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                        Uri.parse("package:" + getPackageName())));
            } catch (Exception e) { }
        }
        refresh();
    }

    @Override protected void onResume() { super.onResume(); resumed = true; h.post(loop); }
    @Override protected void onPause() { super.onPause(); resumed = false; }

    void refresh() {
        if (!Api.configured(this)) { tvStatus.setText("Nhập địa chỉ PC và mã bí mật."); return; }
        new Thread(() -> {
            try {
                JSONObject s = Api.call(this, "GET", "/api/state", null);
                runOnUiThread(() -> { tvStatus.setText("Đã kết nối PC"); render(s); });
            } catch (Exception e) {
                runOnUiThread(() -> tvStatus.setText("Không kết nối được: " + e.getMessage()));
            }
        }).start();
    }

    void tick(String tid, boolean done) {
        new Thread(() -> {
            try {
                JSONObject body = new JSONObject().put("date", curDate).put("tid", tid).put("done", done);
                JSONObject s = Api.call(this, "POST", "/api/tick", body.toString());
                runOnUiThread(() -> render(s));
            } catch (Exception e) {
                runOnUiThread(() -> tvStatus.setText("Lỗi: " + e.getMessage()));
            }
        }).start();
    }

    void render(JSONObject s) {
        list.removeAllViews();
        curDate = s.optString("date");
        tvDate.setText("Hôm nay " + curDate);
        JSONArray a = s.optJSONArray("items");
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            CheckBox cb = new CheckBox(this);
            cb.setText(o.optString("time") + "   " + o.optString("title"));
            cb.setTextSize(17);
            cb.setChecked(o.optBoolean("done"));
            final String tid = o.optString("tid");
            cb.setOnCheckedChangeListener((v, c) -> tick(tid, c));
            list.addView(cb);
        }
        String note = s.optString("note");
        tvNote.setText(note.isEmpty() ? "" : "Ghi chú: " + note);
    }
}
