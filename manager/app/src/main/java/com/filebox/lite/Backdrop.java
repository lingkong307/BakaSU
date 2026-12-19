package com.filebox.lite;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.View;

/**
 * 把列表画进一张缩小过的位图，再就地模糊一次，当作玻璃背后的纹理。
 *
 * 关键点：位图已经是 1/DS 尺寸了，画的时候只能缩小一次 —— 4.3.x 那几版
 * 位图 1/8 + 画布又 scale(1/8)，内容被缩成 1/64 落在角落里，自检读到的
 * 全是边角底色，于是误判成"画不出东西"，把一条本来能走的路给废了。
 */
public class Backdrop {

    public static final int DS = 5;

    public Bitmap bmp;
    public boolean ok;             // 最近一次采样是否取到了内容
    private Canvas canvas;
    private int w, h;              // 屏幕尺寸（px）
    private long lastNs;
    private int[] il;              // 模糊用的像素缓冲
    private int blurPx = 4;

    public void setBlurPx(int px) { blurPx = Math.max(1, px); }

    public boolean valid() { return bmp != null && !bmp.isRecycled() && ok; }

    /** 同一帧内多次调用只采样一次（两块玻璃共用一张纹理）。 */
    public boolean snap(View src, long minGapNs) {
        if (src == null) return valid();
        int vw = src.getWidth(), vh = src.getHeight();
        if (vw <= 0 || vh <= 0) return false;
        long now = System.nanoTime();
        if (bmp != null && now - lastNs < minGapNs) return ok;
        lastNs = now;

        int bw = Math.max(16, vw / DS), bh = Math.max(16, vh / DS);
        if (bmp == null || bmp.isRecycled() || w != bw || h != bh) {
            if (bmp != null && !bmp.isRecycled()) bmp.recycle();
            try {
                bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
            } catch (Throwable t) {
                bmp = null;
                ok = false;
                return false;
            }
            canvas = new Canvas(bmp);
            w = bw;
            h = bh;
            il = new int[bw * bh];
        }

        canvas.drawColor(0xFF0E0F12);
        canvas.save();
        canvas.scale(1f / DS, 1f / DS);      // 只缩这一次
        try {
            src.draw(canvas);
        } catch (Throwable t) { }
        canvas.restore();

        ok = hasContent();
        if (!ok) return false;
        blur();
        return true;
    }

    /** 密集网格扫描：整幅图只有一个色，说明真没画进来。 */
    private boolean hasContent() {
        int lo = 999, hi = -1, hit = 0;
        for (int j = 1; j < 18; j++) {
            int y = h * j / 18;
            for (int i = 1; i < 29; i++) {
                int x = w * i / 29;
                int p = bmp.getPixel(x, y);
                int lum = (((p >> 16) & 0xFF) * 30 + ((p >> 8) & 0xFF) * 59 + (p & 0xFF) * 11) / 100;
                if (lum < lo) lo = lum;
                if (lum > hi) hi = lum;
                // BG 是 #0E0F12（亮度≈15）：偏离它的点就算"画进来了"
                if (lum > 26 || lum < 6) hit++;
            }
        }
        // 目录很空、画面几乎全黑时，光看"最大最小差"会误判成没画出来，于是玻璃莫名变实心
        return (hi - lo) > 3 || hit >= 24;
    }

    /** 换分辨率/回前台时清掉同帧节流，立刻重新采一张。 */
    public void reset() { lastNs = 0; }

    /** 两趟方块模糊，够用且便宜（只在缩小后的图上跑）。 */
    private void blur() {
        int rad = blurPx;
        if (rad < 1) return;
        bmp.getPixels(il, 0, w, 0, 0, w, h);
        boxPass(il, w, h, rad, true);
        boxPass(il, w, h, rad, false);
        boxPass(il, w, h, Math.max(1, rad / 2), true);
        boxPass(il, w, h, Math.max(1, rad / 2), false);
        try {
            bmp.setPixels(il, 0, w, 0, 0, w, h);
        } catch (Throwable t) { }
    }

    private void boxPass(int[] src, int bw, int bh, int rad, boolean horiz) {
        int len = horiz ? bw : bh;
        int outer = horiz ? bh : bw;
        int[] line = new int[len];
        int div = rad * 2 + 1;
        for (int o = 0; o < outer; o++) {
            for (int i = 0; i < len; i++) {
                line[i] = horiz ? src[o * bw + i] : src[i * bw + o];
            }
            int a = 0, r = 0, g = 0, b = 0;
            for (int k = -rad; k <= rad; k++) {
                int p = line[Math.max(0, Math.min(len - 1, k))];
                a += (p >>> 24);
                r += (p >> 16) & 0xFF;
                g += (p >> 8) & 0xFF;
                b += p & 0xFF;
            }
            for (int i = 0; i < len; i++) {
                int out = ((a / div) << 24) | ((r / div) << 16) | ((g / div) << 8) | (b / div);
                if (horiz) src[o * bw + i] = out;
                else src[i * bw + o] = out;
                int addIdx = Math.min(len - 1, i + rad + 1);
                int subIdx = Math.max(0, i - rad);
                int pa = line[addIdx], ps = line[subIdx];
                a += (pa >>> 24) - (ps >>> 24);
                r += ((pa >> 16) & 0xFF) - ((ps >> 16) & 0xFF);
                g += ((pa >> 8) & 0xFF) - ((ps >> 8) & 0xFF);
                b += (pa & 0xFF) - (ps & 0xFF);
            }
        }
    }
}