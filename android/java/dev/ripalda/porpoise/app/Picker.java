/* Porpoise for Android: a choice from a short list, in a glass card.
 * Copyright (C) 2026 Ruben (Project Porpoise)
 * SPDX-License-Identifier: GPL-3.0-or-later */
package dev.ripalda.porpoise.app;

import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

public final class Picker {
    public interface Chosen {
        void at(int index);
    }

    private Picker() {
    }

    public static void show(android.app.Activity a, String title, String help, String[] options, int current, Chosen chosen) {
        final Dialog d = new Dialog(a);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setBackground(Ui.solid(a, 0xF20C1530, 22));
        int p = Ui.dpi(a, 20);
        col.setPadding(p, p, p, Ui.dpi(a, 12));
        col.addView(Ui.text(a, title, 19, Ui.TEXT, Ui.extra()));
        if (help != null && !help.isEmpty()) {
            TextView h = Ui.text(a, help, 13, Ui.SOFT, Ui.regular());
            h.setLineSpacing(0, 1.2f);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = Ui.dpi(a, 6);
            col.addView(h, lp);
        }
        LinearLayout list = new LinearLayout(a);
        list.setOrientation(LinearLayout.VERTICAL);
        TextView focus = null;
        for (int i = 0; i < options.length; ++i) {
            final int index = i;
            boolean on = i == current;
            TextView row = Ui.text(a, options[i], 16, on ? Ui.BLUE : Ui.TEXT, on ? Ui.extra() : Ui.semi());
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(Ui.dpi(a, 14), 0, Ui.dpi(a, 14), 0);
            row.setMinHeight(Ui.dpi(a, 50));
            row.setBackground(Ui.pressable(a, on ? Ui.solid(a, 0x2645D5FF, 12) : Ui.solid(a, Color.TRANSPARENT, 12), 12));
            row.setFocusable(true);
            row.setClickable(true);
            Ui.focusRing(row, 12);
            row.setOnClickListener(v -> {
                if (a instanceof LauncherActivity)
                    ((LauncherActivity) a).tick();
                d.dismiss();
                chosen.at(index);
            });
            list.addView(row, new LinearLayout.LayoutParams(-1, -2));
            if (on)
                focus = row;
        }
        ScrollView sv = new ScrollView(a);
        sv.addView(list);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = Ui.dpi(a, 12);
        col.addView(sv, lp);
        d.setContentView(col);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setLayout(Math.min(Ui.dpi(a, 440), Math.round(a.getResources().getDisplayMetrics().widthPixels * 0.92f)), -2);
            w.setDimAmount(0.6f);
        }
        d.show();
        if (focus != null) {
            final TextView f = focus;
            f.post(f::requestFocus);
        }
    }
}
