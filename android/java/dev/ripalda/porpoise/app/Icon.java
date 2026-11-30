/* Porpoise for Android: line icons drawn in code (no image files, sharp at
 * any size): rounded strokes in the text colour or Porpoise blue.
 * Copyright (C) 2026 Ruben (Project Porpoise)
 * SPDX-License-Identifier: GPL-3.0-or-later */
package dev.ripalda.porpoise.app;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

public final class Icon extends Drawable {
    public enum Kind { GEAR, GRID, CONSOLE, FOLDER, REFRESH, IMAGE, INFO, SEARCH, STAR, STAR_FULL, PLAY, BACK, MENU, CLOSE, PLUS, TRASH, SORT }

    private final Kind mKind;
    private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    public Icon(Kind k, int colour) {
        mKind = k;
        mPaint.setColor(colour);
        mPaint.setStyle(Paint.Style.STROKE);
        mPaint.setStrokeCap(Paint.Cap.ROUND);
        mPaint.setStrokeJoin(Paint.Join.ROUND);
    }

    @Override
    public void draw(Canvas c) {
        final float w = getBounds().width(), h = getBounds().height();
        final float s = Math.min(w, h) / 24f;
        c.save();
        c.translate(getBounds().left + (w - 24 * s) / 2, getBounds().top + (h - 24 * s) / 2);
        c.scale(s, s);
        mPaint.setStrokeWidth(2f);
        mPaint.setStyle(Paint.Style.STROKE);
        Path p = new Path();
        switch (mKind) {
        case GEAR: {
            c.drawCircle(12, 12, 3.2f, mPaint);
            for (int i = 0; i < 8; ++i) {
                double a = i * Math.PI / 4;
                c.drawLine(12 + (float) Math.cos(a) * 6.5f, 12 + (float) Math.sin(a) * 6.5f,
                           12 + (float) Math.cos(a) * 9.5f, 12 + (float) Math.sin(a) * 9.5f, mPaint);
            }
            c.drawCircle(12, 12, 6.5f, mPaint);
            break;
        }
        case GRID:
            for (int i = 0; i < 4; ++i) {
                float x = 4 + (i % 2) * 9, y = 4 + (i / 2) * 9;
                c.drawRoundRect(new RectF(x, y, x + 7, y + 7), 2, 2, mPaint);
            }
            break;
        case CONSOLE:
            c.drawRoundRect(new RectF(2.5f, 7, 21.5f, 18), 5, 5, mPaint);
            c.drawLine(7, 10.5f, 7, 14.5f, mPaint);
            c.drawLine(5, 12.5f, 9, 12.5f, mPaint);
            c.drawCircle(15.5f, 11.5f, 0.8f, mPaint);
            c.drawCircle(18, 14, 0.8f, mPaint);
            break;
        case FOLDER:
            p.moveTo(3, 7);
            p.lineTo(3, 18);
            p.quadTo(3, 19.5f, 4.5f, 19.5f);
            p.lineTo(19.5f, 19.5f);
            p.quadTo(21, 19.5f, 21, 18);
            p.lineTo(21, 9);
            p.quadTo(21, 7.5f, 19.5f, 7.5f);
            p.lineTo(12, 7.5f);
            p.lineTo(10, 5);
            p.lineTo(4.5f, 5);
            p.quadTo(3, 5, 3, 7);
            c.drawPath(p, mPaint);
            break;
        case REFRESH:
            c.drawArc(new RectF(4.5f, 4.5f, 19.5f, 19.5f), -60, 290, false, mPaint);
            p.moveTo(17, 3);
            p.lineTo(18.5f, 6.5f);
            p.lineTo(15, 7.5f);
            c.drawPath(p, mPaint);
            break;
        case IMAGE:
            c.drawRoundRect(new RectF(3, 4, 21, 20), 3, 3, mPaint);
            c.drawCircle(9, 9.5f, 1.8f, mPaint);
            p.moveTo(4, 18);
            p.lineTo(10, 12.5f);
            p.lineTo(14, 16);
            p.lineTo(16.5f, 14);
            p.lineTo(20, 17);
            c.drawPath(p, mPaint);
            break;
        case INFO:
            c.drawCircle(12, 12, 9, mPaint);
            c.drawLine(12, 11, 12, 16.5f, mPaint);
            c.drawCircle(12, 7.6f, 0.6f, mPaint);
            break;
        case SEARCH:
            c.drawCircle(10.5f, 10.5f, 6, mPaint);
            c.drawLine(15, 15, 20, 20, mPaint);
            break;
        case STAR:
        case STAR_FULL:
            for (int i = 0; i < 10; ++i) {
                double a = -Math.PI / 2 + i * Math.PI / 5;
                float r = i % 2 == 0 ? 9 : 4;
                float x = 12 + (float) Math.cos(a) * r, y = 12.5f + (float) Math.sin(a) * r;
                if (i == 0)
                    p.moveTo(x, y);
                else
                    p.lineTo(x, y);
            }
            p.close();
            if (mKind == Kind.STAR_FULL) {
                mPaint.setStyle(Paint.Style.FILL_AND_STROKE);
            }
            c.drawPath(p, mPaint);
            break;
        case PLAY:
            p.moveTo(8, 5);
            p.lineTo(19, 12);
            p.lineTo(8, 19);
            p.close();
            mPaint.setStyle(Paint.Style.FILL_AND_STROKE);
            c.drawPath(p, mPaint);
            break;
        case BACK:
            p.moveTo(14.5f, 5);
            p.lineTo(7.5f, 12);
            p.lineTo(14.5f, 19);
            c.drawPath(p, mPaint);
            break;
        case MENU:
            c.drawLine(4, 7, 20, 7, mPaint);
            c.drawLine(4, 12, 20, 12, mPaint);
            c.drawLine(4, 17, 20, 17, mPaint);
            break;
        case CLOSE:
            c.drawLine(6, 6, 18, 18, mPaint);
            c.drawLine(18, 6, 6, 18, mPaint);
            break;
        case PLUS:
            c.drawLine(12, 5, 12, 19, mPaint);
            c.drawLine(5, 12, 19, 12, mPaint);
            break;
        case TRASH:
            c.drawLine(4, 7, 20, 7, mPaint);
            c.drawRoundRect(new RectF(6.5f, 7, 17.5f, 20), 2, 2, mPaint);
            c.drawLine(10, 4, 14, 4, mPaint);
            break;
        case SORT:
            c.drawLine(4, 7, 20, 7, mPaint);
            c.drawLine(7, 12, 17, 12, mPaint);
            c.drawLine(10, 17, 14, 17, mPaint);
            break;
        }
        c.restore();
    }

    @Override
    public void setAlpha(int alpha) {
        mPaint.setAlpha(alpha);
    }

    @Override
    public void setColorFilter(ColorFilter cf) {
        mPaint.setColorFilter(cf);
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
