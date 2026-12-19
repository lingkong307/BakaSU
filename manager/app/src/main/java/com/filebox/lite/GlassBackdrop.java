package com.filebox.lite;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.widget.FrameLayout;

/**
 * 模糊层的裁剪容器：只干两件事 ——
 *   1. 把里面的东西裁成"顶部栏 + 底部操作栏"两块形状（跟玻璃面板完全对齐）
 *   2. 触摸全部放行给下面的真实列表
 *
 * 里面放的是列表的镜像（同一份数据、同步滚动），外面套的是系统级高斯模糊。
 * 这么做是因为：把 View 画进软件位图，在这台机器上画不出任何东西（双通道实测都是纯色），
 * 只有让 GPU 自己再渲染一份才拿得到真实像素。
 */
public class GlassBackdrop extends FrameLayout {

    private final Path clip = new Path();
    private final RectF topR = new RectF();
    private final RectF botR = new RectF();
    private final float density;
    private float radiusDp = 26f;
    private float radiusPx = -1f;

    public GlassBackdrop(Context c) {
        super(c);
        setWillNotDraw(true);
        density = c.getResources().getDisplayMetrics().density;
    }

    public void setRadiusDp(float dp) { radiusDp = dp; }

    public void setBands(RectF top, RectF bottom) { setBands(top, bottom, radiusDp * density); }

    public void setBands(RectF top, RectF bottom, float r) {
        boolean changed = !topR.equals(top) || !botR.equals(bottom) || r != radiusPx
                || clip.isEmpty();
        topR.set(top);
        botR.set(bottom);
        radiusPx = r;
        if (!changed) return;
        clip.reset();
        if (topR.width() > 0 && topR.height() > 0) {
            clip.addRect(topR, Path.Direction.CW);
        }
        if (botR.width() > 0 && botR.height() > 0) {
            clip.addRoundRect(botR, r, r, Path.Direction.CW);
        }
        invalidate();
    }

    @Override
    protected void dispatchDraw(Canvas canvas) {
        if (clip.isEmpty()) return;
        canvas.save();
        canvas.clipPath(clip);
        super.dispatchDraw(canvas);
        canvas.restore();
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent e) {
        return false;   // 一律不接，事件落到下面的真实列表上
    }
}