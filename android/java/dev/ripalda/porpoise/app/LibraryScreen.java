/* Porpoise for Android: the library, made for touch. A top bar (the logo,
 * search, Console Mode, Settings at the top right), filters, and a grid of
 * covers whose columns follow the window: two on a narrow phone, many on a
 * tablet, a foldable's inner screen or a DeX window.
 * Copyright (C) 2026 Ruben (Project Porpoise)
 * SPDX-License-Identifier: GPL-3.0-or-later */
package dev.ripalda.porpoise.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

public final class LibraryScreen extends Screen {
    private static Library.Show sShow = Library.Show.ALL;
    private static Library.Sort sSort = Library.Sort.TITLE;
    private static String sQuery = "";
    private GridView mGrid;
    private Adapter mAdapter;
    private LinearLayout mChips;
    private TextView mCount;
    private View mEmpty;
    private EditText mSearch;
    private View mSearchRow;
    private List<Game> mShown = new ArrayList<>();
    private int mCardWidth;

    LibraryScreen(LauncherActivity a) {
        super(a);
    }

    private ImageView iconButton(Icon.Kind kind, String what, View.OnClickListener click) {
        ImageView b = new ImageView(a);
        b.setImageDrawable(new Icon(kind, Ui.TEXT));
        int p = Ui.dpi(a, 11);
        b.setPadding(p, p, p, p);
        b.setBackground(Ui.pressable(a, Ui.glass(a, 999), 999));
        b.setContentDescription(what);
        b.setFocusable(true);
        b.setClickable(true);
        b.setOnClickListener(v -> {
            a.tick();
            click.onClick(v);
        });
        Ui.focusRing(b, 999);
        return b;
    }

    /* Big Picture Mode: the full Porpoise interface, labelled so it's found. */
    private View bigPictureButton() {
        LinearLayout b = new LinearLayout(a);
        b.setGravity(android.view.Gravity.CENTER_VERTICAL);
        int p = Ui.dpi(a, 11);
        b.setPadding(p, 0, Ui.dpi(a, 16), 0);
        b.setMinimumHeight(Ui.dpi(a, 44));
        b.setBackground(Ui.pressable(a, Ui.solid(a, 0x3345D5FF, 999), 999));
        ImageView i = new ImageView(a);
        i.setImageDrawable(new Icon(Icon.Kind.CONSOLE, Ui.BLUE));
        b.addView(i, new LinearLayout.LayoutParams(Ui.dpi(a, 22), Ui.dpi(a, 22)));
        android.widget.TextView t = Ui.text(a, a.wide() ? "Big Picture Mode" : "Big Picture", 14, Ui.TEXT, Ui.bold());
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(-2, -2);
        tl.leftMargin = Ui.dpi(a, 8);
        b.addView(t, tl);
        b.setContentDescription("Big Picture Mode");
        b.setFocusable(true);
        b.setClickable(true);
        b.setOnClickListener(v -> {
            a.tick();
            a.bigPicture();
        });
        Ui.focusRing(b, 999);
        return b;
    }

    @Override
    protected View build() {
        final Context c = a;
        LinearLayout root = new LinearLayout(c);
        root.setOrientation(LinearLayout.VERTICAL);
        final int side = Ui.dpi(c, a.wide() ? 28 : 16);

        /* The top bar. */
        LinearLayout bar = new LinearLayout(c);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(side, Ui.dpi(c, 10), side - Ui.dpi(c, 4), Ui.dpi(c, 6));
        ImageView logo = new ImageView(c);
        logo.setImageResource(c.getResources().getIdentifier("porpoise_logo", "drawable", c.getPackageName()));
        logo.setAdjustViewBounds(true);
        bar.addView(logo, new LinearLayout.LayoutParams(-2, Ui.dpi(c, a.wide() ? 34 : 28)));
        View gap = new View(c);
        bar.addView(gap, new LinearLayout.LayoutParams(0, 1, 1));
        mSearch = new EditText(c);
        mSearch.setHint("Search Your Games");
        mSearch.setHintTextColor(Ui.FAINT);
        mSearch.setTextColor(Ui.TEXT);
        mSearch.setTypeface(Ui.semi());
        mSearch.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        mSearch.setSingleLine(true);
        mSearch.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        mSearch.setBackground(Ui.glass(c, 999));
        mSearch.setPadding(Ui.dpi(c, 18), Ui.dpi(c, 10), Ui.dpi(c, 18), Ui.dpi(c, 10));
        mSearch.setText(sQuery);
        mSearch.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int st, int co, int af) {
            }

