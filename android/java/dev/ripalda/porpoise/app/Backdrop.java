/* Porpoise for Android: the night-blue backdrop with Porpoise's soft blue
 * glow, and in Console Mode the chosen game's cover, blurred, behind it all.
 * Copyright (C) 2026 Ruben (Project Porpoise)
 * SPDX-License-Identifier: GPL-3.0-or-later */
package dev.ripalda.porpoise.app;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

public final class Backdrop extends View {
    private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private Bitmap mArt, mArtOld;
    private float mArtFade = 1;
    private ValueAnimator mFade;

    public Backdrop(Context c) {
        super(c);
    }

    /* The cover behind everything (Console Mode), cross-faded; null for none. */
    public void setArt(Bitmap art) {
        if (art == mArt)
            return;
        mArtOld = mArt;
        mArt = art;
        if (mFade != null)
            mFade.cancel();
        mFade = ValueAnimator.ofFloat(0, 1);
        mFade.setDuration(420);
        mFade.addUpdateListener(an -> {
            mArtFade = (float) an.getAnimatedValue();
            invalidate();
        });
        mFade.start();
    }

    @Override
    protected void onDraw(Canvas c) {
        final int w = getWidth(), h = getHeight();
        mPaint.setShader(new LinearGradient(0, 0, 0, h, Ui.NIGHT_2, Ui.NIGHT, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, mPaint);
        drawArt(c, mArtOld, 1 - mArtFade);
        drawArt(c, mArt, mArtFade);
        /* The glow: top right, and a fainter one bottom left. */
        float r = Math.max(w, h) * 0.75f;
        mPaint.setShader(new RadialGradient(w * 0.85f, h * 0.05f, r, 0x3345D5FF, 0x0045D5FF, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, mPaint);
        mPaint.setShader(new RadialGradient(w * 0.1f, h * 1.0f, r * 0.8f, 0x221F63F0, 0x001F63F0, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, mPaint);
        mPaint.setShader(null);
    }

    private void drawArt(Canvas c, Bitmap b, float alpha) {
        if (b == null || alpha <= 0.01f)
            return;
        final int w = getWidth(), h = getHeight();
        /* A tiny copy, scaled up: soft as frosted glass, at no cost. */
        float scale = Math.max(w / (float) b.getWidth(), h / (float) b.getHeight());
        float dw = b.getWidth() * scale, dh = b.getHeight() * scale;
        RectF dst = new RectF((w - dw) / 2, (h - dh) / 2, (w + dw) / 2, (h + dh) / 2);
        mPaint.setAlpha(Math.round(alpha * 120));
        c.drawBitmap(b, new Rect(0, 0, b.getWidth(), b.getHeight()), dst, mPaint);
        mPaint.setAlpha(255);
        mPaint.setColor(0xB005080F);
        c.drawRect(0, 0, w, h, mPaint);
    }

    /* A cover made small for the blur. */
    public static Bitmap blurSource(Bitmap cover) {
        if (cover == null)
            return null;
        int w = 12, h = Math.max(1, Math.round(12f * cover.getHeight() / cover.getWidth()));
        Bitmap small = Bitmap.createScaledBitmap(cover, w, h, true);
        return Bitmap.createScaledBitmap(small, w * 4, h * 4, true);
    }
}
