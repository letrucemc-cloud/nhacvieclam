package com.nhacviec.app;

import android.content.Context;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.file.Files;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.*;

/** Kho dữ liệu, cùng định dạng với data.json của bản PC để đồng bộ/gộp được. */
class Store {
    static final Store I = new Store();
    static final DateTimeFormatter HM = DateTimeFormatter.ofPattern("HH:mm");
    private File file;
    private JSONObject data = new JSONObject();

    // ---------- tiện ích JSON (bỏ checked exception)
    static void put(JSONObject o, String k, Object v) { try { o.put(k, v); } catch (JSONException e) { } }
    static void setAt(JSONArray a, int i, Object v) { try { a.put(i, v); } catch (JSONException e) { } }
    static JSONObject copy(JSONObject o) { try { return new JSONObject(o.toString()); } catch (Exception e) { return new JSONObject(); } }
    static JSONObject obj(Object... kv) {
        JSONObject o = new JSONObject();
        for (int i = 0; i + 1 < kv.length; i += 2) put(o, (String) kv[i], kv[i + 1]);
        return o;
    }
    static double now() { return System.currentTimeMillis() / 1000.0; }
    static int indexOf(JSONArray a, String key, String val) {
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o != null && val.equals(o.optString(key))) return i;
        }
        return -1;
    }

    // ---------- nạp / lưu
    synchronized void init(Context c) {
        if (file != null) return;
        file = new File(c.getFilesDir(), "data.json");
        try {
            if (file.exists()) data = new JSONObject(new String(Files.readAllBytes(file.toPath()), "UTF-8"));
        } catch (Exception e) {
            file.renameTo(new File(file.getPath() + ".hong"));
            data = new JSONObject();
        }
        if (data.optJSONArray("tasks") == null) put(data, "tasks", new JSONArray());
        if (data.optJSONObject("days") == null) put(data, "days", new JSONObject());
    }

    private void save() {
        try {
            File tmp = new File(file.getPath() + ".tmp");
            try (FileOutputStream o = new FileOutputStream(tmp)) { o.write(data.toString().getBytes("UTF-8")); }
            tmp.renameTo(file);
        } catch (Exception e) { }
    }

    private JSONArray tasksArr() { return data.optJSONArray("tasks"); }
    private JSONObject days() { return data.optJSONObject("days"); }

    private JSONObject day(String ds, boolean create) {
        JSONObject r = days().optJSONObject(ds);
        if (r == null && create) {
            r = obj("items", new JSONArray(), "note", "");
            put(days(), ds, r);
        }
        return r;
    }

    static boolean applies(JSONObject t, LocalDate d) {
        if ("once".equals(t.optString("mode"))) return d.toString().equals(t.optString("date"));
        JSONArray w = t.optJSONArray("weekdays");
        if (w == null) return true;
        int wd = d.getDayOfWeek().getValue() - 1;
        for (int i = 0; i < w.length(); i++) if (w.optInt(i, -1) == wd) return true;
        return false;
    }

    private void sortItems(JSONObject rec) {
        JSONArray a = rec.optJSONArray("items");
        if (a == null) return;
        List<JSONObject> l = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) if (a.optJSONObject(i) != null) l.add(a.optJSONObject(i));
        Collections.sort(l, (x, y) -> x.optString("time").compareTo(y.optString("time")));
        JSONArray n = new JSONArray();
        for (JSONObject o : l) n.put(o);
        put(rec, "items", n);
    }

    /** Tạo/cập nhật danh sách việc của ngày d (dùng cho hôm nay). */
    /** Việc "một lần" của ngày cũ mà chưa xong -> tự tạo bản sao mới cho hôm nay. */
    private void rollOver(LocalDate today) {
        JSONArray ta = tasksArr();
        int n = ta.length();
        boolean ch = false;
        for (int i = 0; i < n; i++) {
            JSONObject t = ta.optJSONObject(i);
            if (t == null || t.optBoolean("deleted") || t.optBoolean("rolled")
                    || !"once".equals(t.optString("mode"))) continue;
            LocalDate od;
            try { od = LocalDate.parse(t.optString("date")); } catch (Exception e) { continue; }
            if (!od.isBefore(today)) continue;
            String id = t.optString("id");
            boolean done = false;
            JSONObject rec = day(od.toString(), false);
            JSONArray a = rec == null ? null : rec.optJSONArray("items");
            for (int k = 0; a != null && k < a.length(); k++) {
                JSONObject it = a.optJSONObject(k);
                if (it != null && id.equals(it.optString("tid")) && (it.optBoolean("done") || it.optBoolean("deleted")))
                    done = true;
            }
            if (done) continue;
            put(t, "rolled", true);
            put(t, "deleted", true);   // bỏ bản cũ khỏi danh sách việc, chỉ giữ bản +N
            put(t, "ts", now());
            ch = true;
            int p = id.indexOf("_r");
            String nid = (p > 0 ? id.substring(0, p) : id) + "_r" + today;
            if (indexOf(ta, "id", nid) >= 0) continue;
            // đếm số ngày đã bỏ qua: "Việc" -> "Việc +1" -> "Việc +2" ...
            Matcher mt = Pattern.compile("^(.*?)\\s*\\+(\\d+)$").matcher(t.optString("title").trim());
            String baseTitle = t.optString("title").trim();
            int count = 0;
            if (mt.matches()) { baseTitle = mt.group(1); count = Integer.parseInt(mt.group(2)); }
            count += (int) Math.max(1, ChronoUnit.DAYS.between(od, today));
            ta.put(obj("id", nid, "title", baseTitle + " +" + count, "time", t.optString("time"),
                    "mode", "once", "date", today.toString(), "ts", now()));
        }
        if (ch) save();
    }

    private JSONObject ensureDay(LocalDate d) {
        if (d.equals(LocalDate.now())) rollOver(d);
        JSONObject rec = day(d.toString(), true);
        JSONArray items = rec.optJSONArray("items");
        if (items == null) { items = new JSONArray(); put(rec, "items", items); }
        Map<String, JSONObject> tm = new HashMap<>();
        JSONArray ta = tasksArr();
        for (int i = 0; i < ta.length(); i++) {
            JSONObject t = ta.optJSONObject(i);
            if (t != null) tm.put(t.optString("id"), t);
        }
        Set<String> have = new HashSet<>();
        for (int i = 0; i < items.length(); i++) have.add(items.optJSONObject(i).optString("tid"));
        boolean ch = false;
        for (JSONObject t : tm.values()) {
            if (!t.optBoolean("deleted") && !have.contains(t.optString("id")) && applies(t, d)) {
                items.put(obj("tid", t.optString("id"), "title", t.optString("title"), "time", t.optString("time"),
                        "done", false, "done_at", JSONObject.NULL, "notified", false, "ts", 0));
                ch = true;
            }
        }
        for (int i = 0; i < items.length(); i++) {
            JSONObject it = items.optJSONObject(i);
            if (it.optBoolean("deleted") || it.optBoolean("done")) continue;
            JSONObject t = tm.get(it.optString("tid"));
            if (t == null) continue;
            if (t.optBoolean("deleted") || !applies(t, d)) {
                put(it, "deleted", true);
                ch = true;
            } else if (!it.optString("title").equals(t.optString("title")) || !it.optString("time").equals(t.optString("time"))) {
                if (!it.optString("time").equals(t.optString("time"))) put(it, "notified", false);
                put(it, "title", t.optString("title"));
                put(it, "time", t.optString("time"));
                ch = true;
            }
        }
        if (ch) { sortItems(rec); save(); }
        return rec;
    }

    private void addLive(List<JSONObject> out, JSONObject rec) {
        JSONArray a = rec.optJSONArray("items");
        if (a == null) return;
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o != null && !o.optBoolean("deleted")) {
                JSONObject c = copy(o);
                put(c, "mode", modeOf(o.optString("tid")));
                out.add(c);
            }
        }
    }

    private String modeOf(String tid) {
        JSONArray ta = tasksArr();
        int i = indexOf(ta, "id", tid);
        return i >= 0 && "once".equals(ta.optJSONObject(i).optString("mode")) ? "once" : "week";
    }

    // ---------- đọc cho giao diện (luôn trả bản sao)
    synchronized List<JSONObject> itemsFor(LocalDate d, LocalDate today) {
        List<JSONObject> out = new ArrayList<>();
        if (d.equals(today)) {
            addLive(out, ensureDay(d));
        } else if (d.isBefore(today)) {
            JSONObject r = day(d.toString(), false);
            if (r != null) addLive(out, r);
        } else {
            JSONArray ta = tasksArr();
            for (int i = 0; i < ta.length(); i++) {
                JSONObject t = ta.optJSONObject(i);
                if (t != null && !t.optBoolean("deleted") && applies(t, d))
                    out.add(obj("tid", t.optString("id"), "title", t.optString("title"),
                            "time", t.optString("time"), "done", false,
                            "mode", "once".equals(t.optString("mode")) ? "once" : "week"));
            }
            Collections.sort(out, (x, y) -> x.optString("time").compareTo(y.optString("time")));
        }
        return out;
    }

    /** 0 = không có việc, 1 = xong hết, 2 = hôm nay còn việc, 3 = ngày đã qua còn việc chưa làm */
    synchronized int dayStatus(LocalDate d, LocalDate today) {
        if (d.isAfter(today)) return 0;
        JSONObject r = d.equals(today) ? ensureDay(d) : day(d.toString(), false);
        if (r == null) return 0;
        JSONArray a = r.optJSONArray("items");
        int n = 0, done = 0;
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null || o.optBoolean("deleted")) continue;
            n++;
            if (o.optBoolean("done")) done++;
        }
        if (n == 0) return 0;
        if (done == n) return 1;
        return d.equals(today) ? 2 : 3;
    }

    synchronized String getNote(String ds) {
        JSONObject r = days().optJSONObject(ds);
        return r == null ? "" : r.optString("note", "");
    }

    synchronized List<JSONObject> tasks() {
        List<JSONObject> out = new ArrayList<>();
        JSONArray ta = tasksArr();
        for (int i = 0; i < ta.length(); i++) {
            JSONObject t = ta.optJSONObject(i);
            if (t == null || t.optBoolean("deleted")) continue;
            if ("once".equals(t.optString("mode")) && t.optString("date").compareTo(LocalDate.now().toString()) < 0) continue;
            out.add(copy(t));
        }
        Collections.sort(out, (x, y) -> x.optString("time").compareTo(y.optString("time")));
        return out;
    }

    /** Toàn bộ việc nhắc từ trước đến nay, kể cả đã xóa; việc một lần kèm trạng thái xong/chưa. */
    synchronized List<JSONObject> allTasks() {
        List<JSONObject> out = new ArrayList<>();
        JSONArray ta = tasksArr();
        String today = LocalDate.now().toString();
        for (int i = 0; i < ta.length(); i++) {
            JSONObject t = ta.optJSONObject(i);
            if (t == null) continue;
            JSONObject c = copy(t);
            if ("once".equals(t.optString("mode"))) {
                String ds = t.optString("date"), st = "";
                JSONObject rec = day(ds, false);
                JSONArray a = rec == null ? null : rec.optJSONArray("items");
                for (int k = 0; a != null && k < a.length(); k++) {
                    JSONObject it = a.optJSONObject(k);
                    if (it != null && t.optString("id").equals(it.optString("tid")) && it.optBoolean("done")) {
                        st = "done";
                        put(c, "done_at", it.isNull("done_at") ? "" : it.optString("done_at"));
                    }
                }
                if (st.isEmpty() && ds.compareTo(today) < 0) st = "undone";
                put(c, "status", st);
            }
            out.add(c);
        }
        return out;
    }

    /** Việc nhắc áp dụng cho đúng ngày d. */
    synchronized List<JSONObject> tasksFor(LocalDate d) {
        List<JSONObject> out = new ArrayList<>();
        JSONArray ta = tasksArr();
        for (int i = 0; i < ta.length(); i++) {
            JSONObject t = ta.optJSONObject(i);
            if (t != null && !t.optBoolean("deleted") && applies(t, d)) out.add(copy(t));
        }
        Collections.sort(out, (x, y) -> x.optString("time").compareTo(y.optString("time")));
        return out;
    }

    // ---------- ghi
    synchronized boolean tick(String ds, String tid, boolean done) {
        JSONObject r = day(ds, false);
        if (r == null) return false;
        JSONArray a = r.optJSONArray("items");
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject it = a.optJSONObject(i);
            if (it != null && tid.equals(it.optString("tid")) && !it.optBoolean("deleted")) {
                put(it, "done", done);
                if (!done) { put(it, "notified", false); put(it, "alert_at", 0); }
                put(it, "done_at", done ? (Object) LocalTime.now().format(HM) : JSONObject.NULL);
                put(it, "ts", now());
                save();
                return true;
            }
        }
        return false;
    }

    synchronized void setNote(String ds, String text) {
        JSONObject r = day(ds, true);
        put(r, "note", text);
        put(r, "note_ts", now());
        save();
    }

    synchronized void saveTask(JSONObject n) {
        put(n, "ts", now());
        JSONArray ta = tasksArr();
        int idx = indexOf(ta, "id", n.optString("id"));
        if (idx < 0) ta.put(n); else setAt(ta, idx, n);
        save();
        ensureDay(LocalDate.now());
    }

    synchronized void deleteTask(String id) {
        JSONArray ta = tasksArr();
        int idx = indexOf(ta, "id", id);
        if (idx < 0) return;
        JSONObject t = ta.optJSONObject(idx);
        put(t, "deleted", true);
        put(t, "ts", now());
        save();
        ensureDay(LocalDate.now());
    }

    // ---------- nhắc việc (cho service)
    synchronized List<JSONObject> takeDue(String hm) {
        List<JSONObject> out = new ArrayList<>();
        JSONArray a = ensureDay(LocalDate.now()).optJSONArray("items");
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject it = a.optJSONObject(i);
            if (!it.optBoolean("deleted") && !it.optBoolean("done") && !it.optBoolean("notified")
                    && it.optString("time").compareTo(hm) <= 0) {
                put(it, "notified", true);
                put(it, "alert_at", (double) System.currentTimeMillis());
                out.add(copy(it));
            }
        }
        if (!out.isEmpty()) save();
        return out;
    }

    /** Việc đã đến giờ, chưa xong, lần báo gần nhất cách đây >= everyMs. */
    synchronized List<JSONObject> takeRepeat(String hm, long everyMs) {
        List<JSONObject> out = new ArrayList<>();
        double nowMs = System.currentTimeMillis();
        JSONArray a = ensureDay(LocalDate.now()).optJSONArray("items");
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject it = a.optJSONObject(i);
            if (!it.optBoolean("deleted") && !it.optBoolean("done") && it.optBoolean("notified")
                    && it.optString("time").compareTo(hm) <= 0
                    && nowMs - it.optDouble("alert_at", 0) >= everyMs) {
                put(it, "alert_at", nowMs);
                out.add(copy(it));
            }
        }
        if (!out.isEmpty()) save();
        return out;
    }

    /** Tất cả việc hôm nay đã đến giờ mà chưa làm xong (theo giờ tăng dần). */
    synchronized List<JSONObject> pendingDue(String hm) {
        List<JSONObject> out = new ArrayList<>();
        JSONArray a = ensureDay(LocalDate.now()).optJSONArray("items");
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject it = a.optJSONObject(i);
            if (!it.optBoolean("deleted") && !it.optBoolean("done") && it.optString("time").compareTo(hm) <= 0)
                out.add(copy(it));
        }
        return out;
    }

    synchronized List<String> doneToday() {
        List<String> out = new ArrayList<>();
        JSONArray a = ensureDay(LocalDate.now()).optJSONArray("items");
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject it = a.optJSONObject(i);
            if (it.optBoolean("done") || it.optBoolean("deleted")) out.add(it.optString("tid"));
        }
        return out;
    }

    // ---------- đồng bộ (giống bản PC)
    synchronized JSONObject snapshot() {
        JSONObject d = copy(data);
        JSONObject days = d.optJSONObject("days");
        Iterator<String> k = days.keys();
        while (k.hasNext()) {
            JSONArray a = days.optJSONObject(k.next()).optJSONArray("items");
            for (int i = 0; a != null && i < a.length(); i++) { a.optJSONObject(i).remove("notified"); a.optJSONObject(i).remove("alert_at"); }
        }
        return d;
    }

    synchronized JSONObject phoneState() {
        LocalDate t = LocalDate.now();
        JSONObject r = ensureDay(t);
        JSONArray items = new JSONArray();
        JSONArray a = r.optJSONArray("items");
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o.optBoolean("deleted")) continue;
            items.put(obj("tid", o.optString("tid"), "title", o.optString("title"), "time", o.optString("time"),
                    "done", o.optBoolean("done"), "done_at", o.isNull("done_at") ? JSONObject.NULL : o.optString("done_at")));
        }
        return obj("date", t.toString(), "items", items, "note", r.optString("note", ""));
    }

    synchronized boolean merge(JSONObject remote) {
        boolean ch = false;
        JSONArray lt = tasksArr();
        JSONArray rt = remote.optJSONArray("tasks");
        for (int i = 0; rt != null && i < rt.length(); i++) {
            JSONObject r = rt.optJSONObject(i);
            if (r == null || r.optString("id").isEmpty()) continue;
            int idx = indexOf(lt, "id", r.optString("id"));
            if (idx < 0) { lt.put(copy(r)); ch = true; }
            else if (r.optDouble("ts", 0) > lt.optJSONObject(idx).optDouble("ts", 0)) { setAt(lt, idx, copy(r)); ch = true; }
        }
        JSONObject rd = remote.optJSONObject("days");
        if (rd != null) {
            Iterator<String> keys = rd.keys();
            while (keys.hasNext()) {
                String ds = keys.next();
                JSONObject d = rd.optJSONObject(ds);
                if (d == null) continue;
                JSONArray ritems = d.optJSONArray("items");
                String note = d.optString("note", "");
                if ((ritems == null || ritems.length() == 0) && note.isEmpty()) continue;
                JSONObject ld = days().optJSONObject(ds);
                if (ld == null) { ld = obj("items", new JSONArray(), "note", ""); put(days(), ds, ld); ch = true; }
                JSONArray li = ld.optJSONArray("items");
                if (li == null) { li = new JSONArray(); put(ld, "items", li); }
                for (int i = 0; ritems != null && i < ritems.length(); i++) {
                    JSONObject ri = ritems.optJSONObject(i);
                    if (ri == null) continue;
                    int idx = indexOf(li, "tid", ri.optString("tid"));
                    if (idx < 0) {
                        JSONObject n = copy(ri);
                        put(n, "notified", false);
                        li.put(n);
                        ch = true;
                    } else {
                        JSONObject ci = li.optJSONObject(idx);
                        if (ri.optDouble("ts", 0) > ci.optDouble("ts", 0)) {
                            JSONObject n = copy(ri);
                            boolean undone = ci.optBoolean("done") && !ri.optBoolean("done");
                            put(n, "notified", undone ? false : ci.optBoolean("notified", false));
                            put(n, "alert_at", undone ? 0 : ci.optDouble("alert_at", 0));
                            setAt(li, idx, n);
                            ch = true;
                        }
                    }
                }
                sortItems(ld);
                if (d.optDouble("note_ts", 0) > ld.optDouble("note_ts", 0)) {
                    put(ld, "note", note);
                    put(ld, "note_ts", d.optDouble("note_ts", 0));
                    ch = true;
                }
            }
        }
        if (ch) save();
        return ch;
    }
}
