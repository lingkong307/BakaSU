package com.filebox.lite;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

/**
 * 液态玻璃面板（顶部栏、底部操作栏共用）。
 *
 * 采样：背后内容缩到 1/8 拍快照 → 裁出面板正后方那块 → 再缩一半 → 当 BitmapShader
 * 铺回面板形状。缩两次再双线性放大就是高斯模糊。面板每帧主动 postInvalidateOnAnimation，
 * 所以滚动时玻璃里的色块是跟着流动的。
 *
 * 但光有模糊在深色界面上等于没有 —— 深色糊出来还是深色，看着就是"纯透明"。
 * 所以模糊只是底子，上面还要叠一层乳玻璃：
 *   乳白渐变面（比背景亮一档）+ 上沿渗光 + 顶边高光 + 底沿内阴影 + 1px 描边 + 斜向反光。
 * 这几层才是"玻璃"的观感来源。
 */
public class GlassDock extends FrameLayout {

    public static class Sampler {
        static final int DIV = 8;
        final View target;
        Bitmap small;
        private Canvas canvas;
        private long lastNs;

        public Sampler(View v) { target = v; }

        /**
         * 每次都重新采样。
         * 注意：绝对不能拿 View.getDrawingTime() 当"本帧"的标记做缓存 ——
         * 它在这台机器上不随帧变化，第一次（列表还没加载完）那张空图会被永久缓存，
         * 玻璃从此就是一块透明板。这就是之前三版"没有模糊"的真因。
         */
        boolean capture(int bg) {
            View v = target;
            if (v == null) return false;
            // 同一帧里上下两块玻璃只拍一次（相差几毫秒内直接复用），下一帧照常重拍
            long now = System.nanoTime();
            if (small != null && !small.isRecycled() && now - lastNs < 4000000L) return true;
            int cw = v.getWidth(), ch = v.getHeight();
            if (cw <= 0 || ch <= 0) return false;

            int sw = Math.max(1, cw / DIV), sh = Math.max(1, ch / DIV);
            if (small == null || small.isRecycled()
                    || small.getWidth() != sw || small.getHeight() != sh) {
                recycle();
                try {
                    small = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888);
                } catch (Throwable t) {
                    return false;
                }
                canvas = new Canvas(small);
            }

            // 方案一：整体 draw（ViewGroup 可能因为 dirtyOpaque 跳过背景，所以先铺底色）
            drawAll(v, bg);
            lastNs = System.nanoTime();
            if (!flat(sw, sh)) return true;

            // 方案二：跳过容器，自己把每个孩子按位置画进来
            drawChildren(v, bg);
            if (!flat(sw, sh)) return true;

            LAST_ERROR = "采样结果为纯色，连孩子也没画进来";
            return false;
        }

