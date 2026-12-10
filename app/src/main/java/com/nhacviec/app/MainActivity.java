package com.nhacviec.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import org.json.JSONArray;
import org.json.JSONObject;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.List;
import java.util.UUID;

public class MainActivity extends Activity {
    static final String[] WD = {"T2", "T3", "T4", "T5", "T6", "T7", "CN"};
    static final DateTimeFormatter DMY = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    static final int MATCH = -1, WRAP = -2;
    static final int BLUE = 0xFF1976D2;
    static final int ORANGE = 0xFFF57C00;

    static boolean isCounter(String title) { return title.trim().matches(".*\\+\\d+$"); }

    final Handler h = new Handler(Looper.getMainLooper());
    SharedPreferences sp;
    TextView title;
    View pageMain, pageCal, pageTasks, pageConn;
    LinearLayout tAll;
    TextView mTaskHdr;
    int page = 0;
    boolean resumed;

    // ---- trang chính
    LocalDate sel = LocalDate.now();
    TextView mTitle;
    LinearLayout mList, mStrip, mTasks;
    EditText eNote;
    String noteDate = "";
    boolean noteSuppress, noteEditing;
    final Runnable saveNoteJob = this::flushNote;

    // ---- lịch tháng
    LocalDate calSel = LocalDate.now();
    YearMonth calMonth = YearMonth.now();
    TextView cTitle, cMonth, cNote;
    LinearLayout cList, cGrid;

    // ---- kết nối
    RadioGroup rg;
    EditText eUrl, ePort, eTok;
    Button btnGen;
    TextView tvConn, tvIp, tvHint;

    final Runnable loop = new Runnable() {
        public void run() {
            if (!resumed) return;
            renderAll();
            h.postDelayed(this, 3000);
        }
    };