            @Override
            public void onTextChanged(CharSequence s, int st, int be, int co) {
                sQuery = s.toString();
                refresh();
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(Ui.dpi(c, 44), Ui.dpi(c, 44));
        bl.leftMargin = Ui.dpi(c, 8);
        if (a.wide()) {
            LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(Ui.dpi(c, 320), Ui.dpi(c, 44));
            sl.rightMargin = Ui.dpi(c, 4);
            bar.addView(mSearch, sl);
        } else {
            bar.addView(iconButton(Icon.Kind.SEARCH, "Search", v -> toggleSearch()), bl);
        }
        bar.addView(bigPictureButton(), bl);
        bar.addView(iconButton(Icon.Kind.GEAR, "Settings", v -> a.push(new SettingsScreen(a))), bl);
        root.addView(bar, new LinearLayout.LayoutParams(-1, -2));

        /* Search on a phone: its own row, opened from the icon. */
        if (!a.wide()) {
            FrameLayout row = new FrameLayout(c);
            row.setPadding(side, Ui.dpi(c, 4), side, Ui.dpi(c, 4));
            row.addView(mSearch, new FrameLayout.LayoutParams(-1, Ui.dpi(c, 44)));
            mSearchRow = row;
            row.setVisibility(sQuery.isEmpty() ? View.GONE : View.VISIBLE);
            root.addView(row, new LinearLayout.LayoutParams(-1, -2));
        }

        /* The filters and the sort. */
        HorizontalScrollView hs = new HorizontalScrollView(c);
        hs.setHorizontalScrollBarEnabled(false);
        mChips = new LinearLayout(c);
        mChips.setPadding(side, Ui.dpi(c, 6), side, Ui.dpi(c, 8));
        hs.addView(mChips);
        root.addView(hs, new LinearLayout.LayoutParams(-1, -2));
        fillChips();

        mCount = Ui.text(c, "", 13, Ui.FAINT, Ui.semi());
        mCount.setPadding(side, 0, side, Ui.dpi(c, 6));
        root.addView(mCount);

        FrameLayout body = new FrameLayout(c);
        mGrid = new GridView(c);
        mGrid.setClipToPadding(false);
        int gapPx = Ui.dpi(c, a.wide() ? 18 : 12);
        mGrid.setHorizontalSpacing(gapPx);
        mGrid.setVerticalSpacing(Ui.dpi(c, 16));
        mGrid.setPadding(side, Ui.dpi(c, 4), side, Ui.dpi(c, 24));
        /* A controller or keyboard's choice: a blue ring (none under a finger). */
        android.graphics.drawable.GradientDrawable ring = new android.graphics.drawable.GradientDrawable();
        ring.setCornerRadius(Ui.dp(c, 14));
        ring.setColor(0x2245D5FF);
        ring.setStroke(Ui.dpi(c, 3), Ui.BLUE);
        mGrid.setSelector(ring);
        mGrid.setDrawSelectorOnTop(true);
        mGrid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        mGrid.setFastScrollEnabled(true);
        mAdapter = new Adapter();
        mGrid.setAdapter(mAdapter);
        mGrid.setOnItemClickListener((p, v, pos, id) -> {
            a.tick();
            a.push(new GameScreen(a, mShown.get(pos)));
        });
        mGrid.setOnItemLongClickListener((p, v, pos, id) -> {
            Game g = mShown.get(pos);
            boolean fav = a.library().toggleFavourite(g);
            a.tick();
            a.toast(fav ? "Added To Favourites" : "Removed From Favourites");
            mAdapter.notifyDataSetChanged();
            return true;
        });
        body.addView(mGrid, new FrameLayout.LayoutParams(-1, -1));
        mEmpty = empty();
        body.addView(mEmpty, new FrameLayout.LayoutParams(-1, -1));
        root.addView(body, new LinearLayout.LayoutParams(-1, 0, 1));

        /* The columns: as many cards of the chosen size as fit. */
        root.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            int width = r - l;
            if (width <= 0 || width == or - ol)
                return;
            columns(width, side, gapPx);
        });
        refresh();
        return root;
    }

    private void columns(int width, int side, int gap) {
        float target = Ui.dp(a, new float[] {104, 136, 176}[Math.max(0, Math.min(2, a.settings().coverSize()))]);
        int avail = width - side * 2;
        int cols = Math.max(2, Math.round((avail + gap) / (target + gap)));
        mCardWidth = (avail - gap * (cols - 1)) / cols;
        mGrid.setNumColumns(cols);
        mGrid.setColumnWidth(mCardWidth);
    }

    private void toggleSearch() {
        if (mSearchRow == null)
            return;
        boolean show = mSearchRow.getVisibility() != View.VISIBLE;
        mSearchRow.setVisibility(show ? View.VISIBLE : View.GONE);
        InputMethodManager im = (InputMethodManager) a.getSystemService(Context.INPUT_METHOD_SERVICE);
        if (show) {
            mSearch.requestFocus();
            im.showSoftInput(mSearch, 0);
        } else {
            mSearch.setText("");
            im.hideSoftInputFromWindow(mSearch.getWindowToken(), 0);
        }
    }

    private View empty() {
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER);
        int p = Ui.dpi(a, 32);
        col.setPadding(p, p, p, p);
        TextView t = Ui.text(a, "No Games Yet", 22, Ui.TEXT, Ui.extra());
        t.setGravity(Gravity.CENTER);
        col.addView(t);
        String where = AppFiles.dataLocation(a);
        TextView b = Ui.text(a, "Put your GameCube and Wii games (ISO, RVZ, WBFS, CISO, GCZ, WAD) in "
            + (where.isEmpty() ? "the Porpoise folder" : where) + "/games, or in Download, Games or ROMs. "
            + "Or choose a folder of your own.", 14, Ui.SOFT, Ui.regular());
        b.setGravity(Gravity.CENTER);
        b.setLineSpacing(0, 1.2f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Math.min(Ui.dpi(a, 460), a.getResources().getDisplayMetrics().widthPixels - p * 2), -2);
        lp.topMargin = Ui.dpi(a, 10);
        col.addView(b, lp);
        TextView add = Ui.button(a, "Add A Game Folder", true);
        add.setOnClickListener(v -> a.pickFolder());
        Ui.focusRing(add, 999);
        lp = new LinearLayout.LayoutParams(-2, -2);
        lp.topMargin = Ui.dpi(a, 20);
        col.addView(add, lp);
        if (!AppFiles.hasAllFilesAccess()) {
            TextView files = Ui.button(a, "Allow Access To Your Files", false);
            files.setOnClickListener(v -> a.askForFiles());
            Ui.focusRing(files, 999);
            lp = new LinearLayout.LayoutParams(-2, -2);
            lp.topMargin = Ui.dpi(a, 10);
            col.addView(files, lp);
        }
        return col;
    }

    private void fillChips() {
        mChips.removeAllViews();
        String[] names = {"All", "GameCube", "Wii", "Channels", "Favourites"};
        Library.Show[] shows = Library.Show.values();
        for (int i = 0; i < names.length; ++i) {
            final Library.Show s = shows[i];
            chip(names[i], s == sShow, v -> {
                sShow = s;
                a.tick();
                fillChips();
                refresh();
            });
        }
        String[] sorts = {"A To Z", "Recently Played", "Most Played"};
        chip("Sort: " + sorts[sSort.ordinal()], false, v -> {
            sSort = Library.Sort.values()[(sSort.ordinal() + 1) % 3];
            a.tick();
            fillChips();
            refresh();
        });
    }

    private void chip(String label, boolean on, View.OnClickListener click) {
        TextView t = Ui.text(a, label, 14, on ? Ui.NIGHT : Ui.TEXT, Ui.bold());
        t.setGravity(Gravity.CENTER);
        t.setPadding(Ui.dpi(a, 16), 0, Ui.dpi(a, 16), 0);
        t.setBackground(Ui.pressable(a, on ? Ui.solid(a, Ui.BLUE, 999) : Ui.glass(a, 999), 999));
        t.setFocusable(true);
        t.setClickable(true);
        t.setOnClickListener(click);
        Ui.focusRing(t, 999);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, Ui.dpi(a, 38));
        lp.rightMargin = Ui.dpi(a, 8);
        mChips.addView(t, lp);
    }

    private void refresh() {
        if (mAdapter == null)
            return;
        mShown = a.library().view(sShow, sSort, sQuery);
        mAdapter.notifyDataSetChanged();
        int all = a.library().games().size();
        mCount.setText(a.library().scanning() && all == 0 ? "Searching For Games"
                       : mShown.size() + (mShown.size() == 1 ? " Game" : " Games")
                             + (a.library().scanning() ? "  •  Searching" : ""));
        mEmpty.setVisibility(all == 0 && !a.library().scanning() ? View.VISIBLE : View.GONE);
    }

    @Override
    public void libraryChanged() {
        refresh();
    }

    @Override
    public void coverArrived(String key) {
        if (mGrid == null)
            return;
        for (int i = 0; i < mGrid.getChildCount(); ++i) {
            View v = mGrid.getChildAt(i);
            Object tag = v.getTag();
            if (tag instanceof Holder && ((Holder) tag).game != null && key.equals(((Holder) tag).game.key))
                mAdapter.bind((Holder) tag, ((Holder) tag).game);
        }
    }

    @Override
    public void shown() {
        refresh();
    }

    @Override
    public boolean back() {
        if (mSearchRow != null && mSearchRow.getVisibility() == View.VISIBLE) {
            toggleSearch();
            return true;
        }
        return false;
    }

    static final class Holder {
        Game game;
        CoverView cover;
        TextView title, meta;
    }

    final class Adapter extends BaseAdapter {
        @Override
        public int getCount() {
            return mShown.size();
        }

        @Override
        public Object getItem(int i) {
            return mShown.get(i);
        }

        @Override
        public long getItemId(int i) {
            return i;
        }

        @Override
        public View getView(int i, View convert, ViewGroup parent) {
            Holder h;
            if (convert == null) {
                LinearLayout card = new LinearLayout(a);
                card.setOrientation(LinearLayout.VERTICAL);
                h = new Holder();
                h.cover = new CoverView(a);
                card.addView(h.cover, new LinearLayout.LayoutParams(-1, -2));
                h.title = Ui.text(a, "", 14, Ui.TEXT, Ui.bold());
                h.title.setMaxLines(2);
                h.title.setEllipsize(android.text.TextUtils.TruncateAt.END);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
                lp.topMargin = Ui.dpi(a, 8);
                card.addView(h.title, lp);
                h.meta = Ui.text(a, "", 12, Ui.FAINT, Ui.semi());
                lp = new LinearLayout.LayoutParams(-1, -2);
                lp.topMargin = Ui.dpi(a, 3);
                card.addView(h.meta, lp);
                card.setTag(h);
                card.setBackground(Ui.pressable(a, null, 14));
                convert = card;
            } else {
                h = (Holder) convert.getTag();
            }
            bind(h, mShown.get(i));
            return convert;
        }

        void bind(Holder h, Game g) {
            h.game = g;
            Bitmap b = a.library().cover(g, Math.max(mCardWidth, Ui.dpi(a, 140)));
            h.cover.set(g, b);
            h.title.setText(g.title);
            h.meta.setText(g.platformLabel() + (g.region.isEmpty() ? "" : "  •  " + g.region));
        }
    }
}
