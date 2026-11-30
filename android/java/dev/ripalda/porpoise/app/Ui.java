/* Porpoise for Android: the look. Night blue, Porpoise blue (#45D5FF), dark
 * frosted glass, Nunito; sizes in dp so phones, tablets, foldables and DeX
 * windows all get the same physical sizes.
 * Copyright (C) 2026 Ruben (Project Porpoise)
 * SPDX-License-Identifier: GPL-3.0-or-later */
package dev.ripalda.porpoise.app;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.TextView;

public final class Ui {
    public static final int NIGHT = 0xFF05080F;
    public static final int NIGHT_2 = 0xFF0A1226;
    public static final int BLUE = 0xFF45D5FF;
    public static final int BLUE_DEEP = 0xFF1F63F0;
    public static final int TEXT = 0xFFF4F7FF;
    public static final int SOFT = 0xFFA9B6D3;
    public static final int FAINT = 0xFF6B7899;
    public static final int GLASS = 0x8C0E1830;
    public static final int GLASS_EDGE = 0x3345D5FF;
    public static final int DANGER = 0xFFFF6B7A;
    public static final int GAMECUBE = 0xFFB48CFF;
    public static final int WII = 0xFF45D5FF;

    private static Typeface sRegular, sSemi, sBold, sExtra;

    private Ui() {
    }

    public static float dp(Context c, float v) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics());
    }

    public static int dpi(Context c, float v) {
        return Math.round(dp(c, v));
    }

    public static void fonts(Context c) {
        if (sRegular != null)
            return;
        try {
            sRegular = Typeface.createFromAsset(c.getAssets(), "files/assets/fonts/Nunito-Regular.ttf");
            sSemi = Typeface.createFromAsset(c.getAssets(), "files/assets/fonts/Nunito-SemiBold.ttf");
            sBold = Typeface.createFromAsset(c.getAssets(), "files/assets/fonts/Nunito-Bold.ttf");
            sExtra = Typeface.createFromAsset(c.getAssets(), "files/assets/fonts/Nunito-ExtraBold.ttf");
        } catch (Exception e) {
            sRegular = Typeface.DEFAULT;
            sSemi = Typeface.DEFAULT;
            sBold = Typeface.DEFAULT_BOLD;
            sExtra = Typeface.DEFAULT_BOLD;
        }
    }

    public static Typeface regular() {
        return sRegular;
    }

    public static Typeface semi() {
        return sSemi;
    }

    public static Typeface bold() {
        return sBold;
    }

    public static Typeface extra() {
        return sExtra;
    }

    public static TextView text(Context c, String s, float sp, int colour, Typeface tf) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(colour);
        t.setTypeface(tf);
        t.setIncludeFontPadding(false);
        return t;
    }

    /* Frosted glass: a dark see-through panel with a faint blue edge. */
    public static GradientDrawable glass(Context c, float radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(GLASS);
        d.setCornerRadius(dp(c, radiusDp));
        d.setStroke(Math.max(1, dpi(c, 1)), GLASS_EDGE);
        return d;
    }

    public static GradientDrawable solid(Context c, int colour, float radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(colour);
        d.setCornerRadius(dp(c, radiusDp));
        return d;
    }

    /* A touch ripple over a background (null: just the ripple, kept to the bounds). */
    public static Drawable pressable(Context c, Drawable bg, float radiusDp) {
        GradientDrawable mask = solid(c, Color.WHITE, radiusDp);
        return new RippleDrawable(ColorStateList.valueOf(0x4045D5FF), bg, mask);
    }

    /* A pill button: filled blue (primary) or glass. */
    public static TextView button(Context c, String label, boolean primary) {
        TextView b = text(c, label, 16, primary ? NIGHT : TEXT, Ui.extra());
        b.setGravity(Gravity.CENTER);
        int h = dpi(c, 20), v = dpi(c, 12);
        b.setPadding(h, v, h, v);
        GradientDrawable bg = primary ? solid(c, BLUE, 999) : glass(c, 999);
        b.setBackground(pressable(c, bg, 999));
        b.setFocusable(true);
        b.setClickable(true);
        b.setMinHeight(dpi(c, 48));
        return b;
    }

    /* Focus for controllers and keyboards: a blue ring around what's chosen. */
    public static void focusRing(final View v, final float radiusDp) {
        final Drawable normal = v.getBackground();
        v.setOnFocusChangeListener((view, has) -> {
            if (has) {
                GradientDrawable ring = new GradientDrawable();
                ring.setCornerRadius(dp(view.getContext(), radiusDp));
                ring.setColor(0x3345D5FF);
                ring.setStroke(dpi(view.getContext(), 2.5f), BLUE);
                view.setForeground(ring);
            } else {
                view.setForeground(null);
            }
        });
    }

    /* Title Case for every label (Ruben's rule). */
    public static String titleCase(String s) {
        if (s == null)
            return "";
        StringBuilder out = new StringBuilder(s.length());
        boolean start = true;
        for (char ch : s.toCharArray()) {
            if (Character.isWhitespace(ch) || ch == '-' || ch == '/' || ch == '(') {
                start = true;
                out.append(ch);
            } else if (start) {
                out.append(Character.toUpperCase(ch));
                start = false;
            } else {
                out.append(ch);
            }
        }
        return out.toString();
    }
}