    // =============================================================== tiện ích UI
    int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density + 0.5f); }

    TextView tv(String s, int size, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        return t;
    }

    LinearLayout.LayoutParams lp(int w, int hh, float wt) { return new LinearLayout.LayoutParams(w, hh, wt); }

    LinearLayout vbox() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    LinearLayout hbox() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    GradientDrawable bg(int fill, int stroke, int sw) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(6));
        if (sw > 0) g.setStroke(dp(sw), stroke);
        return g;
    }

    Button small(String s, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(13);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(0);
        b.setMinimumHeight(dp(36));
        b.setPadding(dp(10), dp(4), dp(10), dp(4));
        b.setOnClickListener(l);
        return b;
    }

    ScrollView scroll(View child) {
        ScrollView s = new ScrollView(this);
        s.addView(child);
        return s;
    }

    boolean changed(View v, String sig) {
        if (sig.equals(v.getTag())) return false;
        v.setTag(sig);
        return true;
    }

    /** Quét lại ngay và báo thông báo (nếu service đã chết thì tự bật lại). */
    void rescan() { startForegroundService(new Intent(this, PollService.class)); }

    void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    // =============================================================== vòng đời
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Store.I.init(this);
        sp = getSharedPreferences("cfg", 0);
        startForegroundService(new Intent(this, PollService.class));

        LinearLayout root = vbox();
        root.setBackgroundColor(Color.WHITE);
        LinearLayout bar = hbox();
        bar.setBackgroundColor(BLUE);
        TextView menu = tv("☰", 26, Color.WHITE);
        menu.setPadding(dp(16), dp(10), dp(16), dp(10));
        menu.setOnClickListener(this::showMenu);
        title = tv("Hôm nay", 19, Color.WHITE);
        bar.addView(menu);
        bar.addView(title);
        root.addView(bar, lp(MATCH, WRAP, 0));

        FrameLayout frame = new FrameLayout(this);
        pageMain = buildMain();
        pageCal = buildCal();
        pageTasks = buildTasksPage();
        pageConn = buildConn();
        frame.addView(pageMain, new FrameLayout.LayoutParams(MATCH, MATCH));
        frame.addView(pageCal, new FrameLayout.LayoutParams(MATCH, MATCH));
        frame.addView(pageTasks, new FrameLayout.LayoutParams(MATCH, MATCH));
        frame.addView(pageConn, new FrameLayout.LayoutParams(MATCH, MATCH));
        root.addView(frame, lp(MATCH, 0, 1));
        setContentView(root);
        showPage(0);

        if (!sp.getBoolean("battAsked", false)) {
            sp.edit().putBoolean("battAsked", true).apply();
            try {
                PowerManager pm = getSystemService(PowerManager.class);
                if (!pm.isIgnoringBatteryOptimizations(getPackageName()))
                    startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                            Uri.parse("package:" + getPackageName())));
            } catch (Exception e) { }
        }
    }

    @Override protected void onResume() { super.onResume(); resumed = true; h.post(loop); }
    @Override protected void onPause() { super.onPause(); resumed = false; lockNote(); }

    @Override
    public void onBackPressed() {
        if (page != 0) showPage(0); else super.onBackPressed();
    }

    void showMenu(View anchor) {
        PopupMenu m = new PopupMenu(this, anchor);
        m.getMenu().add(0, 0, 0, "🏠  Hôm nay");
        m.getMenu().add(0, 1, 1, "📅  Lịch tháng");
        m.getMenu().add(0, 2, 2, "📋  Việc làm");
        m.getMenu().add(0, 3, 3, "🔗  Kết nối");
        m.setOnMenuItemClickListener(i -> { showPage(i.getItemId()); return true; });
        m.show();
    }

    void showPage(int i) {
        lockNote();
        page = i;
        pageMain.setVisibility(i == 0 ? View.VISIBLE : View.GONE);
        pageCal.setVisibility(i == 1 ? View.VISIBLE : View.GONE);
        pageTasks.setVisibility(i == 2 ? View.VISIBLE : View.GONE);
        pageConn.setVisibility(i == 3 ? View.VISIBLE : View.GONE);
        title.setText(new String[]{"Hôm nay", "Lịch tháng", "Việc làm", "Kết nối"}[i]);
        if (i == 3) loadConn();
        renderAll();
    }

    void renderAll() {
        if (page == 0) renderMain();
        else if (page == 1) renderCal();
        else if (page == 2) fillAllTasks(tAll);
        else tvConn.setText(PollService.syncStatus);
    }

    // =============================================================== danh sách việc (dùng chung)
    TextView header(String s) {
        TextView t = tv(s, 14, 0xFF666666);
        t.setTypeface(null, Typeface.BOLD);
        t.setPadding(0, dp(8), 0, dp(2));
        return t;
    }

    void fillItems(LinearLayout box, final LocalDate d) {
        final LocalDate today = LocalDate.now();
        List<JSONObject> items = Store.I.itemsFor(d, today);
        StringBuilder sb = new StringBuilder(d.toString());
        for (JSONObject o : items)
            sb.append('|').append(o.optString("tid")).append(o.optString("time")).append(o.optString("title"))
                    .append(o.optString("mode")).append(o.optBoolean("done"))
                    .append(o.isNull("done_at") ? "" : o.optString("done_at"));
        if (!changed(box, sb.toString())) return;
        box.removeAllViews();
        if (items.isEmpty()) {
            box.addView(tv("Không có việc nào trong ngày này", 15, 0xFF888888));
            return;
        }
        List<JSONObject> daily = new ArrayList<>(), once = new ArrayList<>();
        for (JSONObject o : items) (o.optString("mode").equals("once") ? once : daily).add(o);
        if (!daily.isEmpty()) {
            box.addView(header("🔁 Việc hằng ngày"));
            for (JSONObject o : daily) box.addView(itemView(o, d, today));
        }
        if (!once.isEmpty()) {
            box.addView(header("📌 Việc một lần"));
            for (JSONObject o : once) box.addView(itemView(o, d, today));
        }
    }

    CheckBox itemView(JSONObject o, final LocalDate d, LocalDate today) {
        final String tid = o.optString("tid");
        boolean done = o.optBoolean("done");
        CheckBox cb = new CheckBox(this);
        String t = o.optString("time") + "   " + o.optString("title");
        if (done && !o.isNull("done_at")) t += "   ✔ " + o.optString("done_at");
        cb.setText(t);
        cb.setTextSize(17);
        cb.setTextColor(done ? 0xFF2E7D32 : isCounter(o.optString("title")) ? ORANGE
                : d.isBefore(today) ? 0xFFC62828 : 0xFF222222);
        cb.setChecked(done);
        if (d.isAfter(today)) cb.setEnabled(false);
        else cb.setOnCheckedChangeListener((v, c) -> {
            Store.I.tick(d.toString(), tid, c);
            rescan();
            h.post(this::renderAll);
        });
        return cb;
    }

    // =============================================================== TRANG CHÍNH
    View buildMain() {
        LinearLayout p = vbox();
        p.setPadding(dp(10), dp(6), dp(10), dp(6));
        mTitle = tv("", 18, BLUE);
        mTitle.setTypeface(null, Typeface.BOLD);
        p.addView(mTitle);

        mList = vbox();
        p.addView(scroll(mList), lp(MATCH, 0, 1.2f));

        mStrip = hbox();
        p.addView(mStrip, lp(MATCH, WRAP, 0));

        LinearLayout hdr = hbox();
        TextView ht = tv("Việc nhắc hôm nay", 15, 0xFF333333);
        mTaskHdr = ht;
        ht.setTypeface(null, Typeface.BOLD);
        hdr.addView(ht, lp(0, WRAP, 1));
        hdr.addView(small("＋ Thêm", v -> taskDialog(null)));
        p.addView(hdr);

        mTasks = vbox();
        p.addView(scroll(mTasks), lp(MATCH, 0, 0.8f));

        eNote = new EditText(this);
        eNote.setHint("Ghi chú cả ngày...");
        eNote.setMinLines(2);
        eNote.setMaxLines(4);
        eNote.setGravity(Gravity.TOP);
        eNote.setTextSize(15);
        eNote.setPadding(dp(8), dp(6), dp(8), dp(6));
        eNote.setBackground(bg(0xFFFAFAFA, 0xFFBDBDBD, 1));
        eNote.setFocusable(false);
        eNote.setCursorVisible(false);
        eNote.setOnClickListener(v -> unlockNote());
        eNote.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence a, int b, int c, int d) { }
            public void onTextChanged(CharSequence a, int b, int c, int d) { }
            public void afterTextChanged(Editable e) {
                if (noteSuppress) return;
                h.removeCallbacks(saveNoteJob);
                h.postDelayed(saveNoteJob, 800);
            }
        });
        p.addView(eNote, lp(MATCH, WRAP, 0));
        return p;
    }

    void flushNote() {
        h.removeCallbacks(saveNoteJob);
        if (noteDate.isEmpty() || eNote == null) return;
        String t = eNote.getText().toString();
        if (!t.equals(Store.I.getNote(noteDate))) {
            Store.I.setNote(noteDate, t);
            PollService.kick();
        }
    }

    InputMethodManager imm() { return (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE); }

    void unlockNote() {
        noteEditing = true;
        eNote.setFocusableInTouchMode(true);
        eNote.requestFocus();
        eNote.setCursorVisible(true);
        eNote.setSelection(eNote.length());
        imm().showSoftInput(eNote, 0);
    }

    void lockNote() {
        flushNote();
        if (eNote == null) return;
        noteEditing = false;
        eNote.clearFocus();
        eNote.setFocusable(false);
        eNote.setCursorVisible(false);
        imm().hideSoftInputFromWindow(eNote.getWindowToken(), 0);
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (ev.getAction() == MotionEvent.ACTION_DOWN && noteEditing && eNote != null) {
            Rect r = new Rect();
            eNote.getGlobalVisibleRect(r);
            if (!r.contains((int) ev.getRawX(), (int) ev.getRawY())) lockNote();
        }
        return super.dispatchTouchEvent(ev);
    }

    void setNoteText(String s) {
        noteSuppress = true;
        eNote.setText(s);
        noteSuppress = false;
    }

    void renderMain() {
        LocalDate today = LocalDate.now();
        mTitle.setText((sel.equals(today) ? "Hôm nay · " : "") + WD[sel.getDayOfWeek().getValue() - 1] + " " + sel.format(DMY));
        fillItems(mList, sel);

        if (changed(mStrip, sel + "|" + today)) {
            mStrip.removeAllViews();
            for (int i = -3; i <= 3; i++) {
                final LocalDate d = today.plusDays(i);
                boolean s = d.equals(sel);
                TextView c = new TextView(this);
                c.setGravity(Gravity.CENTER);
                c.setText(WD[d.getDayOfWeek().getValue() - 1] + "\n" + d.getDayOfMonth());
                c.setTextSize(14);
                c.setTextColor(s ? Color.WHITE : Color.BLACK);
                c.setBackground(bg(s ? BLUE : i == 0 ? 0xFFBBDEFB : 0xFFEEEEEE, 0, 0));
                if (i == 0) c.setTypeface(null, Typeface.BOLD);
                c.setPadding(0, dp(6), 0, dp(6));
                c.setOnClickListener(v -> { flushNote(); sel = d; renderMain(); });
                LinearLayout.LayoutParams l = lp(0, WRAP, 1);
                l.setMargins(dp(2), dp(4), dp(2), dp(4));
                mStrip.addView(c, l);
            }
        }
        renderTasks();

        if (!sel.toString().equals(noteDate)) {
            noteDate = sel.toString();
            setNoteText(Store.I.getNote(noteDate));
        } else if (!eNote.hasFocus()) {
            String n = Store.I.getNote(noteDate);
            if (!n.equals(eNote.getText().toString())) setNoteText(n);
        }
    }

    static String describe(JSONObject t) {
        if ("once".equals(t.optString("mode"))) {
            try { return "Một lần " + LocalDate.parse(t.optString("date")).format(DMY); }
            catch (Exception e) { return "Một lần"; }
        }
        JSONArray w = t.optJSONArray("weekdays");
        if (w == null || w.length() == 7) return "Hằng ngày";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < w.length(); i++) {
            int k = w.optInt(i, 0);
            if (k >= 0 && k < 7) sb.append(sb.length() > 0 ? " " : "").append(WD[k]);
        }
        return sb.toString();
    }

    void renderTasks() {
        LocalDate today = LocalDate.now();
        mTaskHdr.setText(sel.equals(today) ? "Việc nhắc hôm nay" : "Việc nhắc ngày " + sel.format(DateTimeFormatter.ofPattern("dd/MM")));
        fillTaskList(mTasks, Store.I.tasksFor(sel), false);
    }

    void fillTaskList(LinearLayout box, List<JSONObject> ts, boolean grouped) {
        StringBuilder sb = new StringBuilder(grouped ? "g" : "f");
        for (JSONObject t : ts) sb.append(t.toString());
        if (!changed(box, sb.toString())) return;
        box.removeAllViews();
        if (ts.isEmpty()) {
            box.addView(tv("Chưa có việc nhắc. Bấm ＋ Thêm.", 14, 0xFF888888));
            return;
        }
        if (!grouped) {
            for (JSONObject t : ts) box.addView(taskRow(t));
            return;
        }
        List<JSONObject> daily = new ArrayList<>(), once = new ArrayList<>();
        for (JSONObject t : ts) ("once".equals(t.optString("mode")) ? once : daily).add(t);
        Collections.sort(once, (x, y) -> (x.optString("date") + x.optString("time")).compareTo(y.optString("date") + y.optString("time")));
        if (!daily.isEmpty()) {
            box.addView(header("🔁 Việc hằng ngày / hằng tuần"));
            for (JSONObject t : daily) box.addView(taskRow(t));
        }
        if (!once.isEmpty()) {
            box.addView(header("📌 Việc một lần"));
            for (JSONObject t : once) box.addView(taskRow(t));
        }
    }

    static final int[] DAY_BG = {0xFFE3F2FD, 0xFFE8F5E9, 0xFFFFF3E0, 0xFFF3E5F5, 0xFFE0F7FA, 0xFFFFFDE7};
    static final int[] DAY_FG = {0xFF1565C0, 0xFF2E7D32, 0xFFEF6C00, 0xFF6A1B9A, 0xFF00838F, 0xFF9E9D24};

    /** Trang Việc làm: toàn bộ việc từ trước đến nay; mỗi ngày một màu; việc đã xóa bị gạch ngang. */
    void fillAllTasks(LinearLayout box) {
        List<JSONObject> all = Store.I.allTasks();
        StringBuilder sb = new StringBuilder("all" + LocalDate.now());
        for (JSONObject t : all) sb.append(t.toString());
        if (!changed(box, sb.toString())) return;
        box.removeAllViews();
        if (all.isEmpty()) {
            box.addView(tv("Chưa có việc nào. Bấm ＋ Thêm.", 14, 0xFF888888));
            return;
        }
        LocalDate today = LocalDate.now();
        List<JSONObject> daily = new ArrayList<>();
        Map<String, List<JSONObject>> byDate = new LinkedHashMap<>();
        Collections.sort(all, (x, y) -> (y.optString("date") + y.optString("time")).compareTo(x.optString("date") + x.optString("time")));
        for (JSONObject t : all) {
            if ("once".equals(t.optString("mode"))) {
                String d = t.optString("date");
                if (!byDate.containsKey(d)) byDate.put(d, new ArrayList<JSONObject>());
                byDate.get(d).add(t);
            } else daily.add(t);
        }
        Collections.sort(daily, (x, y) -> x.optString("time").compareTo(y.optString("time")));
        if (!daily.isEmpty()) {
            box.addView(header("🔁 Việc hằng ngày / hằng tuần"));
            for (JSONObject t : daily) box.addView(histRow(t, 0xFFF5F5F5, today));
        }
        int idx = 0;
        for (Map.Entry<String, List<JSONObject>> e : byDate.entrySet()) {
            int bgc = DAY_BG[idx % DAY_BG.length], fg = DAY_FG[idx % DAY_FG.length];
            idx++;
            String label = e.getKey();
            try {
                LocalDate d = LocalDate.parse(e.getKey());
                label = "📅 " + WD[d.getDayOfWeek().getValue() - 1] + " " + d.format(DMY)
                        + (d.equals(today) ? "  (hôm nay)" : d.isAfter(today) ? "  (sắp tới)" : "");
            } catch (Exception ex) { }
            TextView hd = tv(label, 15, fg);
            hd.setTypeface(null, Typeface.BOLD);
            hd.setBackground(bg(bgc, fg, 1));
            hd.setPadding(dp(8), dp(6), dp(8), dp(6));
            LinearLayout.LayoutParams hl = lp(MATCH, WRAP, 0);
            hl.setMargins(0, dp(10), 0, dp(2));
            box.addView(hd, hl);
            List<JSONObject> l = e.getValue();
            Collections.sort(l, (x, y) -> x.optString("time").compareTo(y.optString("time")));
            for (JSONObject t : l) box.addView(histRow(t, bgc, today));
        }
    }

    View histRow(final JSONObject t, int bgc, LocalDate today) {
        boolean deleted = t.optBoolean("deleted");
        boolean once = "once".equals(t.optString("mode"));
        LinearLayout row = hbox();
        row.setBackgroundColor(bgc);
        row.setPadding(dp(8), dp(4), dp(4), dp(4));
        LinearLayout left = vbox();
        TextView a = tv(t.optString("time") + "  " + t.optString("title"), 16,
                deleted ? 0xFF9E9E9E : isCounter(t.optString("title")) ? ORANGE : 0xFF222222);
        if (deleted) a.setPaintFlags(a.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG);
        left.addView(a);
        String sub = describe(t);
        String st = t.optString("status");
        if (t.optBoolean("rolled")) sub += "  ·  ↪ đã chuyển sang ngày sau";
        else if (deleted) sub += "  ·  đã xóa";
        else if (st.equals("done")) sub += "  ·  ✔ xong" + (t.optString("done_at").isEmpty() ? "" : " " + t.optString("done_at"));
        else if (st.equals("undone")) sub += "  ·  ✘ chưa làm";
        left.addView(tv(sub, 13, 0xFF666666));
        row.addView(left, lp(0, WRAP, 1));
        boolean past = once && t.optString("date").compareTo(today.toString()) < 0;
        if (!deleted && !past) {
            row.addView(small("Sửa", v -> taskDialog(t)));
            row.addView(small("Xóa", v -> confirmDelete(t)));
        }
        if (deleted || past) row.addView(small("Copy", v -> taskDialog(null, t)));
        return row;
    }

    View taskRow(final JSONObject t) {
        LinearLayout row = hbox();
        row.setPadding(dp(4), dp(2), 0, dp(2));
        TextView x = tv(t.optString("time") + "  " + t.optString("title") + "\n" + describe(t), 14,
                isCounter(t.optString("title")) ? ORANGE : 0xFF222222);
        row.addView(x, lp(0, WRAP, 1));
        row.addView(small("Sửa", v -> taskDialog(t)));
        row.addView(small("Xóa", v -> confirmDelete(t)));
        return row;
    }

    View buildTasksPage() {
        LinearLayout p = vbox();
        p.setPadding(dp(10), dp(6), dp(10), dp(6));
        LinearLayout hdr = hbox();
        TextView t = tv("Tổng hợp việc làm", 17, BLUE);
        t.setTypeface(null, Typeface.BOLD);
        hdr.addView(t, lp(0, WRAP, 1));
        hdr.addView(small("＋ Thêm", v -> taskDialog(null)));
        p.addView(hdr);
        tAll = vbox();
        p.addView(scroll(tAll), lp(MATCH, 0, 1));
        return p;
    }

    void confirmDelete(final JSONObject t) {
        new AlertDialog.Builder(this)
                .setMessage("Xóa việc \"" + t.optString("title") + "\"?\n(Lịch sử các ngày đã qua vẫn giữ nguyên.)")
                .setPositiveButton("Xóa", (d, w) -> {
                    Store.I.deleteTask(t.optString("id"));
                    rescan();
                    renderAll();
                })
                .setNegativeButton("Hủy", null).show();
    }

    void stepHour(EditText e, int dir) {
        LocalTime t;
        try { t = LocalTime.parse(e.getText().toString().trim(), DateTimeFormatter.ofPattern("H:mm")); }
        catch (Exception x) { t = LocalTime.of(8, 0); }
        e.setText(t.plusHours(dir).format(Store.HM));
    }

    /** Ô giờ: vuốt phải +1h, vuốt trái -1h; chạm một cái mới hiện bàn phím để gõ. */
    void timeSwipe(final EditText e) {
        e.setTextSize(30);
        e.setGravity(Gravity.CENTER);
        e.setFocusable(false);
        e.setCursorVisible(false);
        e.setOnTouchListener(new View.OnTouchListener() {
            float lastX, downX;
            boolean moved;
            public boolean onTouch(View v, MotionEvent ev) {
                if (e.hasFocus()) return false;
                switch (ev.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        downX = lastX = ev.getX();
                        moved = false;
                        return true;
                    case MotionEvent.ACTION_MOVE: {
                        float dx = ev.getX() - lastX;
                        if (Math.abs(dx) >= dp(40)) {
                            stepHour(e, dx > 0 ? 1 : -1);
                            lastX = ev.getX();
                            moved = true;
                        }
                        return true;
                    }
                    case MotionEvent.ACTION_UP:
                        if (!moved && Math.abs(ev.getX() - downX) < dp(10)) {
                            e.setFocusableInTouchMode(true);
                            e.requestFocus();
                            e.setCursorVisible(true);
                            e.selectAll();
                            imm().showSoftInput(e, 0);
                        }
                        return true;
                    default:
                        return true;
                }
            }
        });
    }

    void chip(TextView c, boolean on) {
        c.setBackground(bg(on ? BLUE : 0xFFEEEEEE, 0, 0));
        c.setTextColor(on ? Color.WHITE : Color.BLACK);
    }

    void taskDialog(JSONObject t) { taskDialog(t, null); }

    /** copyFrom != null: mở như "Thêm việc nhắc" nhưng điền sẵn tên + giờ của việc cũ (bỏ đuôi +N), ngày = hôm nay. */
    void taskDialog(final JSONObject t, JSONObject copyFrom) {
        LinearLayout v = vbox();
        v.setPadding(dp(20), dp(8), dp(20), dp(4));
        final EditText eT = new EditText(this);
        eT.setHint("Việc cần làm");
        final EditText eTm = new EditText(this);
        eTm.setHint("HH:MM");
        eTm.setInputType(InputType.TYPE_CLASS_DATETIME | InputType.TYPE_DATETIME_VARIATION_TIME);
        timeSwipe(eTm);
        TextView tHint = tv("◀ vuốt trái / phải: ±1 giờ  ·  chạm vào giờ để gõ ▶", 12, 0xFF888888);
        tHint.setGravity(Gravity.CENTER);
        final RadioGroup g = new RadioGroup(this);
        g.setOrientation(LinearLayout.HORIZONTAL);
        RadioButton rW = new RadioButton(this), rO = new RadioButton(this);
        rW.setText("Hằng tuần");
        rW.setId(1);
        rO.setText("Một lần");
        rO.setId(2);
        g.addView(rO);
        g.addView(rW);
        final boolean[] on = new boolean[7];
        Arrays.fill(on, true);
        final LinearLayout wd = hbox();
        final TextView[] chips = new TextView[7];
        final EditText eD = new EditText(this);
        eD.setHint("Ngày dd/MM/yyyy");
        eD.setText(sel.format(DMY));
        boolean once = true;
        if (t != null) {
            eT.setText(t.optString("title"));
            eTm.setText(t.optString("time"));
            once = "once".equals(t.optString("mode"));
            if (once) {
                try { eD.setText(LocalDate.parse(t.optString("date")).format(DMY)); } catch (Exception e) { }
            } else if (t.optJSONArray("weekdays") != null) {
                Arrays.fill(on, false);
                JSONArray w = t.optJSONArray("weekdays");
                for (int i = 0; i < w.length(); i++) if (w.optInt(i, -1) >= 0 && w.optInt(i) < 7) on[w.optInt(i)] = true;
            }
        } else {
            eTm.setText("08:00");
            if (copyFrom != null) {
                eT.setText(copyFrom.optString("title").trim().replaceAll("\\s*\\+\\d+$", ""));
                if (!copyFrom.optString("time").isEmpty()) eTm.setText(copyFrom.optString("time"));
                eD.setText(LocalDate.now().format(DMY));
            }
        }
        for (int i = 0; i < 7; i++) {
            final int k = i;
            TextView c = new TextView(this);
            c.setGravity(Gravity.CENTER);
            c.setText(WD[i]);
            c.setTextSize(13);
            c.setPadding(0, dp(8), 0, dp(8));
            chips[i] = c;
            chip(c, on[i]);
            c.setOnClickListener(x -> { on[k] = !on[k]; chip(chips[k], on[k]); });
            LinearLayout.LayoutParams l = lp(0, WRAP, 1);
            l.setMargins(dp(2), dp(4), dp(2), dp(4));
            wd.addView(c, l);
        }
        g.setOnCheckedChangeListener((gr, id) -> {
            wd.setVisibility(id == 1 ? View.VISIBLE : View.GONE);
            eD.setVisibility(id == 2 ? View.VISIBLE : View.GONE);
        });
        g.check(once ? 2 : 1);
        v.addView(eT);
        v.addView(eTm);
        v.addView(tHint);
        v.addView(g);
        v.addView(wd);
        v.addView(eD);

        final AlertDialog dlg = new AlertDialog.Builder(this)
                .setTitle(t == null ? "Thêm việc nhắc" : "Sửa việc nhắc")
                .setView(scroll(v))
                .setPositiveButton("Lưu", null)
                .setNegativeButton("Hủy", null).create();
        dlg.show();
        dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(x -> {
            String ttl = eT.getText().toString().trim();
            if (ttl.isEmpty()) { eT.setError("Nhập việc cần làm"); return; }
            String tm;
            try {
                tm = LocalTime.parse(eTm.getText().toString().trim(), DateTimeFormatter.ofPattern("H:mm")).format(Store.HM);
            } catch (Exception e) { eTm.setError("Giờ phải dạng HH:MM"); return; }
            JSONObject n;
            if (g.getCheckedRadioButtonId() == 2) {
                try {
                    LocalDate dd = LocalDate.parse(eD.getText().toString().trim(), DateTimeFormatter.ofPattern("d/M/uuuu"));
                    n = Store.obj("mode", "once", "date", dd.toString());
                } catch (Exception e) { eD.setError("Ngày phải dạng dd/MM/yyyy"); return; }
            } else {
                JSONArray w = new JSONArray();
                for (int i = 0; i < 7; i++) if (on[i]) w.put(i);
                if (w.length() == 0) { toast("Chọn ít nhất một thứ"); return; }
                n = Store.obj("mode", "week", "weekdays", w);
            }
            Store.put(n, "id", t != null ? t.optString("id") : UUID.randomUUID().toString().replace("-", ""));
            Store.put(n, "title", ttl);
            Store.put(n, "time", tm);
            Store.I.saveTask(n);
            rescan();
            dlg.dismiss();
            renderAll();
        });
    }

    // =============================================================== LỊCH THÁNG
    View buildCal() {
        LinearLayout p = vbox();
        LinearLayout inner = vbox();
        inner.setPadding(dp(12), dp(8), dp(12), dp(8));
        cTitle = tv("", 18, BLUE);
        cTitle.setTypeface(null, Typeface.BOLD);
        cList = vbox();
        cNote = tv("", 15, 0xFF444444);
        cNote.setPadding(0, dp(10), 0, 0);
        inner.addView(cTitle);
        inner.addView(cList);
        inner.addView(cNote);
        p.addView(scroll(inner), lp(MATCH, 0, 1));

        View line = new View(this);
        line.setBackgroundColor(0xFFBDBDBD);
        p.addView(line, lp(MATCH, dp(1), 0));

        LinearLayout bot = vbox();
        bot.setPadding(dp(8), dp(4), dp(8), dp(6));
        LinearLayout hdr = hbox();
        hdr.addView(small("◀", v -> { calMonth = calMonth.minusMonths(1); renderCal(); }));
        cMonth = tv("", 17, Color.BLACK);
        cMonth.setGravity(Gravity.CENTER);
        cMonth.setTypeface(null, Typeface.BOLD);
        hdr.addView(cMonth, lp(0, WRAP, 1));
        hdr.addView(small("▶", v -> { calMonth = calMonth.plusMonths(1); renderCal(); }));
        bot.addView(hdr);
        LinearLayout names = hbox();
        for (String s : WD) {
            TextView t = tv(s, 13, 0xFF666666);
            t.setGravity(Gravity.CENTER);
            names.addView(t, lp(0, WRAP, 1));
        }
        bot.addView(names);
        cGrid = vbox();
        bot.addView(cGrid, lp(MATCH, 0, 1));
        p.addView(bot, lp(MATCH, 0, 1));
        return p;
    }

    void renderCal() {
        LocalDate today = LocalDate.now();
        cMonth.setText("Tháng " + calMonth.getMonthValue() + "/" + calMonth.getYear());
        cTitle.setText(WD[calSel.getDayOfWeek().getValue() - 1] + " " + calSel.format(DMY)
                + (calSel.equals(today) ? " (hôm nay)" : ""));
        fillItems(cList, calSel);
        String note = Store.I.getNote(calSel.toString());
        cNote.setText(note.isEmpty() ? "Không có ghi chú" : "📝 Ghi chú:\n" + note);

        int first = calMonth.atDay(1).getDayOfWeek().getValue() - 1;
        final int len = calMonth.lengthOfMonth();
        final int[] st = new int[len + 1];
        for (int d = 1; d <= len; d++) st[d] = Store.I.dayStatus(calMonth.atDay(d), today);
        if (!changed(cGrid, calMonth + "|" + calSel + "|" + today + "|" + Arrays.toString(st))) return;
        cGrid.removeAllViews();
        int rows = (first + len + 6) / 7;
        int[] fill = {0xFFF5F5F5, 0xFFC8E6C9, 0xFFFFF9C4, 0xFFFFCDD2};
        for (int r = 0; r < rows; r++) {
            LinearLayout row = hbox();
            for (int c = 0; c < 7; c++) {
                int d = r * 7 + c - first + 1;
                TextView cell = new TextView(this);
                cell.setGravity(Gravity.CENTER);
                LinearLayout.LayoutParams l = lp(0, MATCH, 1);
                l.setMargins(dp(2), dp(2), dp(2), dp(2));
                if (d >= 1 && d <= len) {
                    final LocalDate date = calMonth.atDay(d);
                    boolean s = date.equals(calSel), td = date.equals(today);
                    cell.setText(String.valueOf(d));
                    cell.setTextSize(16);
                    cell.setTextColor(Color.BLACK);
                    if (td) cell.setTypeface(null, Typeface.BOLD);
                    cell.setBackground(s ? bg(fill[st[d]], BLUE, 3) : td ? bg(fill[st[d]], 0xFFFF9800, 2) : bg(fill[st[d]], 0, 0));
                    cell.setOnClickListener(v -> { calSel = date; renderCal(); });
                }
                row.addView(cell, l);
            }
            cGrid.addView(row, lp(MATCH, 0, 1));
        }
    }

    // =============================================================== KẾT NỐI
    View buildConn() {
        LinearLayout in = vbox();
        in.setPadding(dp(16), dp(12), dp(16), dp(12));
        TextView t = tv("Chế độ đồng bộ", 16, Color.BLACK);
        t.setTypeface(null, Typeface.BOLD);
        in.addView(t);

        rg = new RadioGroup(this);
        String[] names = {"Tắt (chỉ dùng trong điện thoại)",
                "Điện thoại làm MÁY CHỦ (PC kết nối vào điện thoại)",
                "Kết nối tới PC (PC làm máy chủ)"};
        for (int i = 0; i < 3; i++) {
            RadioButton rb = new RadioButton(this);
            rb.setText(names[i]);
            rb.setId(i + 1);
            rg.addView(rb);
        }
        rg.setOnCheckedChangeListener((g, id) -> updateConnVis());
        in.addView(rg);

        eUrl = new EditText(this);
        eUrl.setHint("Địa chỉ PC, ví dụ http://10.147.17.5:8765");
        eUrl.setSingleLine(true);
        ePort = new EditText(this);
        ePort.setHint("Cổng (1024-65535)");
        ePort.setInputType(InputType.TYPE_CLASS_NUMBER);
        eTok = new EditText(this);
        eTok.setHint("Mã bí mật (token)");
        eTok.setSingleLine(true);
        btnGen = small("Tạo mã ngẫu nhiên", v -> {
            String cs = "abcdefghjkmnpqrstuvwxyz23456789";
            SecureRandom r = new SecureRandom();
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 10; i++) sb.append(cs.charAt(r.nextInt(cs.length())));
            eTok.setText(sb.toString());
        });
        in.addView(eUrl);
        in.addView(ePort);
        in.addView(eTok);
        in.addView(btnGen);

        Button save = new Button(this);
        save.setText("Lưu & áp dụng");
        save.setOnClickListener(v -> saveConn());
        in.addView(save);

        tvConn = tv("", 15, BLUE);
        tvConn.setPadding(0, dp(12), 0, dp(4));
        in.addView(tvConn);
        tvIp = tv("", 15, 0xFF222222);
        in.addView(tvIp);
        tvHint = tv("", 13, 0xFF666666);
        tvHint.setPadding(0, dp(8), 0, 0);
        in.addView(tvHint);
        return scroll(in);
    }

    void updateConnVis() {
        int id = rg.getCheckedRadioButtonId();
        eUrl.setVisibility(id == 3 ? View.VISIBLE : View.GONE);
        ePort.setVisibility(id == 2 ? View.VISIBLE : View.GONE);
        eTok.setVisibility(id == 1 ? View.GONE : View.VISIBLE);
        btnGen.setVisibility(id == 2 ? View.VISIBLE : View.GONE);
        tvIp.setVisibility(id == 2 ? View.VISIBLE : View.GONE);
        if (id == 2) {
            String port = ePort.getText().toString().trim();
            tvIp.setText("Địa chỉ nhập vào PC:\n" + ips(port.isEmpty() ? "8765" : port));
            tvHint.setText("Trên PC: đặt chế độ MÁY PHỤ, nhập địa chỉ trên và đúng mã bí mật.");
        } else if (id == 3) {
            tvHint.setText("Trên PC: đặt chế độ MÁY CHỦ CHÍNH, rồi nhập địa chỉ, cổng và mã bí mật của PC vào đây.");
        } else {
            tvHint.setText("");
        }
    }

    String ips(String port) {
        StringBuilder sb = new StringBuilder();
        try {
            for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces()))
                for (InetAddress a : Collections.list(n.getInetAddresses()))
                    if (a instanceof Inet4Address && !a.isLoopbackAddress())
                        sb.append("http://").append(a.getHostAddress()).append(":").append(port).append("\n");
        } catch (Exception e) { }
        return sb.toString().trim();
    }

    void loadConn() {
        String m = sp.getString("mode", "local");
        eUrl.setText(sp.getString("url", ""));
        ePort.setText(sp.getString("port", "8765"));
        eTok.setText(sp.getString("token", ""));
        rg.check(m.equals("server") ? 2 : m.equals("client") ? 3 : 1);
        updateConnVis();
    }

    void saveConn() {
        int id = rg.getCheckedRadioButtonId();
        String mode = id == 2 ? "server" : id == 3 ? "client" : "local";
        String url = eUrl.getText().toString().trim();
        String tok = eTok.getText().toString().trim();
        String port = ePort.getText().toString().trim();
        if (!mode.equals("local")) {
            try {
                int p = Integer.parseInt(port);
                if (p < 1024 || p > 65535) throw new NumberFormatException();
            } catch (NumberFormatException e) {
                if (mode.equals("server")) { ePort.setError("Cổng từ 1024 đến 65535"); return; }
                port = sp.getString("port", "8765");
            }
            if (mode.equals("client") && url.isEmpty()) { eUrl.setError("Nhập địa chỉ PC"); return; }
            if (tok.isEmpty()) {
                if (mode.equals("server")) { btnGen.performClick(); tok = eTok.getText().toString(); }
                else { eTok.setError("Nhập mã bí mật của PC"); return; }
            }
            if (mode.equals("client") && !url.startsWith("http")) url = "http://" + url;
        }
        sp.edit().putString("mode", mode).putString("url", url).putString("port", port).putString("token", tok).apply();
        PollService.syncStatus = mode.equals("local") ? "Đồng bộ: tắt" : "Đang kết nối...";
        PollService.kick();
        toast("Đã lưu");
        loadConn();
    }
}
