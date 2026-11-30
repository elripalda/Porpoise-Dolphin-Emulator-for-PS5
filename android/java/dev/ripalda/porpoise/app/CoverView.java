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
        final float d = Ui.dp(getContext(), 1);
        /* A game case, as Porpoise draws them: black plastic, the printed
         * insert under its clear sleeve, the spine and its hinge down the left. */
        float r = Math.max(2 * d, w * 0.03f);
        mRect.set(0, 0, w, h);
        mPaint.setShader(new LinearGradient(0, 0, w, 0, new int[] {0xFF050506, 0xFF17181C, 0xFF0D0E11},
                                            new float[] {0f, 0.1f, 1f}, Shader.TileMode.CLAMP));
        c.drawRoundRect(mRect, r, r, mPaint);
        mPaint.setShader(null);
        final float spine = w * 0.075f;
        final RectF art = new RectF(spine + w * 0.012f, h * 0.022f, w - w * 0.028f, h - h * 0.022f);
        if (mBitmap != null) {
            /* Filled, as an insert is: cropped a little when the art is a little off its shape. */
            float bw = mBitmap.getWidth(), bh = mBitmap.getHeight();
            float aw = art.width(), ah = art.height();
            float scale = Math.max(aw / bw, ah / bh);
            BitmapShader sh = new BitmapShader(mBitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            Matrix m = new Matrix();
            m.setScale(scale, scale);
            m.postTranslate(art.left + (aw - bw * scale) / 2, art.top + (ah - bh * scale) / 2);
            sh.setLocalMatrix(m);
            mPaint.setShader(sh);
            c.drawRect(art, mPaint);
            mPaint.setShader(null);
        } else {
            int colour = mGame != null && mGame.isWii() ? Ui.WII : Ui.GAMECUBE;
            mPaint.setShader(new LinearGradient(0, art.top, 0, art.bottom, 0xFF13213F, 0xFF070C18, Shader.TileMode.CLAMP));
            c.drawRect(art, mPaint);
            mPaint.setShader(null);
            mPaint.setColor(colour);
            mPaint.setAlpha(210);
            float bx = art.left + art.width() * 0.1f;
            c.drawRect(bx, art.top + h * 0.06f, bx + Ui.dp(getContext(), 26), art.top + h * 0.06f + Ui.dp(getContext(), 4), mPaint);
            mPaint.setAlpha(255);
            if (mGame != null) {
                mText.setColor(Ui.TEXT);
                mText.setTypeface(Ui.extra());
                mText.setTextSize(Math.max(Ui.dp(getContext(), 11), art.width() * 0.11f));
                int tw = Math.max(1, Math.round(art.width() * 0.8f));
                StaticLayout l = StaticLayout.Builder.obtain(mGame.title, 0, mGame.title.length(), mText, tw)
                    .setMaxLines(4).setEllipsize(android.text.TextUtils.TruncateAt.END)
                    .setAlignment(Layout.Alignment.ALIGN_NORMAL).build();
                c.save();
                c.translate(bx, art.top + h * 0.12f);
                l.draw(c);
                c.restore();
                mText.setTypeface(Ui.bold());
                mText.setTextSize(Ui.dp(getContext(), 10));
                mText.setColor(colour);
                c.drawText(mGame.platformLabel().toUpperCase(), bx, art.bottom - art.width() * 0.08f, mText);
            }
        }
        /* The spine: plastic over the insert's edge, and the hinge's two ridges. */
        mPaint.setShader(new LinearGradient(0, 0, spine + w * 0.012f, 0, new int[] {0xF0050506, 0xC0101114, 0x80000000},
                                            new float[] {0f, 0.75f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, spine + w * 0.012f, h, mPaint);
        mPaint.setShader(null);
        mPaint.setColor(0x30FFFFFF);
        c.drawRect(spine * 0.35f, h * 0.01f, spine * 0.35f + Math.max(1, d * 0.8f), h * 0.99f, mPaint);
        mPaint.setColor(0x22FFFFFF);
        c.drawRect(spine, h * 0.01f, spine + Math.max(1, d * 0.8f), h * 0.99f, mPaint);
        /* The clear sleeve: a soft sheen from the top left. */
        mPaint.setShader(new LinearGradient(0, 0, w * 0.9f, h * 0.55f, new int[] {0x2EFFFFFF, 0x0AFFFFFF, 0x00FFFFFF},
                                            new float[] {0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(art, mPaint);
        mPaint.setShader(null);
        mRadius = r;
        /* The glass edge. */
        mPaint.setStyle(Paint.Style.STROKE);
        mPaint.setStrokeWidth(Math.max(1, Ui.dp(getContext(), 1)));
        mPaint.setColor(0x33FFFFFF);
        mRect.inset(0.5f, 0.5f);
        c.drawRoundRect(mRect, mRadius, mRadius, mPaint);
        mPaint.setStyle(Paint.Style.FILL);
        if (mGame != null && mGame.favourite) {
            float sr = Ui.dp(getContext(), 11);
            mPaint.setColor(0xCC05080F);
            c.drawCircle(w - sr * 1.6f, sr * 1.6f, sr, mPaint);
            Icon star = new Icon(Icon.Kind.STAR_FULL, Ui.BLUE);
            star.setBounds(Math.round(w - sr * 2.4f), Math.round(sr * 0.8f), Math.round(w - sr * 0.8f), Math.round(sr * 2.4f));
            star.draw(c);
        }
    }
}
