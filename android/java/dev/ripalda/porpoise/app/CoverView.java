/* Porpoise for Android: a game's cover in a rounded card, or, until the art
 * arrives, a card with its name on it in its console's colour.
 * Copyright (C) 2026 Ruben (Project Porpoise)
 * SPDX-License-Identifier: GPL-3.0-or-later */
package dev.ripalda.porpoise.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.view.View;

public final class CoverView extends View {
    private Game mGame;
    private Bitmap mBitmap;
    private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final TextPaint mText = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final RectF mRect = new RectF();
    private float mRadius;
    public static final float RATIO = 1.40f; /* height / width: a Wii case; GameCube art fits inside */

    public CoverView(Context c) {
        super(c);
        mRadius = Ui.dp(c, 12);
    }

    public void set(Game g, Bitmap b) {
        mGame = g;
        mBitmap = b;
        invalidate();
    }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        int w = MeasureSpec.getSize(wSpec);
        setMeasuredDimension(w, Math.round(w * RATIO));
    }

    @Override
    protected void onDraw(Canvas c) {
        final float w = getWidth(), h = getHeight();
        mRect.set(0, 0, w, h);
        if (mBitmap != null) {
            /* Filled: cropped a little when the art is a little off the card's shape. */
            float bw = mBitmap.getWidth(), bh = mBitmap.getHeight();
            float scale = Math.max(w / bw, h / bh);
            float fit = Math.min(w / bw, h / bh);
            if (scale / fit > 1.25f)
                scale = fit; /* far off (a GameCube cover): shown whole on the card */
            mPaint.setShader(null);
            mPaint.setColor(0xFF0B1324);
            c.drawRoundRect(mRect, mRadius, mRadius, mPaint);
            BitmapShader sh = new BitmapShader(mBitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            Matrix m = new Matrix();
            m.setScale(scale, scale);
            float dx = (w - bw * scale) / 2, dy = (h - bh * scale) / 2;
            m.postTranslate(dx, dy);
            sh.setLocalMatrix(m);
            mPaint.setShader(sh);
            RectF art = new RectF(Math.max(0, dx), Math.max(0, dy), Math.min(w, dx + bw * scale), Math.min(h, dy + bh * scale));
            c.drawRoundRect(art, mRadius, mRadius, mPaint);
            mPaint.setShader(null);
        } else {
            int colour = mGame != null && mGame.isWii() ? Ui.WII : Ui.GAMECUBE;
            mPaint.setShader(new LinearGradient(0, 0, w, h, 0xFF101C38, 0xFF070C18, Shader.TileMode.CLAMP));
            c.drawRoundRect(mRect, mRadius, mRadius, mPaint);
            mPaint.setShader(null);
            mPaint.setColor(colour);
            mPaint.setAlpha(200);
            c.drawRoundRect(new RectF(w * 0.1f, h * 0.08f, w * 0.1f + Ui.dp(getContext(), 28), h * 0.08f + Ui.dp(getContext(), 4)), 4, 4, mPaint);
            mPaint.setAlpha(255);
            if (mGame != null) {
                mText.setColor(Ui.TEXT);
                mText.setTypeface(Ui.extra());
                mText.setTextSize(Math.max(Ui.dp(getContext(), 12), w * 0.11f));
                int tw = Math.max(1, Math.round(w * 0.8f));
                StaticLayout l = StaticLayout.Builder.obtain(mGame.title, 0, mGame.title.length(), mText, tw)
                    .setMaxLines(4).setEllipsize(android.text.TextUtils.TruncateAt.END)
                    .setAlignment(Layout.Alignment.ALIGN_NORMAL).build();
                c.save();
                c.translate(w * 0.1f, h * 0.16f);
                l.draw(c);
                c.restore();
                mText.setTypeface(Ui.bold());
                mText.setTextSize(Ui.dp(getContext(), 11));
                mText.setColor(colour);
                c.drawText(mGame.platformLabel().toUpperCase(), w * 0.1f, h - w * 0.1f, mText);
            }
        }
        /* The glass edge. */
        mPaint.setStyle(Paint.Style.STROKE);
        mPaint.setStrokeWidth(Math.max(1, Ui.dp(getContext(), 1)));
        mPaint.setColor(0x33FFFFFF);
        mRect.inset(0.5f, 0.5f);
        c.drawRoundRect(mRect, mRadius, mRadius, mPaint);
        mPaint.setStyle(Paint.Style.FILL);
        if (mGame != null && mGame.favourite) {
            float r = Ui.dp(getContext(), 11);
            mPaint.setColor(0xCC05080F);
            c.drawCircle(w - r * 1.6f, r * 1.6f, r, mPaint);
            Icon star = new Icon(Icon.Kind.STAR_FULL, Ui.BLUE);
            star.setBounds(Math.round(w - r * 2.4f), Math.round(r * 0.8f), Math.round(w - r * 0.8f), Math.round(r * 2.4f));
            star.draw(c);
        }
    }
}
