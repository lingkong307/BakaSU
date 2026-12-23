package com.filebox.lite;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.PixelFormat;
import android.widget.FrameLayout;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.text.Spannable;
import android.text.SpannableString;
import android.text.style.ImageSpan;

import java.io.File;
import java.io.FileOutputStream;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class FileAdapter extends BaseAdapter {

    private final Context ctx;
    private final ArrayList<FileItem> data = new ArrayList<FileItem>();
    public String highlight;      // 外部"定位到文件"时闪一下的那一行
    public final HashSet<String> selected = new HashSet<String>();
    public boolean selecting = false;

    private final boolean compact;

    /** 安装包的真实图标：按路径缓存，解析过一次就不再解第二次。 */
    private static final ConcurrentHashMap<String, Drawable> APK_ICON =
            new ConcurrentHashMap<String, Drawable>();
    private static final HashSet<String> APK_WAIT = new HashSet<String>();
    /** 解析失败的（xapk/aab、坏包、没权限的深目录），记住别再反复试。 */
    private static final HashSet<String> APK_FAIL = new HashSet<String>();
    private static final ExecutorService POOL = Executors.newFixedThreadPool(2);
    private final android.os.Handler ui =
            new android.os.Handler(android.os.Looper.getMainLooper());

    public FileAdapter(Context c) {
        this(c, false);
    }

    public FileAdapter(Context c, boolean compact) {
        this.ctx = c;
        this.compact = compact;
    }

    public void setData(ArrayList<FileItem> list) {
        data.clear();
        if (list != null) data.addAll(list);
        notifyDataSetChanged();
    }

    public ArrayList<FileItem> getData() {
        return data;
    }

    public FileItem get(int i) {
        return data.get(i);
    }

    @Override
    public int getCount() { return data.size(); }

    @Override
    public Object getItem(int position) { return data.get(position); }

    @Override
    public long getItemId(int position) { return position; }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        LinearLayout row;
        if (convertView == null) {
            row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(12), 0, dp(12), 0);
            row.setMinimumHeight(dp(compact ? 44 : 54));

            // 图标：圆角色块 + 线描图标；安装包解析出真图标后换成真图标
            FrameLayout box = new FrameLayout(ctx);
            box.setTag("iconbox");
            TypeIcon ti = new TypeIcon(ctx);
            ti.setTag("type");
            int glyph = dp(compact ? 17 : 22);
            box.addView(ti, new FrameLayout.LayoutParams(glyph, glyph, Gravity.CENTER));
            android.widget.ImageView iv = new android.widget.ImageView(ctx);
            iv.setTag("apk");
            iv.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
            iv.setVisibility(View.GONE);
            box.addView(iv, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            int boxSize = dp(compact ? 25 : 32);
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(boxSize, boxSize);
            row.addView(box, blp);

            LinearLayout col = new LinearLayout(ctx);
            col.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            clp.leftMargin = dp(compact ? 8 : 12);
            row.addView(col, clp);

            TextView name = new TextView(ctx);
            name.setTag("name");
            name.setTextColor(Skin.textRow());
            name.setTextSize(compact ? 12.5f : 14.5f);
            name.setSingleLine(true);
            name.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
            name.setIncludeFontPadding(false);
            col.addView(name);

            TextView sub = new TextView(ctx);
            sub.setTag("sub");
            sub.setTextColor(Skin.mute());
            sub.setTextSize(compact ? 9 : 11);
            sub.setSingleLine(true);
            sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
            sub.setIncludeFontPadding(false);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            slp.topMargin = dp(compact ? 2 : 3);
            col.addView(sub, slp);
        } else {
            row = (LinearLayout) convertView;
        }

        FileItem it = data.get(position);
        FrameLayout box = (FrameLayout) row.findViewWithTag("iconbox");
        TypeIcon ti = (TypeIcon) row.findViewWithTag("type");
        android.widget.ImageView iv = (android.widget.ImageView) row.findViewWithTag("apk");
        TextView name = (TextView) row.findViewWithTag("name");
        TextView sub = (TextView) row.findViewWithTag("sub");

        boolean pack = !it.dir && ArchiveUtil.isArchive(it.name)
                && !it.name.toLowerCase().endsWith(".apk")
                && !it.name.toLowerCase().endsWith(".xapk");
        boolean pkg = !it.dir && !it.link && isPkg(it.name);
        if (pkg) {
            Drawable d = APK_ICON.get(it.path);
            iv.setImageDrawable(d != null ? d : new ApkIcon());
            iv.setVisibility(View.VISIBLE);
            ti.setVisibility(View.GONE);
            box.setBackground(null);
            if (d == null) {
                synchronized (APK_FAIL) {
                    if (!APK_FAIL.contains(it.path)) loadApkIcon(it.path);
                }
            }
        } else {
            int kind = kindOf(it);
            ti.setKind(kind);
            ti.setVisibility(View.VISIBLE);
            iv.setVisibility(View.GONE);
            box.setBackground(chip(kind));
        }

        name.setText(it.name);
        sub.setText(pack ? "压缩包 · " + it.brief() : it.brief());

        boolean sel = selecting && selected.contains(it.path);
        boolean hl = highlight != null && highlight.equals(it.path);
        row.setBackground(rowBg(sel, hl));
        return row;
    }

    /** 圆角色块底：同一套图标在深色列表里才不像贴纸。 */
    private GradientDrawable chip(int kind) {
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(10));
        g.setColor((TypeIcon.color(kind) & 0x00FFFFFF) | (Skin.light() ? 0x22000000 : 0x26000000));
        return g;
    }

    /** 行底：选中态（描边 + 左侧竖条）、定位高亮、常态下方的 1px 分隔线。 */
    private Drawable rowBg(boolean sel, boolean hl) {
        RowBg bg = new RowBg(sel, hl, dp(9), dp(12), dp(compact ? 44 : 56));
        GradientDrawable mask = new GradientDrawable();
        mask.setCornerRadius(dp(9));
        mask.setColor(0xFFFFFFFF);
        return new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(Skin.ink(0x1F)), bg, mask);
    }

    private static class RowBg extends Drawable {
        private final boolean sel;
        private final boolean hl;
        private final float r;
        private final int inset;
        private final int left;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();

        RowBg(boolean sel, boolean hl, float r, int inset, int left) {
            this.sel = sel;
            this.hl = hl;
            this.r = r;
            this.inset = inset;
            this.left = left;
        }

        @Override
        public void draw(Canvas c) {
            Rect b = getBounds();
            if (sel || hl) {
                rect.set(b.left + 1, b.top + 2, b.right - 1, b.bottom - 2);
                p.setStyle(Paint.Style.FILL);
                p.setColor(Skin.light() ? Skin.accentA(0x2A) : 0x3A4C8DFF);
                c.drawRoundRect(rect, r, r, p);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(1.2f);
                p.setColor(sel ? Skin.accentA(Skin.light() ? 0x88 : 0x59)
                        : (Skin.light() ? Skin.accentA(0x50) : 0xC66EA8FF));
                c.drawRoundRect(rect, r, r, p);
                if (sel) {
                    // 左侧竖条：选中一行时不用看颜色深浅去猜
                    p.setStyle(Paint.Style.FILL);
                    p.setColor(Skin.accent());
                    rect.set(b.left + 1.5f, b.centerY() - (b.height() - 18) / 2f,
                            b.left + 4.5f, b.centerY() + (b.height() - 18) / 2f);
                    c.drawRoundRect(rect, 2f, 2f, p);
                }
            } else {
                p.setStyle(Paint.Style.FILL);
                p.setColor(Skin.ink(0x0D));
                c.drawRect((float) (b.left + left), (float) (b.bottom - 1), (float) (b.right - inset), (float) b.bottom, p);
            }
        }

        @Override
        public void setAlpha(int alpha) { }

        @Override
        public void setColorFilter(ColorFilter cf) { }

        @Override
        public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    /** 文件 → 图标种类。apk 走真图标，这里只在兜底时才用得上。 */
    static int kindOf(FileItem it) {
        if (it == null) return TypeIcon.KIND_DOC;
        if (it.dir) return TypeIcon.KIND_FOLDER;
        if (it.link) return TypeIcon.KIND_LINK;
        String e = ext(it.name);
        if (has(PKG, e)) return TypeIcon.KIND_APK;
        if (e.equals("pdf")) return TypeIcon.KIND_PDF;
        if (has(IMG, e)) return TypeIcon.KIND_IMAGE;
        if (has(VID, e)) return TypeIcon.KIND_VIDEO;
        if (has(AUD, e)) return TypeIcon.KIND_AUDIO;
        if (has(SHEET, e)) return TypeIcon.KIND_SHEET;
        if (has(SLIDE, e)) return TypeIcon.KIND_SLIDE;
        if (has(DOC, e)) return TypeIcon.KIND_DOC;
        if (has(FONT, e)) return TypeIcon.KIND_FONT;
        if (has(DBF, e)) return TypeIcon.KIND_DB;
        if (has(CODE, e)) return TypeIcon.KIND_CODE;
        if (has(TXT, e)) return TypeIcon.KIND_TEXT;
        if (has(DISC, e)) return TypeIcon.KIND_DISC;
        if (ArchiveUtil.isArchive(it.name)) return TypeIcon.KIND_ARCHIVE;
        return TypeIcon.KIND_DOC;
    }

    private static final String[] IMG = {"png", "jpg", "jpeg", "gif", "webp", "bmp", "heic", "heif",
            "svg", "ico", "avif", "jfif", "wbmp"};
    private static final String[] VID = {"mp4", "mkv", "avi", "mov", "webm", "3gp", "ts", "flv",
            "m4v", "wmv", "mpg", "mpeg", "rmvb", "rm"};
    private static final String[] AUD = {"mp3", "flac", "wav", "m4a", "aac", "ogg", "ape", "opus",
            "mid", "midi", "amr", "wma"};
    private static final String[] TXT = {"txt", "log", "ini", "conf", "cfg", "json", "xml", "yml",
            "yaml", "properties", "md", "markdown", "htm", "html", "css", "csv"};
    private static final String[] CODE = {"sh", "bash", "zsh", "py", "js", "mjs", "ts", "jsx", "tsx",
            "lua", "pl", "rb", "php", "java", "kt", "c", "cc", "cpp", "h", "hpp", "go", "rs",
            "smali", "gradle", "mk", "makefile", "sql", "patch", "diff", "toml"};
    private static final String[] DOC = {"doc", "docx", "rtf", "odt", "wps", "pages"};
    private static final String[] SHEET = {"xls", "xlsx", "ods", "et", "numbers"};
    private static final String[] SLIDE = {"ppt", "pptx", "odp", "dps", "key"};
    private static final String[] FONT = {"ttf", "otf", "woff", "woff2", "ttc", "fon"};
    private static final String[] DBF = {"db", "sqlite", "sqlite3", "mdb", "realm"};
    private static final String[] DISC = {"iso", "img", "bin", "vhd", "vmdk", "dmg", "wim", "gz.001"};
    private static final String[] PKG = {"apk", "apks", "xapk", "apkm", "aab"};

    private static boolean has(String[] arr, String e) {
        for (int i = 0; i < arr.length; i++) if (arr[i].equals(e)) return true;
        return false;
    }

    /** 每种文件给一个能一眼认出来的标记，别整屏都是同一张白纸。 */
    static String typeIcon(FileItem it) {
        if (it == null) return "📄";
        if (it.dir) return "📁";
        if (it.link) return "🔗";
        String e = ext(it.name);
        if (has(PKG, e)) return "▣";
        if (e.equals("pdf")) return "📕";
        if (has(IMG, e)) return "🖼";
        if (has(VID, e)) return "🎬";
        if (has(AUD, e)) return "🎵";
        if (has(SHEET, e)) return "📊";
        if (has(SLIDE, e)) return "📙";
        if (has(DOC, e)) return "📘";
        if (has(FONT, e)) return "🔤";
        if (has(DBF, e)) return "🗄";
        if (has(CODE, e)) return "📜";
        if (has(TXT, e)) return "📄";
        if (has(DISC, e)) return "💿";
        if (ArchiveUtil.isArchive(it.name)) return "📦";
        return "📄";
    }

    static boolean isPkg(String name) {
        if (name == null) return false;
        return has(PKG, ext(name));
    }

    static String ext(String name) {
        String n = name == null ? "" : name.toLowerCase();
        int dot = n.lastIndexOf('.');
        return dot > 0 && dot + 1 < n.length() ? n.substring(dot + 1) : "";
    }

    private void loadApkIcon(final String path) {
        synchronized (APK_WAIT) {
            if (APK_ICON.containsKey(path) || APK_WAIT.contains(path)) return;
            APK_WAIT.add(path);
        }
        POOL.execute(new Runnable() {
            public void run() {
                Drawable d = readIcon(path);
                // /data/app/<随机>/包名-后缀/base.apk：已装的同一个应用，直接问系统要图标，不用抄文件
                if (d == null) d = readIconByPackage(path);
                if (d == null && Shell.hasRoot()) d = readIconViaRoot(path);
                synchronized (APK_WAIT) {
                    APK_WAIT.remove(path);
                    if (d != null) {
                        APK_ICON.put(path, d);
                    } else {
                        synchronized (APK_FAIL) { APK_FAIL.add(path); }
                    }
                }
                if (d != null) {
                    ui.post(new Runnable() {
                        public void run() { notifyDataSetChanged(); }
                    });
                }
            }
        });
    }

    /**
     * 从 /data/app 的目录名里认出包名（com.foo-abc123 这种），
     * 已装应用直接取系统里现成的图标，既准又快，省掉一次整包拷贝。
     */
    private Drawable readIconByPackage(String path) {
        try {
            String p = path == null ? "" : path;
            if (!p.startsWith("/data/app/")) return null;
            int slash = p.lastIndexOf('/');
            if (slash <= 0) return null;
            String dir = p.substring(0, slash);
            String name = dir.substring(dir.lastIndexOf('/') + 1);
            int dash = name.lastIndexOf('-');
            if (dash > 0) name = name.substring(0, dash);
            if (name.indexOf('.') < 0) return null;
            PackageManager pm = ctx.getPackageManager();
            return pm.getApplicationIcon(name);
        } catch (Throwable t) {
            return null;
        }
    }

    /** 直接按路径解析；分区存储或 /data/app 这类深目录会读不到，返回 null。 */
    private Drawable readIcon(String path) {
        try {
            PackageManager pm = ctx.getPackageManager();
            PackageInfo pi = pm.getPackageArchiveInfo(path, 0);
            if (pi != null && pi.applicationInfo != null) {
                pi.applicationInfo.sourceDir = path;
                pi.applicationInfo.publicSourceDir = path;
                return pm.getApplicationIcon(pi.applicationInfo);
            }
        } catch (Throwable t) { }
        return null;
    }

    /**
     * /data/app、/data/adb、/data/local/tmp 里的安装包普通应用打不开，
     * 借 root 抄一份到缓存里再解析，拿到图标后立刻拍平成位图，抄件随即删掉。
     */
    private Drawable readIconViaRoot(String path) {
        File copy = new File(ctx.getCacheDir(), "ico_" + Math.abs(path.hashCode()) + ".apk");
        try {
            Drawable d = null;
            // 方案一：root 直接抄一份，通常足够
            Shell.exec("cp -f " + Shell.q(path) + " " + Shell.q(copy.getAbsolutePath()));
            if (copy.exists() && copy.length() > 0) d = readIcon(copy.getAbsolutePath());
            // 方案二：抄出来仍然读不了（属主/SELinux），就让 root 把字节吐回来，用自己的 uid 重写
            if (d == null) {
                Shell.Res cat = Shell.raw("cat " + Shell.q(path));
                if (cat != null && cat.code == 0 && cat.raw != null && cat.raw.length > 1024) {
                    try { copy.delete(); } catch (Throwable t) { }
                    FileOutputStream fos = new FileOutputStream(copy);
                    fos.write(cat.raw);
                    fos.close();
                    d = readIcon(copy.getAbsolutePath());
                }
            }
            return d == null ? null : flatten(d);
        } catch (Throwable t) {
            return null;
        } finally {
            try { copy.delete(); } catch (Throwable t) { }
        }
    }

    /** 把图标画进一张位图，这样源文件删掉、缓存清掉都不影响显示。 */
    private Drawable flatten(Drawable d) {
        try {
            int px = dp(48);
            android.graphics.Bitmap bmp = android.graphics.Bitmap.createBitmap(
                    px, px, android.graphics.Bitmap.Config.ARGB_8888);
            Canvas cv = new Canvas(bmp);
            d.setBounds(0, 0, px, px);
            d.draw(cv);
            return new android.graphics.drawable.BitmapDrawable(ctx.getResources(), bmp);
        } catch (Throwable t) {
            return d;
        }
    }

    private int dp(int v) {
        return (int) (v * ctx.getResources().getDisplayMetrics().density + 0.5f);
    }
}
