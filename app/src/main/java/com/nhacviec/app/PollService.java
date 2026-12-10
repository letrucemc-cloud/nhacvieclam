package com.nhacviec.app;

import android.app.*;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.drawable.Icon;
import android.os.IBinder;
import org.json.JSONObject;
import java.io.*;
import java.net.ServerSocket;
import java.net.Socket;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/** Chạy nền: nhắc việc đến giờ + đồng bộ với PC (làm máy phụ hoặc làm máy chủ). */
public class PollService extends Service {
    static final String CH_BG = "bg", CH_ALERT = "alert2", CH_REPEAT = "repeat", CH_QUIET = "quiet";
    static volatile String syncStatus = "Đồng bộ: tắt";
    static volatile PollService inst;

    Thread t;
    volatile boolean run;
    String lastShown = "";
    NotificationManager nm;
    ServerSocket ss;
    String srvErr = null;

    /** Gọi khi dữ liệu/cấu hình đổi: đánh thức vòng lặp ngay. */
    static void kick() {
        PollService s = inst;
        if (s != null && s.t != null) s.t.interrupt();
    }

    @Override public IBinder onBind(Intent i) { return null; }

    SharedPreferences cfg() { return getSharedPreferences("cfg", 0); }
    static int nid(String tid) { return 100 + (tid.hashCode() & 0xffff); }

