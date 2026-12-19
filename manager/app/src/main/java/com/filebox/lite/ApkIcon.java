package com.filebox.lite;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

/**
 * 安装包的占位图标：深色圆角方块 + 绿色安卓机器人。
 *
 * 之前用的是 🤖 表情，字体里那个机器人又扁又呆，还跟整屏的单色线条图标不搭。
 * 这里直接用 Canvas 画一个标准比例的安卓头（圆顶 + 两根天线 + 两只眼睛），
 * 不依赖任何图片资源，build.sh 不生成 R.java 也能用。
 */
public class ApkIcon extends Drawable {

    private static final int GREEN = 0xFF3DDC84;
    private static final int HOLE = 0xFF1A2027;

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path head = new Path();
    private final RectF box = new RectF();
    private final Rect bounds = new Rect();
    private int alpha = 255;

    public ApkIcon() {
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setColor(GREEN);
    }

    @Override
    public void draw(Canvas c) {
        bounds.set(getBounds());
        float s = Math.min(bounds.width(), bounds.height());
        if (s <= 1f) return;

        int save = c.save();
        c.translate(bounds.left + (bounds.width() - s) / 2f,
                bounds.top + (bounds.height() - s) / 2f);
        c.scale(s, s);

        // 底色：竖向渐变的深色圆角块
        p.setStyle(Paint.Style.FILL);
        p.setShader(new LinearGradient(0f, 0f, 0f, 1f,
                new int[]{0xFF2D343D, 0xFF171B21}, null, Shader.TileMode.CLAMP));
        box.set(0.02f, 0.02f, 0.98f, 0.98f);
        c.drawRoundRect(box, 0.28f, 0.28f, p);

        // 顶部一层很淡的反光
        p.setShader(new LinearGradient(0f, 0f, 0f, 0.55f,
                0x26FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
        c.drawRoundRect(box, 0.28f, 0.28f, p);
        p.setShader(null);

        // 机器人的头：上部大圆角 = 圆顶，底部小圆角
        head.reset();
        head.addRoundRect(new RectF(0.24f, 0.42f, 0.76f, 0.82f),
                new float[]{0.26f, 0.26f, 0.26f, 0.26f, 0.10f, 0.10f, 0.10f, 0.10f},
                Path.Direction.CW);
        p.setColor(GREEN);
        p.setAlpha(alpha);
        c.drawPath(head, p);

        // 两根天线
        stroke.setAlpha(alpha);
        stroke.setStrokeWidth(0.05f);
        c.drawLine(0.355f, 0.425f, 0.30f, 0.285f, stroke);
        c.drawLine(0.645f, 0.425f, 0.70f, 0.285f, stroke);

        // 眼睛
        p.setColor(HOLE);
        p.setAlpha(alpha);
        c.drawCircle(0.405f, 0.575f, 0.042f, p);
        c.drawCircle(0.595f, 0.575f, 0.042f, p);

        c.restoreToCount(save);
    }

    @Override
    public void setAlpha(int a) {
        alpha = a;
        invalidateSelf();
    }

    @Override
    public int getAlpha() {
        return alpha;
    }

    @Override
    public void setColorFilter(ColorFilter cf) {
        p.setColorFilter(cf);
        stroke.setColorFilter(cf);
        invalidateSelf();
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
