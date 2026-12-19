package com.filebox.lite;

import android.content.res.ColorStateList;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;

/**
 * 一套统一的动效参数，别每个按钮各写一套时长和曲线。
 *
 * 手感的三条规矩：
 * 1. 按下要"快"，80ms 内到位，手指才有贴合感；
 * 2. 抬手要"回弹"，用 Overshoot 而不是线性，收尾带一点过冲；
 * 3. 进出场的时长要分主次，面板 240ms、提示 150ms，不要什么都 300ms。
 */
public class Fx {

    /** 按下反馈时长 */
    public static final int TAP_IN = 80;
    /** 抬手回弹时长 */
    public static final int TAP_OUT = 190;
    /** 面板进场 */
    public static final int PANEL_IN = 240;
    /** 面板退场 */
    public static final int PANEL_OUT = 150;
    /** 内容切换（换目录、换页） */
    public static final int SWAP = 190;

    public static final DecelerateInterpolator EASE = new DecelerateInterpolator(2.2f);
    public static final DecelerateInterpolator EASE_SOFT = new DecelerateInterpolator(1.4f);
    public static final OvershootInterpolator SPRING = new OvershootInterpolator(2.0f);

    /** 按住缩一点，抬手弹回来。不吞事件，onClick 照常。 */
    public static void press(final View v, final float scale) {
        if (v == null) return;
        v.setOnTouchListener(new View.OnTouchListener() {
            public boolean onTouch(View view, MotionEvent e) {
                int a = e.getActionMasked();
                if (a == MotionEvent.ACTION_DOWN) {
                    view.animate().cancel();
                    view.animate().scaleX(scale).scaleY(scale)
                            .setDuration(TAP_IN).setInterpolator(EASE).start();
                } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                    view.animate().cancel();
                    view.animate().scaleX(1f).scaleY(1f)
                            .setDuration(TAP_OUT).setInterpolator(SPRING).start();
                }
                return false;
            }
        });
    }

    /** 内容换掉时淡进来，别硬切。 */
    public static void fadeIn(View v, int duration) {
        if (v == null) return;
        v.animate().cancel();
        v.setAlpha(0.35f);
        v.animate().alpha(1f).setDuration(duration).setInterpolator(EASE).start();
    }

    /** 圆角水波纹：按下有一层柔和的扩散，比单纯变色有反馈感。 */
    public static Drawable ripple(int color, Drawable content, float radiusDp, View host) {
        GradientDrawable mask = new GradientDrawable();
        mask.setCornerRadius(radiusDp * host.getResources().getDisplayMetrics().density);
        mask.setColor(0xFFFFFFFF);
        return new RippleDrawable(ColorStateList.valueOf(color), content, mask);
    }
}