    @Override
    public int onStartCommand(Intent in, int flags, int id) {
        Store.I.init(this);
        inst = this;
        nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CH_BG, "Chạy nền", NotificationManager.IMPORTANCE_LOW));
        long[] pat = {0, 150, 250, 150};  // rung nhẹ 2 lần
        NotificationChannel a = new NotificationChannel(CH_ALERT, "Nhắc việc", NotificationManager.IMPORTANCE_HIGH);
        a.enableVibration(true);
        a.setVibrationPattern(pat);
        nm.createNotificationChannel(a);
        NotificationChannel r = new NotificationChannel(CH_REPEAT, "Nhắc lại mỗi giờ", NotificationManager.IMPORTANCE_HIGH);
        r.enableVibration(true);
        r.setVibrationPattern(pat);
        r.setSound(null, null);
        nm.createNotificationChannel(r);
        nm.createNotificationChannel(new NotificationChannel(CH_QUIET, "Danh sách việc chưa làm", NotificationManager.IMPORTANCE_LOW));
        startForeground(1, status(syncStatus));

        if (in != null && "DONE".equals(in.getAction())) {
            String tid = in.getStringExtra("tid");
            Store.I.tick(in.getStringExtra("date"), tid, true);
            nm.cancel(nid(tid));
        }
        if (t == null) {
            run = true;
            t = new Thread(this::loop);
            t.start();
        } else {
            t.interrupt();
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        run = false;
        stopServer();
        inst = null;
        super.onDestroy();
    }

    // ------------------------------------------------ vòng lặp chính
    void loop() {
        String sig = "";
        while (run) {
            try {
                checkAlerts();  // quét + báo ngay, chưa cần chờ đồng bộ
                SharedPreferences c = cfg();
                String mode = c.getString("mode", "local");
                String port = c.getString("port", "8765");
                String nsig = mode + "|" + port;
                if (!nsig.equals(sig)) {
                    sig = nsig;
                    stopServer();
                    srvErr = null;
                    if (mode.equals("server")) startServer(Integer.parseInt(port));
                }
                if (mode.equals("client")) {
                    syncOnce();
                } else if (mode.equals("server")) {
                    syncStatus = srvErr != null ? "Máy chủ LỖI: " + srvErr : "Máy chủ đang chạy ở cổng " + port;
                } else {
                    syncStatus = "Đồng bộ: tắt";
                }
                checkAlerts();
            } catch (Throwable e) { }
            if (!syncStatus.equals(lastShown)) {
                lastShown = syncStatus;
                nm.notify(1, status(syncStatus));
            }
            try { Thread.sleep(10000); } catch (InterruptedException e) { }
        }
    }

    void syncOnce() {
        try {
            JSONObject r = Api.call(this, "POST", "/api/sync", Store.I.snapshot().toString());
            Store.I.merge(r);
            syncStatus = "Máy phụ: đã đồng bộ lúc " + LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss"));
        } catch (Exception e) {
            String m = e.getMessage() == null ? "" : e.getMessage();
            syncStatus = "Máy phụ: " + (m.startsWith("sai") || m.startsWith("máy chủ") ? m : "không kết nối được PC");
        }
    }

    // ------------------------------------------------ nhắc việc
    void checkAlerts() {
        LocalTime n = LocalTime.now();
        String hm = n.format(Store.HM), date = LocalDate.now().toString();
        List<JSONObject> fresh = Store.I.takeDue(hm);
        boolean hourly = false;
        if (n.getHour() >= 6 && n.getHour() <= 23 && n.getMinute() < 10) {
            String key = date + "-" + n.getHour();
            if (!key.equals(cfg().getString("hourKey", ""))) {
                cfg().edit().putString("hourKey", key).apply();
                hourly = true;
            }
        }
        if (!fresh.isEmpty() || hourly) round(date, hm, fresh);
        for (String tid : Store.I.doneToday()) nm.cancel(nid(tid));
    }

    /** Mỗi lần nhắc: đăng lại tất cả việc chưa làm; chỉ cái đầu tiên kêu/rung, các cái sau im lặng. */
    void round(String date, String hm, List<JSONObject> fresh) {
        final Set<String> nw = new HashSet<>();
        for (JSONObject it : fresh) nw.add(it.optString("tid"));
        List<JSONObject> all = Store.I.pendingDue(hm);
        Collections.sort(all, (a, b) -> Boolean.compare(nw.contains(b.optString("tid")), nw.contains(a.optString("tid"))));
        boolean buzzed = false;
        for (JSONObject it : all) {
            boolean isNew = nw.contains(it.optString("tid"));
            String ch = buzzed ? CH_QUIET : isNew ? CH_ALERT : CH_REPEAT;
            buzzed = true;
            alert(date, it, ch, isNew ? "Đến giờ rồi, bấm Xong khi hoàn thành" : "Chưa làm xong, bấm Xong khi hoàn thành");
        }
    }

    void alert(String date, JSONObject it, String channel, String text) {
        String tid = it.optString("tid");
        int id = nid(tid);
        PendingIntent po = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class),
                PendingIntent.FLAG_UPDATE_CURRENT);
        Intent d = new Intent(this, PollService.class).setAction("DONE")
                .putExtra("date", date).putExtra("tid", tid);
        PendingIntent pd = PendingIntent.getService(this, id, d, PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Action act = new Notification.Action.Builder(
                Icon.createWithResource(this, android.R.drawable.checkbox_on_background), "Xong", pd).build();
        Notification.Builder nb = new Notification.Builder(this, channel)
                .setSmallIcon(android.R.drawable.ic_popup_reminder)
                .setContentTitle("⏰ " + it.optString("time") + " - " + it.optString("title"))
                .setContentText(text)
                .setContentIntent(po)
                .addAction(act)
                .setOngoing(true);
        if (it.optString("title").matches(".*\\+\\d+$")) nb.setColor(0xFFF57C00);
        nm.notify(id, nb.build());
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

    // ------------------------------------------------ điện thoại làm máy chủ (cùng giao thức PC)
    void startServer(int port) {
        try {
            final ServerSocket s = new ServerSocket(port);
            ss = s;
            new Thread(() -> {
                while (!s.isClosed()) {
                    try {
                        final Socket c = s.accept();
                        new Thread(() -> serve(c)).start();
                    } catch (Exception e) { break; }
                }
            }).start();
        } catch (Exception e) {
            srvErr = String.valueOf(e.getMessage());
        }
    }

    void stopServer() {
        try { if (ss != null) ss.close(); } catch (Exception e) { }
        ss = null;
    }

    static String line(InputStream in) throws IOException {
        StringBuilder sb = new StringBuilder();
        int b;
        while ((b = in.read()) >= 0) {
            if (b == '\n') break;
            if (b != '\r') sb.append((char) b);
        }
        return (b < 0 && sb.length() == 0) ? null : sb.toString();
    }

    void serve(Socket c) {
        try {
            c.setSoTimeout(8000);
            InputStream in = new BufferedInputStream(c.getInputStream());
            String first = line(in);
            if (first == null) return;
            String[] p = first.split(" ");
            String method = p[0], path = p.length > 1 ? p[1] : "";
            int len = 0;
            String tok = "", l;
            while ((l = line(in)) != null && !l.isEmpty()) {
                int i = l.indexOf(':');
                if (i < 0) continue;
                String k = l.substring(0, i).trim().toLowerCase(), v = l.substring(i + 1).trim();
                if (k.equals("content-length")) len = Integer.parseInt(v);
                else if (k.equals("x-token")) tok = v;
            }
            byte[] body = new byte[len];
            int off = 0;
            while (off < len) {
                int n = in.read(body, off, len - off);
                if (n < 0) break;
                off += n;
            }
            String token = cfg().getString("token", "");
            int code = 200;
            JSONObject res;
            if (token.isEmpty() || !token.equals(tok)) {
                code = 401;
                res = Store.obj("error", "token");
            } else if (method.equals("GET") && path.startsWith("/api/state")) {
                res = Store.I.phoneState();
            } else if (method.equals("GET") && path.startsWith("/api/ping")) {
                res = Store.obj("ok", true);
            } else if (method.equals("POST") && path.startsWith("/api/sync")) {
                Store.I.merge(new JSONObject(new String(body, "UTF-8")));
                res = Store.I.snapshot();
            } else if (method.equals("POST") && path.startsWith("/api/tick")) {
                JSONObject b = new JSONObject(new String(body, "UTF-8"));
                Store.I.tick(b.optString("date"), b.optString("tid"), b.optBoolean("done", true));
                res = Store.I.phoneState();
            } else {
                code = 404;
                res = new JSONObject();
            }
            byte[] out = res.toString().getBytes("UTF-8");
            String head = "HTTP/1.1 " + code + " X\r\nContent-Type: application/json; charset=utf-8\r\nContent-Length: "
                    + out.length + "\r\nConnection: close\r\n\r\n";
            OutputStream o = c.getOutputStream();
            o.write(head.getBytes("UTF-8"));
            o.write(out);
            o.flush();
        } catch (Exception e) {
        } finally {
            try { c.close(); } catch (Exception e) { }
        }
    }
}
