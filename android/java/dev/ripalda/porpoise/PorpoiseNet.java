/* Porpoise for Android: HTTPS for covers, game info, shader lists, the
 * compatibility list and RetroAchievements, through Android's own stack (its
 * certificates and proxy). android/porpoise_http_android.cpp calls these.
 * Copyright (C) 2026 Ruben (Project Porpoise)
 * SPDX-License-Identifier: GPL-3.0-or-later */
package dev.ripalda.porpoise;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

public class PorpoiseNet {
    private HttpURLConnection mConn;
    private InputStream mIn;
    private int mStatus = -1;

    /* A request: form null is a GET. headers: name, value, name, value... */
    public static PorpoiseNet open(String url, String agent, byte[] form, String[] headers) {
        PorpoiseNet n = new PorpoiseNet();
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(10000);
            c.setReadTimeout(20000);
            c.setInstanceFollowRedirects(true);
            c.setRequestProperty("User-Agent", agent);
            if (headers != null)
                for (int i = 0; i + 1 < headers.length; i += 2)
                    c.setRequestProperty(headers[i], headers[i + 1]);
            if (form != null) {
                c.setRequestMethod("POST");
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
                c.setFixedLengthStreamingMode(form.length);
                OutputStream o = c.getOutputStream();
                o.write(form);
                o.close();
            }
            n.mConn = c;
            n.mStatus = c.getResponseCode();
            n.mIn = n.mStatus >= 400 ? c.getErrorStream() : c.getInputStream();
        } catch (Exception e) {
            n.mStatus = -1;
        }
        return n;
    }

    public int status() {
        return mStatus;
    }

    public long length() {
        return mConn != null ? mConn.getContentLengthLong() : -1;
    }

    /* Bytes read into buf, 0 at the end, -1 on an error. */
    public int read(byte[] buf) {
        if (mIn == null)
            return 0;
        try {
            int n = mIn.read(buf);
            return n < 0 ? 0 : n;
        } catch (Exception e) {
            return -1;
        }
    }

    public void close() {
        try {
            if (mIn != null)
                mIn.close();
        } catch (Exception e) {
        }
        if (mConn != null)
            mConn.disconnect();
        mIn = null;
        mConn = null;
    }

    public static boolean online() {
        try {
            android.net.ConnectivityManager cm = (android.net.ConnectivityManager)
                org.libsdl.app.SDL.getContext().getSystemService(android.content.Context.CONNECTIVITY_SERVICE);
            android.net.Network n = cm.getActiveNetwork();
            return n != null;
        } catch (Exception e) {
            return true;
        }
    }
}