        private void drawAll(View v, int bg) {
            canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR);
            canvas.drawColor(bg);
            canvas.save();
            canvas.scale(1f / DIV, 1f / DIV);
            try {
                v.draw(canvas);
            } catch (Throwable t) {
                LAST_ERROR = t.getClass().getSimpleName() + " " + t.getMessage();
            }
            canvas.restore();
        }

        private void drawChildren(View v, int bg) {
            if (!(v instanceof ViewGroup)) return;
            ViewGroup vg = (ViewGroup) v;
            canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR);
            canvas.drawColor(bg);
            canvas.save();
            canvas.scale(1f / DIV, 1f / DIV);
            for (int i = 0; i < vg.getChildCount(); i++) {
                View c = vg.getChildAt(i);
                if (c.getVisibility() != View.VISIBLE) continue;
                canvas.save();
                canvas.translate(c.getLeft() - vg.getScrollX(), c.getTop() - vg.getScrollY());
                try {
                    c.draw(canvas);
                } catch (Throwable t) {
                    LAST_ERROR = t.getClass().getSimpleName() + " " + t.getMessage();
                }
                canvas.restore();
            }
            canvas.restore();
        }

        /** 整张图是不是一片纯色（说明其实什么都没画进来） */
        private boolean flat(int sw, int sh) {
            int lo = 255, hi = 0;
            for (int i = 1; i < 8; i++) {
                for (int j = 1; j < 6; j++) {
                    int c = small.getPixel(sw * i / 8, sh * j / 6);
                    int l = ((c >> 16 & 0xFF) + (c >> 8 & 0xFF) + (c & 0xFF)) / 3;
                    if (l < lo) lo = l;
                    if (l > hi) hi = l;
                }
            }
            return hi - lo < 3;
        }

        void recycle() {
            if (small != null && !small.isRecycled()) small.recycle();
            small = null;
            canvas = null;
        }
    }

    /** 采样异常摘要：只用于自检，正常应为 null */
    public static volatile String LAST_ERROR;

    private Sampler sampler;
    private int bgColor = 0xFF0E0F12;

    private Bitmap blur;
    private Canvas blurC;
    private BitmapShader shader;
    private final Matrix shaderMatrix = new Matrix();

    private final Paint blit = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokeP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glowP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shadeP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint specP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sheenP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint lineP = new Paint();

    private Shader surfaceS, glowS, shadeS, specS, sheenS, strokeS;
    private int shH = -1, shW = -1;

    private final float d;
    private int radius;
    /** 乳玻璃面：上浅下深 */
    private int surfaceTop = 0xB3262A33;   // 调用方会覆盖
    private int surfaceBottom = 0xB3191C23;
    private boolean bottomLine;
    private boolean translucent;
    private int surfaceAlpha = 132;

    private final Rect src = new Rect();
    private final RectF dst = new RectF();
    private final RectF rr = new RectF();
    private final Path shape = new Path();
    private final Path innerPath = new Path();
    private final RectF innerR = new RectF();
    private final Paint innerP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private Shader innerS;

    public GlassDock(Context c) {
        super(c);
        setWillNotDraw(false);
        d = getResources().getDisplayMetrics().density;
        radius = px(26);
        setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override
            public void getOutline(View v, android.graphics.Outline o) {
                int w = v.getWidth(), h = v.getHeight();
                if (w <= 0 || h <= 0) return;
                if (radius > 0) o.setRoundRect(0, 0, w, h, radius);
                else o.setRect(0, 0, w, h);
                o.setAlpha(1f);
            }
        });
        strokeP.setStyle(Paint.Style.STROKE);
        strokeP.setStrokeWidth(px(1.1f));
    }

    private int px(float v) { return (int) (v * d + 0.5f); }

    public void setSampler(Sampler s) { sampler = s; }

    /** 采样时先铺上的底色，必须和列表背景一致 */
    public void setBackdropColor(int c) { bgColor = c; }

    public void setRadiusDp(float dp) { radius = px(dp); invalidate(); }

    public interface GlassFx {
        boolean draw(Canvas canvas, Path shape, int w, int h, float radius);
    }

    private GlassFx fx;
    public void setFx(GlassFx f) { fx = f; invalidate(); }

    private boolean pill;
    /** 胶囊模式：圆角永远等于高度的一半，跟着高度自动变。 */
    public void setPill(boolean b) { pill = b; requestLayout(); invalidate(); }


    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);
        if (pill && getHeight() > 0) {
            int nr = getHeight() / 2;
            if (nr != radius) { radius = nr; invalidate(); }
        }
    }

    /** 乳玻璃面颜色（带 alpha：0xB3 = 70% 不透明度） */
    public void setSurface(int top, int bottom) {
        surfaceTop = top;
        surfaceBottom = bottom;
        surfaceS = null;
        invalidate();
    }

    public void setBottomLine(boolean b) { bottomLine = b; invalidate(); }

    public void setSurfaceAlpha(int a) {
        surfaceAlpha = Math.max(0, Math.min(255, a));
        invalidate();
    }

    /** 面板底下有模糊层时保持半透明：液体层万一没画出来，也不该变成一块实心板。 */
    public void setTranslucent(boolean b) {
        if (translucent == b) return;
        translucent = b;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        final int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;

        final float r = Math.min(radius, Math.min(w, h) / 2f);
        shape.reset();
        if (r <= 0) {
            shape.addRect(0, 0, w, h, Path.Direction.CW);
        } else {
            rr.set(0, 0, w, h);
            shape.addRoundRect(rr, r, r, Path.Direction.CW);
        }

        // ---- 1. 液体玻璃：背景纹理 + 圆角折射着色器 ----
        boolean liquid = false;
        if (fx != null) {
            try {
                liquid = fx.draw(canvas, shape, w, h, r);
            } catch (Throwable t) {
                liquid = false;
            }
        }

        // ---- 2. 乳玻璃面：比背景亮一档，模糊从这层底下透出来 ----
        if (shH != h || shW != w || surfaceS == null) {
            shH = h; shW = w;
            surfaceS = new LinearGradient(0, 0, 0, h,
                    surfaceTop, surfaceBottom, Shader.TileMode.CLAMP);
            glowS = new LinearGradient(0, 0, 0, px(26),
                    new int[]{ Skin.ink(Skin.light() ? 0x12 : 0x24), 0x00000000 },
                    new float[]{ 0f, 1f }, Shader.TileMode.CLAMP);
            shadeS = new LinearGradient(0, h - px(18), 0, h,
                    new int[]{ 0x00000000, Skin.light() ? 0x14000000 : 0x3D000000 },
                    new float[]{ 0f, 1f }, Shader.TileMode.CLAMP);
            specS = new LinearGradient(0, 0, w, 0,
                    new int[]{ 0x00FFFFFF, Skin.light() ? 0x3DFFFFFF : 0x8CFFFFFF, 0x00FFFFFF },
                    new float[]{ 0f, 0.40f, 1f }, Shader.TileMode.CLAMP);
            sheenS = new LinearGradient(0, 0, w * 0.7f, h * 0.9f,
                    new int[]{ Skin.ink(Skin.light() ? 0x08 : 0x10), 0x00000000 },
                    new float[]{ 0f, 1f }, Shader.TileMode.CLAMP);
            strokeS = new LinearGradient(0, 0, 0, h,
                    new int[]{ Skin.light() ? 0x2EFFFFFF : 0x66FFFFFF,
                            Skin.light() ? 0x1AFFFFFF : 0x2CFFFFFF,
                            Skin.light() ? 0x10FFFFFF : 0x18FFFFFF },
                    new float[]{ 0f, 0.5f, 1f }, Shader.TileMode.CLAMP);
            innerS = new LinearGradient(0, 0, 0, h,
                    new int[]{ Skin.light() ? 0x33FFFFFF : 0x3AFFFFFF,
                            Skin.light() ? 0x10FFFFFF : 0x14FFFFFF,
                            Skin.light() ? 0x06FFFFFF : 0x08FFFFFF },
                    new float[]{ 0f, 0.45f, 1f }, Shader.TileMode.CLAMP);
        }
        fill.setShader(surfaceS);
        fill.setAlpha(liquid ? 132 : (translucent ? surfaceAlpha : 255));
        canvas.drawPath(shape, fill);
        fill.setAlpha(255);

        // ---- 3. 上沿渗光 / 底沿内阴影，做出厚度 ----
        glowP.setShader(glowS);
        canvas.drawPath(shape, glowP);
        shadeP.setShader(shadeS);
        canvas.drawPath(shape, shadeP);

        // ---- 4. 斜向反光，玻璃才有"液体"感 ----
        sheenP.setShader(sheenS);
        canvas.drawPath(shape, sheenP);

        // ---- 5. 顶边高光 ----
        specP.setShader(specS);
        canvas.drawRect(r * 0.45f, 0f, w - r * 0.45f, px(1.5f), specP);

        // ---- 6. 描边 ----
        if (r > 0) {
            strokeP.setShader(strokeS);
            canvas.drawPath(shape, strokeP);
        }
        // ---- 6.5 厚玻璃内壁：离边 5dp 的一圈亮线，玻璃才"有厚度" ----
        if (r > 0) {
            float in = px(5);
            innerR.set(in, in, w - in, h - in);
            innerPath.reset();
            innerPath.addRoundRect(innerR, Math.max(1f, r - in), Math.max(1f, r - in),
                    Path.Direction.CW);
            innerP.setStyle(Paint.Style.STROKE);
            innerP.setStrokeWidth(px(1));
            innerP.setShader(innerS);
            canvas.drawPath(innerPath, innerP);
            innerP.setShader(null);
        }

        if (bottomLine) {
            lineP.setColor(Skin.ink(0x1C));
            canvas.drawRect(0, h - px(1), w, h, lineP);
        }

    }

    private boolean refract(int w, int h) {
        if (sampler == null) return false;
        if (!sampler.capture(bgColor)) return false;
        Bitmap small = sampler.small;
        if (small == null || small.isRecycled()) return false;

        View v = sampler.target;
        int ox = (getLeft() - v.getLeft()) / Sampler.DIV;
        int oy = (getTop() - v.getTop()) / Sampler.DIV;
        int sx = Math.max(0, ox);
        int sy = Math.max(0, oy);
        int sxe = Math.min(small.getWidth(), ox + Math.max(1, w / Sampler.DIV));
        int sye = Math.min(small.getHeight(), oy + Math.max(1, h / Sampler.DIV));
        if (sxe - sx < 1 || sye - sy < 1) return false;

        int bw = Math.max(1, (sxe - sx) / 2), bh = Math.max(1, (sye - sy) / 2);
        if (blur == null || blur.isRecycled()
                || blur.getWidth() != bw || blur.getHeight() != bh) {
            if (blur != null && !blur.isRecycled()) blur.recycle();
            try {
                blur = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
            } catch (Throwable t) {
                blur = null;
                return false;
            }
            blurC = new Canvas(blur);
            shader = null;
        }
        blurC.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR);
        src.set(sx, sy, sxe, sye);
        dst.set(0, 0, bw, bh);
        blurC.drawBitmap(small, src, dst, blit);
        return true;
    }

    private void dropBlur() {
        if (blur != null && !blur.isRecycled()) blur.recycle();
        blur = null;
        shader = null;
        fill.setShader(null);
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        dropBlur();
        if (sampler != null) sampler.recycle();
    }
}