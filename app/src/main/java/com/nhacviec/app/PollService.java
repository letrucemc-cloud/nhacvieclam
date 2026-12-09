package com.nhacviec.app;

import android.app.*;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.drawable.Icon;
import android.os.IBinder;
import org.json.JSONArray;
import org.json.JSONObject;
import java.text.SimpleDateFormat;
import java.util.*;

public class PollService extends Service {
    static final String CH_BG = "bg", CH_ALERT = "alert";
    Thread t;
    volatile boolean run;
    String lastStatus = "";
    SharedPreferences sp;
    NotificationManager nm;

    @Override public IBinder onBind(Intent i) { return null; }

    @Override
    public int onStartCommand(Intent in, int flags, int id) {
        sp = getSharedPreferences("cfg", 0);
        nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CH_BG, "Chạy nền", NotificationManager.IMPORTANCE_LOW));
        NotificationChannel a = new NotificationChannel(CH_ALERT, "Nhắc việc", NotificationManager.IMPORTANCE_HIGH);
        a.enableVibration(true);
        nm.createNotificationChannel(a);
        startForeground(1, status("Đang kết nối PC..."));

        if (in != null && "DONE".equals(in.getAction())) {
            final String date = in.getStringExtra("date"), tid = in.getStringExtra("tid");
            new Thread(() -> {
                try {
                    JSONObject b = new JSONObject().put("date", date).put("tid", tid).put("done", true);
                    handle(Api.call(this, "POST", "/api/tick", b.toString()));
                } catch (Exception e) { }
            }).start();
        }
        if (t == null) {
            run = true;
            t = new Thread(this::loop);
            t.start();
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() { run = false; super.onDestroy(); }

    void loop() {
        while (run) {
            try {
                handle(Api.call(this, "GET", "/api/state", null));
                setStatus("Đã kết nối PC • " + new SimpleDateFormat("HH:mm:ss").format(new Date()));
            } catch (Exception e) {
                setStatus("Không kết nối được PC: " + e.getMessage());
            }
            try { Thread.sleep(15000); } catch (InterruptedException e) { }
        }
    }

    void handle(JSONObject s) throws Exception {
        String date = s.getString("date");
        Set<String> sent = new HashSet<>(sp.getStringSet("sent", new HashSet<String>()));
        if (!date.equals(sp.getString("sent_date", ""))) {
            sent.clear();
            sp.edit().putString("sent_date", date).apply();
        }
        String now = new SimpleDateFormat("HH:mm").format(new Date());
        JSONArray arr = s.getJSONArray("items");
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.getJSONObject(i);
            String tid = o.getString("tid"), time = o.getString("time"), title = o.getString("title");
            int nid = 100 + (tid.hashCode() & 0xffff);
            if (o.getBoolean("done")) { nm.cancel(nid); continue; }
            String key = tid + "|" + time;
            if (time.compareTo(now) <= 0 && !sent.contains(key)) {
                sent.add(key);
                alert(nid, date, tid, time, title);
            }
        }
        sp.edit().putStringSet("sent", sent).apply();
    }

    void alert(int nid, String date, String tid, String time, String title) {
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent po = PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_UPDATE_CURRENT);
        Intent d = new Intent(this, PollService.class).setAction("DONE")
                .putExtra("date", date).putExtra("tid", tid);
        PendingIntent pd = PendingIntent.getService(this, nid, d, PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Action act = new Notification.Action.Builder(
                Icon.createWithResource(this, android.R.drawable.checkbox_on_background), "Xong", pd).build();
        Notification n = new Notification.Builder(this, CH_ALERT)
                .setSmallIcon(android.R.drawable.ic_popup_reminder)
                .setContentTitle("⏰ " + time + " - " + title)
                .setContentText("Đến giờ rồi, bấm Xong khi hoàn thành")
                .setContentIntent(po)
                .addAction(act)
                .setOngoing(true)
                .build();
        nm.notify(nid, n);
    }

    Notification status(String text) {
        PendingIntent po = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class),
                PendingIntent.FLAG_UPDATE_CURRENT);
        return new Notification.Builder(this, CH_BG)
                .setSmallIcon(android.R.drawable.ic_popup_reminder)
                .setContentTitle("Nhắc Việc")
                .setContentText(text)
                .setContentIntent(po)
                .setOngoing(true)
                .build();
    }

    void setStatus(String text) {
        if (text.equals(lastStatus)) return;
        lastStatus = text;
        nm.notify(1, status(text));
    }
}
