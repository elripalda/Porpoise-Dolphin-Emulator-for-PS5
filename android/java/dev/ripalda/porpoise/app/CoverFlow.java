/* Porpoise for Android: the cover flow (Console Mode). The chosen game's
 * cover large in the middle, the others turned away on either side with
 * their reflections on a dark floor; it glides, flings under a finger, and
 * steps with a controller's D-pad or stick.
 * Copyright (C) 2026 Ruben (Project Porpoise)
 * SPDX-License-Identifier: GPL-3.0-or-later */
package dev.ripalda.porpoise.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Camera;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RectF;
import android.graphics.Shader;
import android.text.TextPaint;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;

import java.util.ArrayList;
import java.util.List;

public final class CoverFlow extends View {
    public interface Listener {
        void chosen(int index);

        void tappedCentre(int index);
    }

    private final Library mLibrary;
    private List<Game> mGames = new ArrayList<>();
    private Listener mListener;
    private float mPos;      /* where the flow is: a fractional index */
    private int mTarget;     /* where it's going */
    private final Camera mCamera = new Camera();
    private final Matrix mMatrix = new Matrix();
    private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint mFade = new Paint();
    private final TextPaint mText = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private VelocityTracker mVelocity;
    private float mDownX, mDownPos;
    private boolean mDragging;
    private long mLast;
    private final int mSlop;

    public CoverFlow(Context c, Library library) {
        super(c);
        mLibrary = library;
        mSlop = ViewConfiguration.get(c).getScaledTouchSlop();
        setLayerType(LAYER_TYPE_HARDWARE, null);
    }

    public void setListener(Listener l) {
        mListener = l;
    }

    public void setGames(List<Game> games, int select) {
        mGames = games;
        mTarget = Math.max(0, Math.min(games.size() - 1, select));
        mPos = mTarget;
        invalidate();
    }

    public int selected() {
        return mTarget;
    }

    public void step(int by) {
        go(mTarget + by);
    }

    public void go(int index) {
        if (mGames.isEmpty())
            return;
        int t = Math.max(0, Math.min(mGames.size() - 1, index));
        if (t != mTarget) {
            mTarget = t;
            if (mListener != null)
                mListener.chosen(t);
        }
        mLast = 0;
        invalidate();
    }

    /* The cover's size: as big as the height allows, never wider than a third. */
    private float coverH() {
        return Math.min(getHeight() * 0.74f, getWidth() * 0.34f * CoverView.RATIO);
    }

    @Override
    protected void onDraw(Canvas c) {
        final long now = System.nanoTime();
        final float dt = mLast == 0 ? 1 / 60f : Math.min(0.05f, (now - mLast) / 1e9f);
        mLast = now;
        if (!mDragging) {
            /* Glide to the target: quick, then settling. */
            float d = mTarget - mPos;
            mPos += d * Math.min(1f, dt * 12f);
            if (Math.abs(d) < 0.002f)
                mPos = mTarget;
        }
        if (mGames.isEmpty())
            return;
        final float h = coverH(), w = h / CoverView.RATIO;
        final float cx = getWidth() / 2f, top = getHeight() * 0.06f;
        final int first = Math.max(0, (int) Math.floor(mPos) - 6), last = Math.min(mGames.size() - 1, (int) Math.ceil(mPos) + 6);
        /* Far ones first, the middle one last (on top). */
        List<Integer> order = new ArrayList<>();
        for (int i = first; i <= last; ++i)
            order.add(i);
        order.sort((x, y) -> Float.compare(Math.abs(y - mPos), Math.abs(x - mPos)));
        for (int i : order)
            drawCover(c, i, i - mPos, cx, top, w, h);
        if (mPos != mTarget || mDragging)
            postInvalidateOnAnimation();
    }

