package com.filebox.lite;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Shader;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.ShapeDrawable;
import android.graphics.drawable.shapes.RoundRectShape;
import android.view.Gravity;
import android.view.View;
import android.os.Build;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.Window;
import android.view.ViewParent;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;

/**
 * 底部弹出的操作面板（替代系统 AlertDialog 的灰色列表）。
 *
 * 系统对话框在深色主题下就是一块灰板子 + 大黑字，跟整个界面完全不搭，
 * 所以这里全部手写：圆角卡片、渐变底色、1px 描边、顶部小把手、
 * 每项带图标、按下有水墨反馈、危险项单独标红。
 */
public class Sheet {

    public static class Item {
        public final String icon;
        public final String label;
        public String note;
        public boolean danger;
        public boolean checked;
        public Runnable run;

        public Item(String icon, String label) {
            this.icon = icon;
            this.label = label;
        }

        public Item note(String n) { note = n; return this; }

        public Item danger() { danger = true; return this; }

        public Item check(boolean b) { checked = b; return this; }

        public Item run(Runnable r) { run = r; return this; }
    }

    private static final android.os.Handler MAIN =
            new android.os.Handler(android.os.Looper.getMainLooper());

    private static int dp(Activity a, float v) {
        return (int) (v * a.getResources().getDisplayMetrics().density + 0.5f);
    }

    private static ShapeDrawable roundRect(float r, int color) {
        float[] rr = new float[]{r, r, r, r, r, r, r, r};
        ShapeDrawable sd = new ShapeDrawable(new RoundRectShape(rr, null, null));
        sd.getPaint().setColor(color);
        return sd;
    }

