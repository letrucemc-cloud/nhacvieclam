package com.nhacviec.app;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/** Gọi máy chủ PC (cùng giao thức với vieclam.pyw). */
class Api {
    static JSONObject call(Context c, String method, String path, String body) throws Exception {
        SharedPreferences sp = c.getSharedPreferences("cfg", 0);
        String base = sp.getString("url", "").trim();
        while (base.endsWith("/")) base = base.substring(0, base.length() - 1);
        if (!base.startsWith("http")) base = "http://" + base;
        HttpURLConnection h = (HttpURLConnection) new URL(base + path).openConnection();
        h.setConnectTimeout(6000);
        h.setReadTimeout(10000);
        h.setRequestMethod(method);
        h.setRequestProperty("X-Token", sp.getString("token", "").trim());
        if (body != null) {
            h.setDoOutput(true);
            h.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            h.getOutputStream().write(body.getBytes("UTF-8"));
        }
        int code = h.getResponseCode();
        if (code == 401) throw new Exception("sai mã bí mật");
        if (code >= 400) throw new Exception("máy chủ báo lỗi " + code);
        InputStream is = h.getInputStream();
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = is.read(buf)) > 0) bo.write(buf, 0, n);
        h.disconnect();
        return new JSONObject(bo.toString("UTF-8"));
    }
}