    private void drawCover(Canvas c, int index, float off, float cx, float top, float w, float h) {
        final Game g = mGames.get(index);
        final float side = Math.signum(off), a = Math.min(1f, Math.abs(off));
        /* The middle one faces you; the rest turn 60 degrees and stack closer. */
        final float x = cx + (Math.abs(off) <= 1 ? off * w * 0.95f : side * (w * 0.95f + (Math.abs(off) - 1) * w * 0.32f));
        final float rot = -side * 60f * a;
        final float depth = a * w * 0.55f;
        final float alpha = Math.max(0f, 1f - Math.max(0, Math.abs(off) - 3.5f) / 2.5f);
        if (alpha <= 0)
            return;
        c.save();
        mCamera.save();
        mCamera.translate(0, 0, depth);
        mCamera.rotateY(rot);
        mCamera.getMatrix(mMatrix);
        mCamera.restore();
        mMatrix.preTranslate(-w / 2, -h / 2);
        mMatrix.postTranslate(x, top + h / 2);
        c.concat(mMatrix);
        Bitmap b = mLibrary.cover(g, Math.round(w));
        RectF r = new RectF(0, 0, w, h);
        mPaint.setAlpha(Math.round(255 * alpha));
        drawArt(c, g, b, r, alpha);
        /* The reflection: upside down, fading into the floor. */
        c.save();
        c.translate(0, h * 2 + Ui.dp(getContext(), 4));
        c.scale(1, -1);
        int layer = c.saveLayer(0, 0, w, h, null);
        drawArt(c, g, b, r, alpha * 0.9f);
        mFade.setShader(new LinearGradient(0, h, 0, h * 0.62f, 0x55000000, 0x00000000, Shader.TileMode.CLAMP));
        mFade.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
        c.drawRect(0, 0, w, h, mFade);
        mFade.setXfermode(null);
        c.restoreToCount(layer);
        c.restore();
        /* Dimmed away from the middle. */
        if (a > 0.01f) {
            mPaint.setColor(0x05080F);
            mPaint.setAlpha(Math.round(150 * a * alpha));
            c.drawRoundRect(r, Ui.dp(getContext(), 10), Ui.dp(getContext(), 10), mPaint);
        }
        c.restore();
    }

    private void drawArt(Canvas c, Game g, Bitmap b, RectF r, float alpha) {
        float rad = Ui.dp(getContext(), 10);
        if (b != null) {
            float bw = b.getWidth(), bh = b.getHeight();
            float scale = Math.max(r.width() / bw, r.height() / bh), fit = Math.min(r.width() / bw, r.height() / bh);
            if (scale / fit > 1.25f)
                scale = fit;
            float dw = bw * scale, dh = bh * scale;
            RectF dst = new RectF(r.centerX() - dw / 2, r.bottom - dh, r.centerX() + dw / 2, r.bottom);
            int save = c.save();
            android.graphics.Path clip = new android.graphics.Path();
            clip.addRoundRect(new RectF(Math.max(r.left, dst.left), Math.max(r.top, dst.top), Math.min(r.right, dst.right), r.bottom), rad, rad,
                              android.graphics.Path.Direction.CW);
            c.clipPath(clip);
            mPaint.setAlpha(Math.round(255 * alpha));
            c.drawBitmap(b, null, dst, mPaint);
            c.restoreToCount(save);
        } else {
            mPaint.setShader(new LinearGradient(0, 0, r.width(), r.height(), 0xFF13224A, 0xFF070C18, Shader.TileMode.CLAMP));
            mPaint.setAlpha(Math.round(255 * alpha));
            c.drawRoundRect(r, rad, rad, mPaint);
            mPaint.setShader(null);
            mText.setColor(Ui.TEXT);
            mText.setAlpha(Math.round(255 * alpha));
            mText.setTypeface(Ui.extra());
            mText.setTextSize(r.width() * 0.1f);
            android.text.StaticLayout l = android.text.StaticLayout.Builder
                .obtain(g.title, 0, g.title.length(), mText, Math.max(1, Math.round(r.width() * 0.8f))).setMaxLines(4).build();
            c.save();
            c.translate(r.width() * 0.1f, r.height() * 0.12f);
            l.draw(c);
            c.restore();
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (mVelocity == null)
            mVelocity = VelocityTracker.obtain();
        mVelocity.addMovement(e);
        final float w = coverH() / CoverView.RATIO;
        switch (e.getActionMasked()) {
        case MotionEvent.ACTION_DOWN:
            mDownX = e.getX();
            mDownPos = mPos;
            mDragging = false;
            getParent().requestDisallowInterceptTouchEvent(true);
            return true;
        case MotionEvent.ACTION_MOVE:
            if (!mDragging && Math.abs(e.getX() - mDownX) > mSlop)
                mDragging = true;
            if (mDragging) {
                mPos = Math.max(-0.4f, Math.min(mGames.size() - 0.6f, mDownPos - (e.getX() - mDownX) / (w * 0.6f)));
                invalidate();
            }
            return true;
        case MotionEvent.ACTION_UP:
            if (mDragging) {
                mVelocity.computeCurrentVelocity(1000);
                float v = mVelocity.getXVelocity();
                int to = Math.round(mPos - v / (w * 2.2f));
                mDragging = false;
                go(to);
            } else {
                /* A tap: on the middle one, its page; on another, that one. */
                float dx = e.getX() - getWidth() / 2f;
                if (Math.abs(dx) < w / 2) {
                    if (mListener != null)
                        mListener.tappedCentre(mTarget);
                } else {
                    go(mTarget + (dx < 0 ? -1 : 1) * (Math.abs(dx) < w * 1.4f ? 1 : 2));
                }
            }
            mVelocity.recycle();
            mVelocity = null;
            return true;
        case MotionEvent.ACTION_CANCEL:
            mDragging = false;
            go(Math.round(mPos));
            return true;
        default:
            return super.onTouchEvent(e);
        }
    }
}