    public static void show(final Activity a, String title, String sub, ArrayList<Item> items) {
        if (a == null || a.isFinishing()) return;

        final Dialog dlg = new Dialog(a);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dlg.setCanceledOnTouchOutside(true);

        FrameLayout wrap = new FrameLayout(a);
        wrap.setPadding(dp(a, 10), 0, dp(a, 10), dp(a, 14) + navBottom(a));

        final LinearLayout card = new LinearLayout(a);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(new PanelBg(Skin.cardTop(), Skin.cardBot(), dp(a, 22)));
        card.setClipToOutline(true);
        card.setElevation(dp(a, 18));

        // 顶部小把手
        LinearLayout handleRow = new LinearLayout(a);
        handleRow.setGravity(Gravity.CENTER);
        handleRow.setPadding(0, dp(a, 9), 0, dp(a, 3));
        View handle = new View(a);
        GradientDrawable hb = new GradientDrawable();
        hb.setColor(Skin.ink(0x30));
        hb.setCornerRadius(dp(a, 2));
        handle.setBackground(hb);
        handleRow.addView(handle, new LinearLayout.LayoutParams(dp(a, 34), dp(a, 4)));
        card.addView(handleRow);

        if (title != null && title.length() > 0) {
            TextView t = new TextView(a);
            t.setText(title);
            t.setTextColor(Skin.text());
            t.setTextSize(15.5f);
            t.setTypeface(null, android.graphics.Typeface.BOLD);
            t.setSingleLine(true);
            t.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
            t.setIncludeFontPadding(false);
            t.setPadding(dp(a, 20), dp(a, 12), dp(a, 20), sub == null ? dp(a, 10) : dp(a, 2));
            card.addView(t);
        }
        if (sub != null && sub.length() > 0) {
            TextView s = new TextView(a);
            s.setText(sub);
            s.setTextColor(Skin.mute());
            s.setTextSize(11.5f);
            s.setSingleLine(true);
            s.setEllipsize(android.text.TextUtils.TruncateAt.END);
            s.setIncludeFontPadding(false);
            s.setPadding(dp(a, 20), 0, dp(a, 20), dp(a, 10));
            card.addView(s);
        }

        ScrollView sv = new ScrollView(a);
        sv.setVerticalScrollBarEnabled(false);
        sv.setClipToPadding(false);
        LinearLayout rows = new LinearLayout(a);
        rows.setOrientation(LinearLayout.VERTICAL);
        sv.addView(rows, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        for (int i = 0; i < items.size(); i++) {
            final Item it = items.get(i);
            LinearLayout row = new LinearLayout(a);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(dp(a, 50));
            row.setPadding(dp(a, 18), dp(a, 10), dp(a, 16), dp(a, 10));
            row.setClickable(true);
            row.setFocusable(true);
            // 水墨按压：整行圆角遮罩
            RippleDrawable rip = new RippleDrawable(ColorStateList.valueOf(Skin.ink(0x18)),
                    null, roundRect(dp(a, 12), 0xFFFFFFFF));
            row.setBackground(rip);

            if (it.icon != null && it.icon.length() > 0) {
                TextView ic = new TextView(a);
                ic.setText(it.icon);
                ic.setTextSize(15);
                ic.setAlpha(it.danger ? 1f : 0.95f);
                ic.setGravity(Gravity.CENTER);
                ic.setIncludeFontPadding(false);
                row.addView(ic, new LinearLayout.LayoutParams(dp(a, 26),
                        ViewGroup.LayoutParams.WRAP_CONTENT));
            }

            TextView label = new TextView(a);
            label.setText(it.label);
            label.setTextColor(it.danger ? Skin.danger() : Skin.text());
            label.setTextSize(14.5f);
            label.setIncludeFontPadding(false);
            row.addView(label, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            String right = it.checked ? "✓" : it.note;
            if (right != null && right.length() > 0) {
                TextView nt = new TextView(a);
                nt.setText(right);
                nt.setTextSize(12);
                nt.setTextColor(it.checked ? Skin.sheetAccent() : Skin.mute());
                nt.setIncludeFontPadding(false);
                nt.setPadding(dp(a, 10), 0, 0, 0);
                row.addView(nt, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            }

            row.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    dismiss(dlg, card);
                    if (it.run != null) {
                        MAIN.postDelayed(it.run, 130);
                    }
                }
            });
            rows.addView(row, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            if (i < items.size() - 1) {
                View line = new View(a);
                line.setBackgroundColor(Skin.ink(0x12));
                LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(a, 1)));
                llp.leftMargin = dp(a, 18);
                rows.addView(line, llp);
            }
        }
        card.addView(sv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 取消
        View cut = new View(a);
        cut.setBackgroundColor(Skin.ink(0x14));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(a, 1)));
        card.addView(cut, clp);

        TextView cancel = new TextView(a);
        cancel.setText("取消");
        cancel.setTextSize(14.5f);
        cancel.setTextColor(Skin.mute());
        cancel.setGravity(Gravity.CENTER);
        cancel.setIncludeFontPadding(false);
        cancel.setMinHeight(dp(a, 48));
        cancel.setClickable(true);
        cancel.setBackground(new RippleDrawable(ColorStateList.valueOf(Skin.ink(0x14)), null,
                roundRect(dp(a, 16), 0xFFFFFFFF)));
        cancel.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { dismiss(dlg, card); }
        });
        card.addView(cancel, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        FrameLayout.LayoutParams cardLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cardLp.gravity = Gravity.BOTTOM;
        wrap.addView(card, cardLp);
        dlg.setContentView(wrap);
        glassWindow(a, dlg);
        card.setClickable(true);
        wrap.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { dismiss(dlg, card); }
        });

        // 项太多时让列表自己滚，别把整屏顶满
        int screenH = a.getResources().getDisplayMetrics().heightPixels;
        int maxH = (int) (screenH * 0.66f);
        int est = dp(a, 46) + (title != null ? dp(a, 34) : 0)
                + (sub != null ? dp(a, 22) : 0) + items.size() * dp(a, 51) + dp(a, 48);
        if (est > maxH) {
            sv.getLayoutParams().height = maxH - dp(a, 46) - dp(a, 48)
                    - (title != null ? dp(a, 34) : 0);
        }

        dlg.show();
        glassPanel(a, dlg, card, 22);

        // 弹入动画：从下方 48dp 处升起 + 淡入
        card.setAlpha(0f);
        card.setTranslationY(dp(a, 64));
        card.animate().alpha(1f).translationY(0f).setDuration(Fx.PANEL_IN)
                .setInterpolator(Fx.EASE_SOFT).start();
    }

    private static void dismiss(final Dialog dlg, View card) {
        try {
            card.animate().alpha(0f).translationY(40 * card.getResources()
                    .getDisplayMetrics().density).setDuration(Fx.PANEL_OUT)
                    .setInterpolator(Fx.EASE).start();
            card.postDelayed(new Runnable() {
                public void run() {
                    try { dlg.dismiss(); } catch (Throwable t) { }
                }
            }, 130);
        } catch (Throwable t) {
            try { dlg.dismiss(); } catch (Throwable t2) { }
        }
    }

    // ================= 窗口背后的模糊 =================

    /**
     * 给对话框窗口挂玻璃底：窗口铺满全屏，把背后界面拍下来糊掉、稍微提亮，
     * 再压一层薄暗，卡片本身半透明 —— 面板看起来就是浮在毛玻璃上。
     *
     * 不用系统 FLAG_BLUR_BEHIND：各家 ROM 对它支持不一，小米这边经常直接没反应，
     * 与其赌系统，不如自己拍自己糊，效果稳定，代价是一帧的截图时间。
     */
    public static void glassWindow(Activity a, Dialog dlg) {
        if (a == null || dlg == null) return;
        Window w = dlg.getWindow();
        if (w == null) return;
        w.setFormat(PixelFormat.TRANSLUCENT);
        WindowManager.LayoutParams lp = w.getAttributes();
        lp.dimAmount = 0f;
        lp.width = WindowManager.LayoutParams.MATCH_PARENT;
        lp.height = WindowManager.LayoutParams.MATCH_PARENT;
        lp.gravity = Gravity.CENTER;
        lp.flags |= WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS;
        w.setAttributes(lp);
        w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        if (Build.VERSION.SDK_INT >= 31) {
            try {
                w.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND);
                w.setBackgroundBlurRadius((int) dpF(a, 26));
            } catch (Throwable t) { }
        }
        if (Build.VERSION.SDK_INT >= 30) {
            try { w.setDecorFitsSystemWindows(false); } catch (Throwable t) { }
        }
        w.setBackgroundDrawable(new ColorDrawable(Skin.light() ? 0x6607080B : 0x9C0A0C10));
    }

    /** 只负责整屏压暗的那层底，压暗进度可动画。 */
    static final class DimBg extends Drawable {
        private final Paint p = new Paint();
        private float dim = 1f;
        void setDim(float d) { dim = d; invalidateSelf(); }
        @Override
        public void draw(Canvas c) {
            c.drawColor(Color.argb((int) (0x74 * Math.min(1f, Math.max(0f, dim))),
                    0x0A, 0x0C, 0x10));
        }
        @Override public void setAlpha(int alpha) { }
        @Override public void setColorFilter(ColorFilter cf) { }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    /** 正在被 GPU 实时模糊的背景视图，关窗时要还回去。 */
    private static View BLURRED;
    private static Object BLUR_OWNER;

    public static void clearBackdropBlur() {
        View v = BLURRED;
        BLURRED = null;
        BLUR_OWNER = null;
        if (v != null) {
            try { Blur31.clear(v); } catch (Throwable t) { }
        }
    }

    /** 毛玻璃只从这块视图取景（文件列表容器），位置和缩放都按它自己的坐标算。 */
    public static View glassSource;

    /**
     * 真正走 GPU 的毛玻璃：一块盖满窗口的 View，每帧把背后的列表画到自己身上，
     * 再挂 RenderEffect 让系统在渲染线程上模糊。
     * 没有任何截图、缓存、定时器，所以永远是"当下背后是什么就糊什么"。
     */
    static final class LiveGlass extends View {
        private View src, card;
        private float rad;
        private final RectF r = new RectF();
        private final Path cp = new Path();
        private final int[] loc = new int[2];
        Runnable onFail;
        private boolean dead;

        LiveGlass(Context c) { super(c); setClickable(false); setFocusable(false); }

        void bind(View src, View card, float rad) {
            this.src = src;
            this.card = card;
            this.rad = rad;
        }

        /** 还需要再排一帧：没量好尺寸、还在弹入，都不算定稿。 */
        static boolean keep(int w, float alpha, float ty) {
            return w <= 0 || alpha < 0.999f || Math.abs(ty) > 0.5f;
        }

        @Override
        protected void onDraw(Canvas c) {
            View s = src, k = card;
            if (s == null) return;
            if (k == null || k.getWidth() <= 0) {
                // 关键：第一次绘制时卡片往往还没量出尺寸，这里必须继续排帧，
                // 否则这一层就永远空着，面板只剩底下那张自绘毛玻璃 ——
                // 表现就是"第一次呼出偏灰，点一下（触发重绘）才变成实时玻璃"。
                if (keep(k == null ? 0 : k.getWidth(),
                        k == null ? 0f : k.getAlpha(),
                        k == null ? 0f : k.getTranslationY())) {
                    postInvalidateOnAnimation();
                }
                return;
            }
            View p = (View) k.getParent();
            if (p == null) return;
            p.getLocationInWindow(loc);
            float l = loc[0] + k.getLeft() + k.getTranslationX();
            float t = loc[1] + k.getTop() + k.getTranslationY();
            r.set(l, t, l + k.getWidth(), t + k.getHeight());
            cp.reset();
            cp.addRoundRect(r, rad, rad, Path.Direction.CW);
            int save = c.save();
            c.clipPath(cp);
            // 画布原点对齐到窗口坐标，后面的 rect 才是同一套坐标
            getLocationInWindow(loc);
            c.translate(loc[0], loc[1]);
            s.getLocationInWindow(loc);
            c.translate(-loc[0], -loc[1]);
            try {
                s.draw(c);
            } catch (Throwable th) {
                if (!dead) {
                    dead = true;
                    if (onFail != null) post(onFail);   // 画不出来就退回自绘毛玻璃
                }
            }
            c.restoreToCount(save);
            save = c.save();
            c.clipPath(cp);
            c.drawColor(Skin.ink(0x0A));   // 玻璃上沿那点提亮
            c.restoreToCount(save);
            // 卡片还在弹入（透明度/位移没走完）就一直重画，玻璃跟着卡片走；
            // 落位之后停手 —— 面板是模态的，背后不会自己动，没必要空转。
            if (keep(k.getWidth(), k.getAlpha(), k.getTranslationY())) {
                postInvalidateOnAnimation();
            }
        }
    }

    /** 31+ 才能用的 RenderEffect，单独放一个类里，低版本连加载都不会加载它。 */
    private static final class Blur31 {
        static boolean apply(View v, float px, float sat) {
            try {
                android.graphics.RenderEffect blur = android.graphics.RenderEffect
                        .createBlurEffect(px, px, Shader.TileMode.CLAMP);
                float t = 1f - sat;
                float lr = 0.213f * t, lg = 0.715f * t, lb = 0.072f * t;
                float[] m = new float[] {
                        lr + sat, lg, lb, 0, 0,
                        lr, lg + sat, lb, 0, 0,
                        lr, lg, lb + sat, 0, 0,
                        0, 0, 0, 1, 0 };
                ColorFilter cf = new ColorMatrixColorFilter(new android.graphics.ColorMatrix(m));
                v.setRenderEffect(android.graphics.RenderEffect
                        .createColorFilterEffect(cf, blur));
                return true;
            } catch (Throwable t2) {
                return false;
            }
        }

        static void clear(View v) { v.setRenderEffect(null); }

        static boolean can() { return Build.VERSION.SDK_INT >= 31; }
    }

    public static void glassPanel(Activity a, Dialog dlg, final View card, float radiusDp) {
        if (a == null || dlg == null || card == null) return;
        final Window w = dlg.getWindow();
        if (w == null) return;

        final GlassBg bg = new GlassBg(a, dpF(a, radiusDp));
        bg.setDim(0f);
        w.setBackgroundDrawable(bg);
        android.animation.ValueAnimator dg = android.animation.ValueAnimator.ofFloat(0f, 1f);
        dg.setDuration(Fx.PANEL_IN);
        dg.setInterpolator(Fx.EASE);
        dg.addUpdateListener(new android.animation.ValueAnimator.AnimatorUpdateListener() {
            public void onAnimationUpdate(android.animation.ValueAnimator an) {
                bg.setDim((Float) an.getAnimatedValue());
            }
        });
        dg.start();

        ViewParent vp = card.getParent();
        LiveGlass live = null;
        if (glassSource != null && vp instanceof ViewGroup && Build.VERSION.SDK_INT >= 31) {
            live = new LiveGlass(a);
            live.bind(glassSource, card, dpF(a, radiusDp));
            ((ViewGroup) vp).addView(live, 0, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            if (!Blur31.apply(live, Math.max(10f, dpF(a, 15)), 1.28f)) {
                ((ViewGroup) vp).removeView(live);
                live = null;
            }
        }
        if (live != null) {
            final float rd = dpF(a, radiusDp);
            card.setBackground(new PanelBg(Skin.cardTopTranslucent(), Skin.cardBotTranslucent(), rd));
            final LiveGlass lg = live;
            card.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
                public void onLayoutChange(View v, int l, int t, int r, int b,
                                           int ol, int ot, int or, int ob) {
                    lg.invalidate();
                }
            });
            live.onFail = new Runnable() {
                public void run() { card.setBackground(new PanelBg(Skin.cardTop(), Skin.cardBot(), rd)); }
            };
            live.setAlpha(0f);
            live.animate().alpha(1f).setDuration(Fx.PANEL_IN)
                    .setInterpolator(Fx.EASE).start();
        }

        final Runnable place = new Runnable() {
            public void run() { place(bg, card); }
        };
        card.post(place);
        card.postDelayed(place, 320);
    }

    /** 卡片在窗口里的位置：只认布局坐标，不受 setTranslationY 影响。 */
    private static void place(GlassBg bg, View card) {
        if (card.getWidth() <= 0 || card.getHeight() <= 0) return;
        int[] p = new int[2];
        ViewParent vp = card.getParent();
        if (vp instanceof View) ((View) vp).getLocationInWindow(p);
        bg.setCard(p[0] + card.getLeft(), p[1] + card.getTop(),
                card.getWidth(), card.getHeight());
    }

    private static float dpF(Activity a, float v) {
        return v * a.getResources().getDisplayMetrics().density;
    }

    /** 面板底色：竖向渐变 + 顶部渗光 + 底部内阴影 + 1px 发丝边，玻璃感主要靠这几层。 */
    static class PanelBg extends Drawable {
        private final int top;
        private final int bottom;
        private final float radius;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private final Path clip = new Path();

        PanelBg(int top, int bottom, float radius) {
            this.top = top;
            this.bottom = bottom;
            this.radius = radius;
        }

        @Override
        public void draw(Canvas c) {
            r.set(getBounds());
            if (r.width() <= 0 || r.height() <= 0) return;
            p.setStyle(Paint.Style.FILL);
            p.setShader(new LinearGradient(r.left, r.top, r.left, r.bottom, top, bottom,
                    Shader.TileMode.CLAMP));
            c.drawRoundRect(r, radius, radius, p);

            int save = c.save();
            clip.reset();
            clip.addRoundRect(r, radius, radius, Path.Direction.CW);
            c.clipPath(clip);

            // 顶部渗光：玻璃的上沿被光照亮
            float gh = r.height() * 0.10f;
            p.setShader(new LinearGradient(0, r.top, 0, r.top + gh, Skin.ink(0x12), 0x00FFFFFF,
                    Shader.TileMode.CLAMP));
            c.drawRect(r.left, r.top, r.right, r.top + gh, p);

            // 底部内阴影：面板沉下去一点
            float sh = Math.min(r.height() * 0.12f, r.height());
            p.setShader(new LinearGradient(0, r.bottom - sh, 0, r.bottom, 0x00000000, (Skin.light() ? 0x1A000000 : 0x24000000),
                    Shader.TileMode.CLAMP));
            c.drawRect(r.left, r.bottom - sh, r.right, r.bottom, p);

            c.restoreToCount(save);

            p.setShader(null);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(1.5f);
            p.setColor(Skin.ink(0x30));
            r.inset(0.75f, 0.75f);
            c.drawRoundRect(r, radius, radius, p);
        }

        @Override
        public void setAlpha(int alpha) { }

        @Override
        public void setColorFilter(ColorFilter cf) { }

        @Override
        public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    /** 外部要用同一套面板底色（比如进度卡）。 */
    public static Drawable panel(Activity a, float radiusDp) {
        return new PanelBg(Skin.cardTop(), Skin.cardBot(), dpF(a, radiusDp));
    }

    /** 全屏压暗 + 卡片矩形内画糊掉的背景。 */
    static class GlassBg extends Drawable {
        private final Activity host;
        private Bitmap shot;
        private boolean tried;
        private boolean fromSource;
        private int srcW, srcH;
        private final float radius;
        private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
        private float dim = 1f;
        private final RectF card = new RectF();
        private final Rect src = new Rect();
        private final RectF dst = new RectF();
        private final Path clip = new Path();

        GlassBg(Activity host, float radius) {
            this.host = host;
            this.radius = radius;
        }

        /** 换一张更完整的背景：首帧往往拍不到列表内容，稍后再补一张。 */
        void setShot(Bitmap b) {
            if (b == null) return;
            shot = b;
            invalidateSelf();
        }

        boolean hasShot() { return shot != null && shot.getWidth() > 0; }

        /** 0～1：整屏压暗的进度，弹窗打开时从 0 淡到 1，不会"啪"一下变黑。 */
        void setDim(float k) {
            dim = k;
            invalidateSelf();
        }

        void setCard(int x, int y, int w, int h) {
            card.set(x, y, x + w, y + h);
            invalidateSelf();
        }

        @Override
        public void draw(Canvas c) {
            Rect b = getBounds();
            if (dim <= 0f) return;
            int a = (int) (0x9C * Math.min(1f, dim));
            c.drawColor(Color.argb(a, 0x0A, 0x0C, 0x10));
            if (card.width() <= 0 || card.height() <= 0) return;
            // 第一次真正绘制时才截图：这一刻背后的列表一定已经画完了，
            // 不会再出现"先呼出是块灰板、点一下才变成毛玻璃"的差别。
            if (!tried) {
                tried = true;
                Bitmap snap = blurSource();
                if (snap != null && !flat(snap)) { shot = snap; fromSource = true; }
                if (shot == null) {
                    snap = blurShot(host);
                    if (snap != null && !flat(snap)) shot = snap;
                }
            }
            if (shot == null || shot.isRecycled()) return;
            src.set(0, 0, shot.getWidth(), shot.getHeight());
            if (fromSource && glassSource != null
                    && glassSource.getWidth() > 0 && glassSource.getHeight() > 0) {
                srcW = glassSource.getWidth();
                srcH = glassSource.getHeight();
                int[] loc = new int[2];
                glassSource.getLocationInWindow(loc);
                dst.set(loc[0], loc[1], loc[0] + srcW, loc[1] + srcH);
                if (dst.width() <= 0 || dst.height() <= 0) dst.set(b);
            } else {
                dst.set(b);
            }
            int save = c.save();
            clip.reset();
            clip.addRoundRect(card, radius, radius, Path.Direction.CW);
            c.clipPath(clip);
            c.drawBitmap(shot, src, dst, paint);
            c.drawColor(Color.argb((int) (0x26 * Math.min(1f, dim)), 0x08, 0x0A, 0x0E));
            c.restoreToCount(save);
        }

        @Override
        public void setAlpha(int alpha) { }

        @Override
        public void setColorFilter(ColorFilter cf) { }

        @Override
        public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    /** 残影的目标观感：亮度（0~255）与局部起伏。 */
    private static final float GHOST_LUMA = 30f;
    private static final float GHOST_CONTRAST = 11f;
    private static final float GHOST_SAT = 1.35f;

    /**
     * 影调归一：把这张缩略图里"背景像素"的平均亮度和对比度拉到固定值。
     * 截图时列表刚淡入、半透明遮罩还没退干净、后台一堆窗口……都会让同一块面板
     * 一次偏灰一次偏实；归一之后不管截到什么，落到屏幕上的毛玻璃都是同一副样子。
     */
    private static Bitmap grade(Bitmap b) {
        int w = b.getWidth(), h = b.getHeight();
        long n = 0;
        double sum = 0, sum2 = 0;
        for (int y = 0; y < h; y += 2) {
            for (int x = 0; x < w; x += 2) {
                int c = b.getPixel(x, y);
                int l = (((c >> 16) & 0xFF) + ((c >> 8) & 0xFF) + (c & 0xFF)) / 3;
                if (l < 4 || l > 74) continue;   // 跳过纯黑和文字/图标
                n++;
                sum += l;
                sum2 += (double) l * l;
            }
        }
        if (n < 32) return b;
        double mean = sum / n;
        double sd = Math.sqrt(Math.max(0, sum2 / n - mean * mean));
        if (sd < 0.6) return b;
        float gain = (float) Math.min(2.6, Math.max(0.85, GHOST_CONTRAST / sd));
        float off = (float) (GHOST_LUMA - mean * gain);
        try {
            Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            // 提饱和：让透过玻璃的文件类型色块能认出来，和底栏玻璃保持一个调子
            float t = 1f - GHOST_SAT;
            float lr = 0.213f * t, lg2 = 0.715f * t, lb = 0.072f * t;
            float[] m = new float[] {
                    (lr + GHOST_SAT) * gain, lg2 * gain, lb * gain, 0, off,
                    lr * gain, (lg2 + GHOST_SAT) * gain, lb * gain, 0, off,
                    lr * gain, lg2 * gain, (lb + GHOST_SAT) * gain, 0, off,
                    0, 0, 0, 1, 0 };
            android.graphics.ColorMatrix cm = new android.graphics.ColorMatrix(m);
            Paint p = new Paint();
            p.setColorFilter(new ColorMatrixColorFilter(cm));
            new Canvas(out).drawBitmap(b, 0, 0, p);
            b.recycle();
            return out;
        } catch (Throwable t) {
            return b;
        }
    }

    /** 整张图是不是一片纯色（说明界面根本没画进来）。 */
    private static boolean flat(Bitmap b) {
        if (b == null) return true;
        int lo = 255, hi = 0;
        for (int i = 1; i < 8; i++) {
            for (int j = 1; j < 6; j++) {
                int c = b.getPixel(b.getWidth() * i / 8, b.getHeight() * j / 6);
                int l = ((c >> 16 & 0xFF) + (c >> 8 & 0xFF) + (c & 0xFF)) / 3;
                if (l < lo) lo = l;
                if (l > hi) hi = l;
            }
        }
        return hi - lo < 8;
    }

    /** 手势条 / 导航栏占了多高，底部面板要让开。 */
    public static int navBottom(Activity a) {
        if (Build.VERSION.SDK_INT < 30) return 0;
        try {
            WindowInsets wi = a.getWindow().getDecorView().getRootWindowInsets();
            if (wi == null) return 0;
            return wi.getInsets(WindowInsets.Type.navigationBars()).bottom;
        } catch (Throwable t) {
            return 0;
        }
    }

    /**
     * 只拍毛玻璃真正的取样源（左右两栏列表），缩到 1/5、糊掉、提亮、影调归一。
     * 用整窗截图会有两个毛病：状态栏、悬浮窗、上一次弹窗的残影都会混进来，
     * 而且换个时刻拍到的内容不一样，同一块面板就会一次偏实一次偏灰。
     */
    private static Bitmap blurSource() {
        View v = glassSource;
        if (v == null) return null;
        int w = v.getWidth(), h = v.getHeight();
        if (w <= 0 || h <= 0 || !v.isShown()) return null;
        try {
            int sw = Math.max(1, w / 5), sh = Math.max(1, h / 5);
            Bitmap small = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(small);
            c.scale(sw / (float) w, sh / (float) h);
            v.draw(c);
            boxBlur(small, 5);
            lift(small, 1.16f, 8);
            Bitmap out = grade(small);
            LAST_SRC_W = w;
            LAST_SRC_H = h;
            return out;
        } catch (Throwable t) {
            return null;
        }
    }

    private static int LAST_SRC_W, LAST_SRC_H;

    /** 把当前界面缩小拍一张、糊掉、再整体提亮一点。 */
    private static Bitmap blurShot(Activity a) {
        try {
            View root = a.getWindow().getDecorView();
            int w = root.getWidth();
            int h = root.getHeight();
            if (w <= 0 || h <= 0) return null;
            int sw = Math.max(1, w / 5);
            int sh = Math.max(1, h / 5);
            Bitmap small = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(small);
            c.scale(sw / (float) w, sh / (float) h);
            root.draw(c);
            boxBlur(small, 5);
            lift(small, 1.16f, 8);
            return grade(small);
        } catch (Throwable t) {
            return null;
        }
    }

    /** 提亮 + 轻微加白，暗色界面糊完才不会是一团死黑。 */
    private static void lift(Bitmap bmp, float gain, int add) {
        int w = bmp.getWidth();
        int h = bmp.getHeight();
        int[] px = new int[w * h];
        bmp.getPixels(px, 0, w, 0, 0, w, h);
        for (int i = 0; i < px.length; i++) {
            int p = px[i];
            int a = (p >>> 24) & 0xFF;
            int r = (int) (((p >> 16) & 0xFF) * gain) + add;
            int g = (int) (((p >> 8) & 0xFF) * gain) + add;
            int b = (int) ((p & 0xFF) * gain) + add;
            if (r > 255) r = 255;
            if (g > 255) g = 255;
            if (b > 255) b = 255;
            px[i] = (a << 24) | (r << 16) | (g << 8) | b;
        }
        bmp.setPixels(px, 0, w, 0, 0, w, h);
    }

    /** 三趟横向+纵向的滑块模糊。 */
    private static void boxBlur(Bitmap bmp, int r) {
        int w = bmp.getWidth();
        int h = bmp.getHeight();
        if (w < 2 || h < 2) return;
        int[] px = new int[w * h];
        int[] tmp = new int[w * h];
        bmp.getPixels(px, 0, w, 0, 0, w, h);
        for (int pass = 0; pass < 3; pass++) {
            blurPass(px, tmp, w, h, r, true);
            blurPass(tmp, px, w, h, r, false);
        }
        bmp.setPixels(px, 0, w, 0, 0, w, h);
    }

    private static void blurPass(int[] src, int[] dst, int w, int h, int r, boolean horiz) {
        int n = horiz ? w : h;
        int lines = horiz ? h : w;
        int div = r * 2 + 1;
        for (int l = 0; l < lines; l++) {
            for (int i = 0; i < n; i++) {
                int a = 0, rr = 0, gg = 0, bb = 0, cnt = 0;
                for (int k = -r; k <= r; k++) {
                    int j = i + k;
                    if (j < 0) j = 0;
                    if (j >= n) j = n - 1;
                    int p = horiz ? src[l * w + j] : src[j * w + l];
                    a += (p >>> 24) & 0xFF;
                    rr += (p >> 16) & 0xFF;
                    gg += (p >> 8) & 0xFF;
                    bb += p & 0xFF;
                    cnt++;
                }
                int out = ((a / cnt) << 24) | ((rr / cnt) << 16) | ((gg / cnt) << 8) | (bb / cnt);
                int idx = horiz ? l * w + i : i * w + l;
                dst[idx] = out;
            }
        }
    }

    // ================= 居中卡片：确认 / 输入 / 提示 =================

    public interface TextCallback {
        void onText(String text);
    }

    private static Drawable cardBg(Activity a) {
        return new PanelBg(Skin.cardTop(), Skin.cardBot(), dp(a, 20));
    }

    private static TextView titleView(Activity a, String title) {
        TextView t = new TextView(a);
        t.setText(title);
        t.setTextColor(Skin.text());
        t.setTextSize(15.5f);
        t.setTypeface(null, android.graphics.Typeface.BOLD);
        t.setIncludeFontPadding(false);
        t.setPadding(dp(a, 20), dp(a, 18), dp(a, 20), dp(a, 10));
        return t;
    }

    private static TextView button(Activity a, String label, boolean accent, boolean danger,
                                   View.OnClickListener l) {
        TextView b = new TextView(a);
        b.setText(label);
        b.setTextSize(14);
        b.setTextColor(danger ? Skin.danger() : (accent ? Skin.sheetAccent() : Skin.mute()));
        b.setGravity(Gravity.CENTER);
        b.setIncludeFontPadding(false);
        b.setPadding(dp(a, 14), dp(a, 10), dp(a, 14), dp(a, 10));
        b.setClickable(true);
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(Skin.ink(0x14)), null,
                roundRect(dp(a, 14), 0xFFFFFFFF)));
        b.setOnClickListener(l);
        return b;
    }

    private static Dialog baseDialog(Activity a) {
        Dialog dlg = new Dialog(a);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        Window w = dlg.getWindow();
        if (w != null) w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        dlg.setCanceledOnTouchOutside(true);
        return dlg;
    }

    private static void popIn(Activity a, View card) {
        card.setAlpha(0f);
        card.setScaleX(0.93f);
        card.setScaleY(0.93f);
        card.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(Fx.PANEL_IN)
                .setInterpolator(Fx.EASE_SOFT).start();
    }

    /**
     * 居中提示卡：一段说明文字 + 若干文字按钮（最后一个一般是"关闭/取消"）。
     * labels 传 null 就是只有「好」。
     */
    public static void message(final Activity a, String title, String msg,
                               final String[] labels, final Runnable[] runs) {
        if (a == null || a.isFinishing()) return;
        final Dialog dlg = baseDialog(a);
        FrameLayout wrap = new FrameLayout(a);
        int side = dp(a, 26);
        wrap.setPadding(side, 0, side, 0);

        final LinearLayout card = new LinearLayout(a);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(cardBg(a));
        card.setClipToOutline(true);
        card.setElevation(dp(a, 20));
        card.addView(titleView(a, title));

        TextView body = new TextView(a);
        body.setText(msg);
        body.setTextColor(Skin.light() ? 0xFF5D626C : 0xFFB9BDC7);
        body.setTextSize(12.8f);
        body.setLineSpacing(dp(a, 3), 1f);
        body.setIncludeFontPadding(false);
        body.setPadding(dp(a, 20), 0, dp(a, 20), dp(a, 6));
        body.setTextIsSelectable(true);

        ScrollView sv = new ScrollView(a);
        sv.setVerticalScrollBarEnabled(false);
        sv.addView(body, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        final int maxH = (int) (a.getResources().getDisplayMetrics().heightPixels * 0.42f);
        card.addView(sv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout bar = new LinearLayout(a);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(a, 8), dp(a, 6), dp(a, 8), dp(a, 10));
        final String[] ls = labels == null ? new String[]{"好"} : labels;
        for (int i = 0; i < ls.length; i++) {
            final int idx = i;
            boolean last = i == ls.length - 1;
            boolean danger = ls[i].contains("删除") || ls[i].contains("清空");
            boolean accent = last && !danger;
            bar.addView(button(a, ls[i], accent, danger, new View.OnClickListener() {
                public void onClick(View v) {
                    dismiss(dlg, card);
                    if (runs != null && idx < runs.length && runs[idx] != null) {
                        MAIN.postDelayed(runs[idx], 120);
                    }
                }
            }));
        }
        card.addView(bar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        FrameLayout.LayoutParams cardLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cardLp.gravity = Gravity.BOTTOM;
        wrap.addView(card, cardLp);
        dlg.setContentView(wrap);
        glassWindow(a, dlg);
        card.setClickable(true);
        wrap.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { dismiss(dlg, card); }
        });
        dlg.show();
        glassPanel(a, dlg, card, 20);
        popIn(a, card);
        sv.post(new Runnable() {
            public void run() {
                if (sv.getHeight() > maxH) {
                    ViewGroup.LayoutParams lp = sv.getLayoutParams();
                    lp.height = maxH;
                    sv.setLayoutParams(lp);
                }
            }
        });
    }

    /** 居中输入卡：单行文本框 + 取消/确定。 */
    public static void prompt(final Activity a, String title, String value, String hint,
                              String okText, final TextCallback cb) {
        if (a == null || a.isFinishing()) return;
        final Dialog dlg = baseDialog(a);
        FrameLayout wrap = new FrameLayout(a);
        int side = dp(a, 26);
        wrap.setPadding(side, 0, side, 0);

        final LinearLayout card = new LinearLayout(a);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(cardBg(a));
        card.setClipToOutline(true);
        card.setElevation(dp(a, 20));
        card.addView(titleView(a, title));

        final android.widget.EditText et = new android.widget.EditText(a);
        et.setText(value == null ? "" : value);
        et.setHint(hint == null ? "" : hint);
        et.setHintTextColor(Skin.faint());
        et.setTextColor(Skin.text());
        et.setTextSize(14);
        et.setSingleLine(true);
        et.setSelectAllOnFocus(true);
        et.setIncludeFontPadding(false);
        et.setPadding(dp(a, 14), dp(a, 12), dp(a, 14), dp(a, 12));
        et.setBackground(roundRect(dp(a, 12), Skin.fieldBg()));
        et.setInputType(android.text.InputType.TYPE_CLASS_TEXT);
        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        elp.leftMargin = dp(a, 20);
        elp.rightMargin = dp(a, 20);
        card.addView(et, elp);

        LinearLayout bar = new LinearLayout(a);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(a, 8), dp(a, 10), dp(a, 8), dp(a, 10));
        bar.addView(button(a, "取消", false, false, new View.OnClickListener() {
            public void onClick(View v) { dismiss(dlg, card); }
        }));
        bar.addView(button(a, okText == null ? "确定" : okText, true, false,
                new View.OnClickListener() {
                    public void onClick(View v) {
                        String t = et.getText().toString().trim();
                        dismiss(dlg, card);
                        if (cb != null && t.length() > 0) cb.onText(t);
                    }
                }));
        card.addView(bar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        FrameLayout.LayoutParams cardLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cardLp.gravity = Gravity.BOTTOM;
        wrap.addView(card, cardLp);
        dlg.setContentView(wrap);
        glassWindow(a, dlg);
        card.setClickable(true);
        wrap.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { dismiss(dlg, card); }
        });
        dlg.show();
        glassPanel(a, dlg, card, 20);
        popIn(a, card);
        et.requestFocus();
        Window w = dlg.getWindow();
        if (w != null) w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
    }

    /** 便捷列表：只给标题 + 文案 + 回调，图标按序号自动留空。 */
    public static void list(Activity a, String title, String sub, String[] items,
                            int checked, Runnable[] runs) {
        ArrayList<Item> list = new ArrayList<Item>();
        for (int i = 0; i < items.length; i++) {
            Item it = new Item(null, items[i]);
            if (checked >= 0) it.check(checked == i);
            if (runs != null && i < runs.length) it.run = runs[i];
            list.add(it);
        }
        show(a, title, sub, list);
    }

}
