package com.filebox.lite;

import android.content.Context;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.animation.ValueAnimator;
import android.widget.ListView;

/**
 * 到边还能再拖一点的列表。
 *
 * 为什么自己做，不用系统的 EdgeEffect：系统那套回弹是加在列表自己的图层上的拉伸，
 * 底栏玻璃背后是一份镜像列表，拉不到系统的这个效果，于是回弹时底下那块玻璃
 * 纹丝不动，看着就像"模糊没生效"。这里改成直接把列表整体上下位移，
 * 再把这个位移原样告诉镜像，玻璃里外才会一起动。
 */
public class PullList extends ListView {

    public interface Host {
        /** 当前被拉出的位移（px），回弹结束会收到 0。 */
        void onPull(float dy);
    }

    private Host host;
    private float pull;
    private float lastY;
    private int mode;              // 1 顶部下拉, -1 底部上拉, 0 没在拉
    private ValueAnimator spring;

    public PullList(Context c) {
        super(c);
        setOverScrollMode(View.OVER_SCROLL_NEVER);
    }

    public void setPullHost(Host h) { host = h; }

    private float edge() {
        return 90f * getResources().getDisplayMetrics().density;
    }

    private void apply(float v) {
        float lim = edge();
        if (v > lim) v = lim;
        if (v < -lim) v = -lim;
        pull = v;
        setTranslationY(pull);
        if (host != null) host.onPull(pull);
    }

    private void springBack() {
        if (Math.abs(pull) < 0.5f) {
            apply(0f);
            return;
        }
        if (spring != null) spring.cancel();
        spring = ValueAnimator.ofFloat(pull, 0f);
        spring.setDuration(230);
        spring.setInterpolator(new DecelerateInterpolator(2.2f));
        spring.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            public void onAnimationUpdate(ValueAnimator a) {
                apply((Float) a.getAnimatedValue());
            }
        });
        spring.start();
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (spring != null) spring.cancel();
                lastY = ev.getY();
                mode = 0;
                break;
            case MotionEvent.ACTION_MOVE: {
                float y = ev.getY();
                float dy = y - lastY;
                lastY = y;
                if (mode == 0) {
                    if (dy > 0 && !canScrollVertically(-1)) mode = 1;
                    else if (dy < 0 && !canScrollVertically(1)) mode = -1;
                }
                if (mode == 1) {
                    if (canScrollVertically(-1)) { mode = 0; apply(0f); }
                    else apply(pull + dy * 0.38f);
                } else if (mode == -1) {
                    if (canScrollVertically(1)) { mode = 0; apply(0f); }
                    else apply(pull + dy * 0.38f);
                }
                break;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                mode = 0;
                springBack();
                break;
        }
        return super.dispatchTouchEvent(ev);
    }
}
