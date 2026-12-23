package com.filebox.lite;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.DialogInterface;
import android.content.ClipData;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.Intent;
import android.net.Uri;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.RectF;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.AdapterView;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;

/** 双栏文件管理器：任意一栏都可以钻进压缩包逐层浏览。 */
public class MainActivity extends Activity {

    private int BG, BAR, TXT, MUTE, ACCENT, ACTIVE_BG;
    /** 上一次解析到的系统夜间状态：只有它变了才重建，转屏不能重建。 */
    private boolean nightNow;

    /** 深浅两套只在这里算一次：换外观走 recreate，玻璃镜像都按新底色重采。 */
    private void loadSkin() {
        Skin.init(this, getIntent());
        nightNow = (getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        BG = Skin.bg();
        BAR = Skin.bar();
        TXT = Skin.text();
        MUTE = Skin.mute();
        ACCENT = Skin.accent();
        ACTIVE_BG = Skin.selBg();
    }

    private Pane left;
    private Pane right;
    private Pane active;
    private TextView selLabel;
    /** 空闲提示过几秒自己变淡，别一直悬在底栏上抢视线。 */
    private final Runnable hintDim = new Runnable() {
        public void run() {
            if (selLabel != null) selLabel.animate().alpha(0.42f).setDuration(360).start();
        }
    };
    private NavBtn btnCopy, btnMove, btnDel;
    private TextView sortBtn;
    private Pane selFrom;      // 选中的文件属于哪一栏（源），活动栏只是“目标”
    private GlassDock dock;    // 底部悬浮玻璃栏
    private GlassDock topDock; // 顶部玻璃栏
    private LinearLayout topBox;   // 顶部玻璃里的内容（受状态栏内边距影响）
    private int topInset, navInset;
    private GlassBackdrop glass;      // 模糊层裁剪容器
    private FrameLayout band;         // 全屏镜像带（一块就够，裁成两块玻璃的形状）
    private ListView mL, mR;          // 两栏镜像（同一份数据、同步滚动）
    private int blurLv = 1;                        // 0 轻 / 1 中 / 2 重
    private View panesView;                        // 背景纹理的来源
    private Backdrop shot;                         // 画进位图并模糊
    private LiquidGlass lgTop, lgDock;              // 两块玻璃各自的折射层
    private int liquidFrames;                       // 连续成功帧数
    private static final int[] BLUR_DP = {4, 8, 12};
    private int syncFirst1 = -1, syncOff1 = 0, syncFirst2 = -1, syncOff2 = 0;

    private int sortMode = 0;

    private final Handler ui = new Handler(Looper.getMainLooper());

    class Pane {
        LinearLayout root;
        LinearLayout header;
        LinearLayout headerBox;   // 路径行 + 状态行，放进顶部玻璃
        TextView pathTv;
        ListView lv;
        PullList pull;
        FileAdapter ad;
        TextView foot;
        View tip;                 // 空目录提示（叠在列表上，不挡触摸）
        String path = "/sdcard";
        String archive = null;   // 非空表示这一栏正在浏览压缩包
        String inner = "";       // 压缩包内的当前目录
        int anchorIdx = -1;      // 拖选起点
        int downIdx = -1;
        boolean armDrag = false; // 横滑后进入扫选
        boolean noArm = false;   // 长按后本次手势不再启动扫选
        int swipeAnchor = -1;    // 上次横滑落下的那行，第二次横滑用来定区间
        int lastCur = -1;
        boolean swept = false;
        boolean dragging = false;
        float downX = 0, downY = 0;
        ArrayList<String> baseSel = null;
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        loadSkin();
        edgeToEdge();
        sortMode = sp().getInt("sort", 0);
        buildUi();
        left.path = sp().getString("left", "/sdcard");
        right.path = sp().getString("right", "/");
        setActive(left);
        loadAfterRoot();
        cleanArchiveCache(true);
        cleanShareCache();
        askAllFiles();
        // 宿主的预测性返回已开启，必须显式接住返回事件，否则一按返回就把整个文件盒关掉
        BackBridge.bind(this, new Runnable() {
            public void run() { backOrFinish(); }
        });
        handleLocate(getIntent());
    }

    /** 先确认 Root 再加载两栏：避免两栏同时弹 su 授权、其中一栏空着。 */
    private void loadAfterRoot() {
        left.foot.setText("正在获取 Root 授权…");
        right.foot.setText("正在获取 Root 授权…");
        new Thread(new Runnable() {
            public void run() {
                final boolean r = Shell.hasRoot();
                ui.post(new Runnable() {
                    public void run() {
                        if (r) {
                            reload(left);
                            reload(right);
                        } else {
                            reload(left);
                            reload(right);
                            toast("未获取 Root，只能浏览普通目录");
                        }
                        updateSelLabel();
                    }
                });
            }
        }).start();
    }

    private SharedPreferences sp() {
        return getSharedPreferences("filebox", MODE_PRIVATE);
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    // ---------------- 压缩 / 解压进度对话框 ----------------
    private Dialog progDlg;
    private ProgressBar progBar;
    private TextView progTv;
    private TextView progCancel;
    private volatile boolean progCancelFlag;
    /** 这一批冲突的统一策略，-1 表示还没定。 */
    private int transferPolicy = -1;
    private final Object conflictLock = new Object();
    private int conflictAnswer = Integer.MIN_VALUE;

    private void showProgress(String title) {
        showProgress(title, false);
    }

    /** cancelable=true 时底部多一个「中断」，中断后断点留着，下次接着传。 */
    private void showProgress(String title, boolean cancelable) {
        hideProgress();
        progCancelFlag = false;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(16), dp(20), dp(16));

        TextView t = new TextView(this);
        t.setText(title);
        t.setTextColor(TXT);
        t.setTextSize(15);
        box.addView(t);

        progBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progBar.setMax(1000);
        progBar.setProgress(0);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(8));
        lp.topMargin = dp(14);
        box.addView(progBar, lp);

        progTv = new TextView(this);
        progTv.setTextColor(MUTE);
        progTv.setTextSize(12);
        progTv.setLineSpacing(dp(2), 1f);
        progTv.setPadding(0, dp(10), 0, 0);
        progTv.setText("准备中…");
        box.addView(progTv);

        progCancel = null;
        if (cancelable) {
            progCancel = new TextView(this);
            progCancel.setText("中断");
            progCancel.setTextSize(13);
            progCancel.setTextColor(ACCENT);
            progCancel.setGravity(Gravity.END);
            progCancel.setPadding(0, dp(12), 0, 0);
            progCancel.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    progCancelFlag = true;
                    if (progCancel != null) progCancel.setText("正在中断…");
                }
            });
            box.addView(progCancel);
        }

        box.setBackground(Sheet.panel(this, 20));
        box.setClipToOutline(true);
        box.setElevation(dp(18));
        box.setMinimumWidth(dp(250));

        FrameLayout holder = new FrameLayout(this);
        holder.setPadding(dp(26), 0, dp(26), 0);
        FrameLayout.LayoutParams hlp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.gravity = Gravity.CENTER;
        holder.addView(box, hlp);
        progDlg = new Dialog(this);
        progDlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        progDlg.setContentView(holder);
        Sheet.glassWindow(this, progDlg);
        progDlg.setCancelable(false);
        progDlg.show();
        Sheet.glassPanel(this, progDlg, box, 20);
        ArchiveUtil.progress = new ArchiveUtil.Progress() {
            public void onProgress(final long done, final long total, final String note) {
                ui.post(new Runnable() {
                    public void run() { updateProgress(done, total, note); }
                });
            }
        };
    }

    private void updateProgress(long done, long total, String note) {
        if (progBar == null) return;
        int pct = total > 0 ? (int) (done * 1000 / total) : 0;
        if (pct < 0) pct = 0;
        if (pct > 1000) pct = 1000;
        progBar.setProgress(pct);
        if (progTv == null) return;
        StringBuilder sb = new StringBuilder();
        if (total > 0) sb.append(pct / 10).append("%   ");
        sb.append(human(done));
        if (total > 0) sb.append(" / ").append(human(total));
        if (note != null && note.length() > 0) {
            String n = note.length() > 44 ? "…" + note.substring(note.length() - 44) : note;
            sb.append("\n").append(n);
        }
        progTv.setText(sb.toString());
    }

    private void hideProgress() {
        ArchiveUtil.progress = null;
        if (progDlg != null) {
            try { progDlg.dismiss(); } catch (Throwable t) { }
            progDlg = null;
        }
        progBar = null;
        progTv = null;
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    // ---------------- 界面 ----------------

    /** 全屏铺满：状态栏和底部手势条都透明，内容画到屏幕边缘。 */
    private void edgeToEdge() {
        try {
            Window w = getWindow();
            w.getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                            | (Skin.light() ? (View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                                    | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR) : 0));
            if (Build.VERSION.SDK_INT >= 21) {
                w.setStatusBarColor(Color.TRANSPARENT);
                w.setNavigationBarColor(Color.TRANSPARENT);
            }
            if (Build.VERSION.SDK_INT >= 28) {
                w.setNavigationBarDividerColor(Color.TRANSPARENT);
                WindowManager.LayoutParams lp = w.getAttributes();
                lp.layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
                w.setAttributes(lp);
            }
            if (Build.VERSION.SDK_INT >= 29) {
                // 关键：关掉系统给导航栏加的对比度底色，否则澎湃/安卓会在小白条后面画一层黑
                w.setNavigationBarContrastEnforced(false);
                w.setStatusBarContrastEnforced(false);
            }
        } catch (Throwable t) { }
    }

    private int glassRetry;   // 连续重试次数，成功一次就清零

    /** 纹理没采到：过两帧再试，最多试 12 次（≈1.5 秒），之后交给交互去触发。 */
    private void scheduleGlassRetry(final View host) {
        if (glassRetry >= 12) return;
        glassRetry++;
        ui.postDelayed(new Runnable() {
            public void run() {
                if (shot != null) shot.reset();
                if (host != null) host.invalidate();
            }
        }, 120);
    }

    /** 解锁/回前台后连推几帧，把玻璃纹理重新采出来。 */
    private void kickGlass() {
        for (int i = 0; i < 5; i++) {
            final long delay = 80L * (i + 1);
            ui.postDelayed(new Runnable() {
                public void run() {
                    if (shot != null) shot.reset();
                    if (topDock != null) topDock.invalidate();
                    if (dock != null) dock.invalidate();
                    if (glass != null) glass.invalidate();
                }
            }, delay);
        }
    }

    /** 按系统栏高度重新排：顶栏躲开状态栏，底部操作栏抬到小白条上方，列表两端让位。 */
    private void applyInsets() {
        if (topBox != null) {
            int wantTop = topInset + dp(2);
            if (topBox.getPaddingTop() != wantTop) {
                topBox.setPadding(dp(6), wantTop, dp(6), dp(6));
            }
        }
        if (dock != null && dock.getLayoutParams() instanceof FrameLayout.LayoutParams) {
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) dock.getLayoutParams();
            int want = navInset + dp(12);
            if (lp.bottomMargin != want) {
                lp.bottomMargin = want;
                dock.setLayoutParams(lp);
            }
            if (selLabel != null && selLabel.getLayoutParams() instanceof FrameLayout.LayoutParams) {
                FrameLayout.LayoutParams sp = (FrameLayout.LayoutParams) selLabel.getLayoutParams();
                int want2 = navInset + dp(12) + dock.getHeight() + dp(16);
                if (sp.bottomMargin != want2) {
                    sp.bottomMargin = want2;
                    selLabel.setLayoutParams(sp);
                }
            }
        }
        if (left != null && right != null && left.lv != null && right.lv != null
                && topDock != null && dock != null) {
            int top = topDock.getHeight() + dp(10);
            int bottom = dock.getHeight() + dp(14);
            if (left.lv.getPaddingTop() != top || left.lv.getPaddingBottom() != bottom) {
                left.lv.setPadding(0, top, 0, bottom);
                right.lv.setPadding(0, top, 0, bottom);
                if (mL != null) mL.setPadding(0, top, 0, bottom);
                if (mR != null) mR.setPadding(0, top, 0, bottom);
            }
        }
    }

    private void buildUi() {
        final FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(BG);

        // ---------- 两栏列表铺满整屏，内容从玻璃底下穿过去 ----------
        final LinearLayout panes = new LinearLayout(this);
        panes.setOrientation(LinearLayout.HORIZONTAL);
        panes.setBackgroundColor(BG);
        left = createPane();
        right = createPane();
        panes.addView(wrapPane(left), new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        View div = new View(this);
        div.setBackgroundColor(Skin.paneDivider());
        panes.addView(div, new LinearLayout.LayoutParams(dp(1), ViewGroup.LayoutParams.MATCH_PARENT));
        panes.addView(wrapPane(right), new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        root.addView(panes, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        panesView = panes;
        Sheet.glassSource = panes;   // 弹窗毛玻璃从这块视图取景
        shot = new Backdrop();
        final float dn = getResources().getDisplayMetrics().density;
        lgTop = new LiquidGlass(dn);
        lgTop.setRefraction(0f, 0f);   // 通栏贴边：不留边缘折射，只保留模糊 + 乳面
        lgDock = new LiquidGlass(dn);

        // ---------- 镜像层：列表在玻璃底下再渲染一份，交给系统做高斯模糊 ----------
        glass = new GlassBackdrop(this);
        root.addView(glass, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        blurLv = getSharedPreferences("filebox", 0).getInt("blur", 1);
        band = makeBand();
        // 回弹时把两栏各自拉出的位移原样搬到镜像上，玻璃里外一起动
        if (left.pull != null) {
            left.pull.setPullHost(new PullList.Host() {
                public void onPull(float dy) { if (mL != null) mL.setTranslationY(dy); }
            });
        }
        if (right.pull != null) {
            right.pull.setPullHost(new PullList.Host() {
                public void onPull(float dy) { if (mR != null) mR.setTranslationY(dy); }
            });
        }
        applyBlur();
        glass.addView(band, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // ---------- 顶部玻璃：标题 + 快捷条 + 两栏路径 ----------
        topDock = new GlassDock(this);

        topDock.setRadiusDp(0);
        topDock.setSurface(Skin.topDockTop(), Skin.topDockBot());
        topDock.setBottomLine(true);

        topBox = new LinearLayout(this);
        topBox.setOrientation(LinearLayout.VERTICAL);
        topBox.setPadding(dp(6), dp(2), dp(6), dp(6));

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(dp(6), dp(4), dp(2), 0);

        TextView title = new TextView(this);
        title.setText("文件盒");
        title.setTextColor(TXT);
        title.setTextSize(17);
        title.setTypeface(null, Typeface.BOLD);
        title.setLetterSpacing(0.04f);
        title.setIncludeFontPadding(false);
        head.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        head.addView(small("⋮", new View.OnClickListener() {
            public void onClick(View v) { mainMenu(); }
        }));
        topBox.addView(head);

        HorizontalScrollView quick = new HorizontalScrollView(this);
        quick.setHorizontalScrollBarEnabled(false);
        LinearLayout qrow = new LinearLayout(this);
        qrow.setPadding(dp(2), dp(4), dp(2), dp(2));
        qrow.addView(small("📦 寄存站", new View.OnClickListener() {
            public void onClick(View v) { openStash(active); }
        }));
        qrow.addView(small("内部存储", new View.OnClickListener() {
            public void onClick(View v) {
                if (active != null) openIn(active, "/sdcard");
            }
        }));
        qrow.addView(small("根目录", new View.OnClickListener() {
            public void onClick(View v) {
                if (active != null) openIn(active, "/");
            }
        }));
        qrow.addView(small("ADB", new View.OnClickListener() {
            public void onClick(View v) {
                if (active != null) openIn(active, "/data/adb");
            }
        }));
        qrow.addView(small("data", new View.OnClickListener() {
            public void onClick(View v) {
                if (active != null) openIn(active, "/data");
            }
        }));
        sortBtn = small(sortLabel(), new View.OnClickListener() {
            public void onClick(View v) { showSort(); }
        });
        qrow.addView(sortBtn);
        qrow.addView(small("★ 书签", new View.OnClickListener() {
            public void onClick(View v) { showBookmarks(); }
        }));
        quick.addView(qrow);
        topBox.addView(quick);

        // 两栏的路径行，跟下面的列表严格对齐
        LinearLayout hrow = new LinearLayout(this);
        hrow.setOrientation(LinearLayout.HORIZONTAL);
        hrow.addView(left.headerBox, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        View hd = new View(this);
        hd.setBackgroundColor(Skin.paneDivider());
        hrow.addView(hd, new LinearLayout.LayoutParams(dp(1), ViewGroup.LayoutParams.MATCH_PARENT));
        hrow.addView(right.headerBox, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        topBox.addView(hrow);

        topDock.addView(topBox, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        FrameLayout.LayoutParams tlp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.gravity = Gravity.TOP;
        root.addView(topDock, tlp);
        // 顶栏不再挂液体层。
        // 它左/右/上三面都贴在屏幕外，着色器要采样的坐标必然越界，CLAMP 会把最外侧
        // 那一列像素整条抹开——就是左上角那块"印子"。之前只把折射关到 0 治标：
        // 那一层仍然每帧把背景重画一遍，一旦某帧快照正好是滚动中的中间态，印子又冒出来。
        // 现在顶栏只留乳面 + 下面的系统模糊镜像（两块叠出来是一样的观感，但不再有采样）。
        topDock.setFx(null);

        // ---------- 底部玻璃：四颗操作键 ----------
        dock = new GlassDock(this);

        dock.setRadiusDp(30);
        dock.setPill(true);                       // 悬浮胶囊：圆角 = 高度一半
        dock.setSurface(Skin.dockTop(), Skin.dockBot());  // 乳玻璃：参考图那颗胶囊的浓度
        dock.setTranslucent(true);                // 不再自己采样，靠下面那层 GPU 模糊
        dock.setSurfaceAlpha(Skin.light() ? 214 : 96);   // 浅色底上乳面得更实，不然白茫茫一片                 // 乳面再透一点，模糊才看得出来

        LinearLayout dockBox = new LinearLayout(this);
        dockBox.setOrientation(LinearLayout.VERTICAL);
        dockBox.setPadding(dp(6), dp(6), dp(6), dp(6));

        LinearLayout actionBar = new LinearLayout(this);
        actionBar.setOrientation(LinearLayout.HORIZONTAL);
        btnCopy = navBtn("复制", NavIcon.COPY, new View.OnClickListener() {
            public void onClick(View v) { transfer(false); }
        });
        btnMove = navBtn("移动", NavIcon.MOVE, new View.OnClickListener() {
            public void onClick(View v) { transfer(true); }
        });
        btnDel = navBtn("删除", NavIcon.TRASH, new View.OnClickListener() {
            public void onClick(View v) { deleteSel(srcPane()); }
        });
        NavBtn btnMore = navBtn("更多", NavIcon.MORE, new View.OnClickListener() {
            public void onClick(View v) { showMore(); }
        });
        LinearLayout.LayoutParams abp = new LinearLayout.LayoutParams(0, dp(50), 1f);
        actionBar.addView(btnCopy.box, abp);
        actionBar.addView(btnMove.box, new LinearLayout.LayoutParams(0, dp(50), 1f));
        actionBar.addView(btnDel.box, new LinearLayout.LayoutParams(0, dp(50), 1f));
        actionBar.addView(btnMore.box, new LinearLayout.LayoutParams(0, dp(50), 1f));
        dockBox.addView(actionBar);

        // 状态行不再塞进胶囊里，改成浮在胶囊上方的一枚小字签
        selLabel = new TextView(this);
        selLabel.setTextColor(Skin.light() ? MUTE : 0xFFB6BCC9);
        selLabel.setTextSize(10);
        selLabel.setSingleLine(true);
        selLabel.setEllipsize(TextUtils.TruncateAt.END);
        selLabel.setGravity(Gravity.CENTER);
        selLabel.setIncludeFontPadding(false);
        selLabel.setText("横滑连选 · 长按进入多选");
        selLabel.setPadding(dp(12), dp(6), dp(12), dp(6));
        GradientDrawable slBg = new GradientDrawable();
        slBg.setColor(Skin.light() ? 0xF2FFFFFF : 0xE012151B);
        slBg.setCornerRadius(dp(13));
        slBg.setStroke(dp(1), Skin.ink(0x24));
        selLabel.setBackground(slBg);

        dock.addView(dockBox, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.gravity = Gravity.BOTTOM;
        blp.setMargins(dp(14), 0, dp(14), dp(12));
        dock.setElevation(dp(12));
        root.addView(dock, blp);
        // 底栏也改成和顶栏同一套：只靠下面那层镜像 + 系统 GPU 模糊，不再自己采样画位图。
        // 软件采样这条路已经证明不可靠（锁屏回来采不到、整树采样会自指卡死），
        // 而 GPU 模糊这一层是系统画的，只要视图在，路就一直在。
        dock.setFx(null);
        FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        slp.leftMargin = dp(20);
        slp.rightMargin = dp(20);
        root.addView(selLabel, slp);

        // ---------- 系统栏内边距：状态栏 / 澎湃 OS 小白条都走这里 ----------
        root.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                int top = 0, bottom = 0;
                try {
                    if (Build.VERSION.SDK_INT >= 30) {
                        android.graphics.Insets sb = insets.getInsets(
                                WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                        top = sb.top;
                        bottom = sb.bottom;
                    } else {
                        top = insets.getSystemWindowInsetTop();
                        bottom = insets.getSystemWindowInsetBottom();
                    }
                } catch (Throwable t) { }
                if (top != topInset || bottom != navInset) {
                    topInset = top;
                    navInset = bottom;
                    applyInsets();
                }
                return insets;
            }
        });
        // 玻璃量出高度后，再算一次列表该让出多少
        View.OnLayoutChangeListener relayout = new View.OnLayoutChangeListener() {
            public void onLayoutChange(View v, int l, int t, int r, int b,
                                       int ol, int ot, int or, int ob) {
                applyInsets();
                layoutBands();
                syncMirrors();
            }
        };
        topDock.addOnLayoutChangeListener(relayout);
        dock.addOnLayoutChangeListener(relayout);
        glass.addOnLayoutChangeListener(relayout);
        // 每次整棵树排完版都对一次裁剪区：底栏位置会随导航栏、键盘、分屏变，
        // 只靠某个子视图的 layout 回调容易漏掉其中一次
        root.getViewTreeObserver().addOnGlobalLayoutListener(
                new android.view.ViewTreeObserver.OnGlobalLayoutListener() {
                    public void onGlobalLayout() { layoutBands(); }
                });

        setContentView(root);
    }

    /** 一栏 = 列表 + 空目录提示，提示交给 ListView 自己按有无数据切换。 */
    private View wrapPane(Pane p) {
        FrameLayout box = new FrameLayout(this);
        box.addView(p.lv, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout tip = new LinearLayout(this);
        tip.setOrientation(LinearLayout.VERTICAL);
        tip.setGravity(Gravity.CENTER_HORIZONTAL);
        tip.setPadding(dp(16), dp(16), dp(16), dp(16));
        TypeIcon ti = new TypeIcon(this);
        ti.setKind(TypeIcon.KIND_FOLDER);
        tip.addView(ti, new LinearLayout.LayoutParams(dp(30), dp(30)));
        TextView t1 = new TextView(this);
        t1.setText("这里什么都没有");
        t1.setTextSize(13);
        t1.setTextColor(Skin.faint());
        t1.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams t1lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        t1lp.topMargin = dp(10);
        tip.addView(t1, t1lp);
        TextView t2 = new TextView(this);
        t2.setText("空目录，或者这一层没有读取权限");
        t2.setTextSize(10.5f);
        t2.setTextColor(Skin.faint());
        t2.setGravity(Gravity.CENTER);
        t2.setSingleLine(false);
        LinearLayout.LayoutParams t2lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        t2lp.topMargin = dp(4);
        tip.addView(t2, t2lp);
        FrameLayout.LayoutParams tipLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tipLp.gravity = Gravity.CENTER;
        box.addView(tip, tipLp);
        // 不用 AdapterView 自带的 setEmptyView：它会在空的时候把列表自己设成 GONE，
        // 那一栏就彻底没有触摸目标，点不激活、滑也不激活。这里改成自己控制提示的显隐，
        // 列表始终 VISIBLE —— 点击、上下滑、下拉回弹和满目录时的手感完全一致。
        tip.setVisibility(View.GONE);
        p.tip = tip;
        return box;
    }

    // ---------------- 玻璃后面的镜像层 ----------------

    /**
     * 一块全屏镜像带：两栏列表 + 分隔线，整体套一个系统级高斯模糊。
     * 全屏铺满、不做任何 LayoutParams 计算 —— 露哪块由 GlassBackdrop 裁剪决定，
     * 这样就不会因为"dock 还没量出高度"而摆错位置。
     */
    private FrameLayout makeBand() {
        FrameLayout b = new FrameLayout(this);
        b.setBackgroundColor(BG);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setBackgroundColor(BG);
        mL = mirrorList(left.ad);
        mR = mirrorList(right.ad);
        row.addView(mL, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        View d = new View(this);
        d.setBackgroundColor(Skin.paneDivider());
        row.addView(d, new LinearLayout.LayoutParams(dp(1), ViewGroup.LayoutParams.MATCH_PARENT));
        row.addView(mR, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        b.addView(row, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        // 模糊只在 applyBlur() 里给整条 band 上一次性，这里再套一层就是"糊两遍"：
        // 两层 8dp 叠起来约等于 11dp 以上，行文字直接被抹平成一坨灰，看起来就像"没模糊"。
        return b;
    }

    private ListView mirrorList(FileAdapter ad) {
        ListView v = new ListView(this);
        v.setBackgroundColor(BG);
        v.setDivider(null);
        v.setDividerHeight(0);
        v.setCacheColorHint(Color.TRANSPARENT);
        v.setVerticalScrollBarEnabled(false);
        v.setClipToPadding(false);
        v.setOverScrollMode(View.OVER_SCROLL_NEVER);
        v.setFocusable(false);
        v.setEnabled(false);
        v.setAdapter(ad);
        return v;
    }

    /** 把裁剪形状对齐到两块玻璃的真实位置。 */
    private void layoutBands() {
        if (glass == null || topDock == null || dock == null) return;
        // 尺寸拿不到就退回用两栏容器 / 根视图的量，绝不允许"因为量了 0 就再也不更新"
        int W = glass.getWidth() > 0 ? glass.getWidth()
                : (panesView != null ? panesView.getWidth() : 0);
        if (W <= 0) return;
        if (topDock.getHeight() <= 0 || dock.getHeight() <= 0) return;
        RectF top = new RectF(0, 0, W, Math.max(1, topDock.getBottom()));
        RectF bot = new RectF(dock.getLeft(), dock.getTop(),
                Math.max(dock.getLeft() + 1, dock.getRight()),
                Math.max(dock.getTop() + 1, dock.getBottom()));
        glass.setBands(top, bot, Math.max(1f, dock.getHeight() / 2f));
    }

    /** 按当前档位上模糊；只有这一层，不存在糊两遍。 */
    /** 一块玻璃的折射：先拿一份模糊背景纹理，再交给圆角折射着色器画进面板形状。 */
    private boolean drawLiquid(android.graphics.Canvas c, android.graphics.Path shape,
                               int w, int h, float r, View host, LiquidGlass lg) {
        if (lg == null || !lg.ok || shot == null || panesView == null) return false;
        int rad = Math.max(1, Math.round(dp(BLUR_DP[Math.max(0, Math.min(2, blurLv))])
                / (float) Backdrop.DS));
        shot.setBlurPx(rad);
        // 这一帧采不到就接着用上一张好图：玻璃背后晚一帧，肉眼看不出来；
        // 一失败就退回纯色面板才是"模糊时好时坏"的真实来源。
        boolean fresh = shot.snap(panesView, 16000000L);
        if (!fresh && !shot.valid()) {
            // 采不到就等两帧再采：绝不能用整棵树当纹理 —— 那会把上一帧画好的玻璃
            // 也算进去，越拍越糊，最后整块卡死成一张旧截图（4.7.8 就是这么变差的）
            scheduleGlassRetry(host);
            return false;
        }
        if (fresh) glassRetry = 0;
        lg.update(shot.bmp, Backdrop.DS, host.getLeft(), host.getTop(), w, h, r);
        c.drawPath(shape, lg.paint());
        if (liquidFrames < 1000) liquidFrames++;
        return true;
    }

    private void applyBlur() {
        if (band == null || Build.VERSION.SDK_INT < 31) return;
        int r = dp(BLUR_DP[Math.max(0, Math.min(2, blurLv))]);
        try {
            RenderEffect blur = RenderEffect.createBlurEffect(r, r, Shader.TileMode.CLAMP);
            android.graphics.ColorMatrix cm = new android.graphics.ColorMatrix();
            cm.setSaturation(1.55f);
            android.graphics.ColorMatrixColorFilter cf =
                    new android.graphics.ColorMatrixColorFilter(cm);
            band.setRenderEffect(RenderEffect.createColorFilterEffect(cf, blur));
        } catch (Throwable t) { }
    }

    private String blurName() {
        return blurLv <= 0 ? "轻" : (blurLv == 1 ? "中" : "重");
    }

    private void showBlur() {
        final String[] items = {"轻（晶莹，看得清字形）", "中（推荐）", "重（毛玻璃）"};
        ArrayList<Sheet.Item> list = new ArrayList<Sheet.Item>();
        String[] nm = {"轻（晶莹，看得清字形）", "中（推荐）", "重（毛玻璃）"};
        for (int i = 0; i < nm.length; i++) {
            final int idx = i;
            list.add(new Sheet.Item("◍", nm[i]).check(blurLv == idx).run(new Runnable() {
                public void run() {
                    blurLv = idx;
                    getSharedPreferences("filebox", 0).edit().putInt("blur", idx).apply();
                    applyBlur();
                }
            }));
        }
        Sheet.show(this, "玻璃模糊强度", "两栏与顶栏共用同一档", list);
    }

    private void syncMirrors() {
        if (left == null || right == null) return;
        syncOne(left.lv, mL);
        syncOne(right.lv, mR);
    }

    /** 把镜像的滚动位置对齐到真实列表（位置没变就不动，不会每帧重排）。 */
    private void syncOne(ListView real, ListView mir) {
        if (real == null || mir == null) return;
        if (real.getChildCount() == 0 || mir.getWidth() <= 0) return;
        int pos = real.getFirstVisiblePosition();
        View c0 = real.getChildAt(0);
        if (c0 == null) return;
        int off = c0.getTop() - real.getPaddingTop();
        if (mir.getChildCount() > 0 && mir.getFirstVisiblePosition() == pos) {
            View m0 = mir.getChildAt(0);
            if (m0 != null && Math.abs((m0.getTop() - mir.getPaddingTop()) - off) <= 2) return;
        }
        mir.setSelectionFromTop(pos, off);
    }

    private Pane createPane() {
        final Pane p = new Pane();

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(2), dp(2), dp(2), dp(2));
        p.header = header;

        p.pathTv = new TextView(this);
        p.pathTv.setTextColor(TXT);
        p.pathTv.setTextSize(12);
        p.pathTv.setSingleLine(true);
        p.pathTv.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        p.pathTv.setIncludeFontPadding(false);
        p.pathTv.setPadding(dp(9), dp(6), dp(9), dp(6));
        p.pathTv.setBackground(Fx.ripple(Skin.ink(0x1F), null, 9, p.pathTv));
        p.pathTv.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                setActive(p);
                if (p.archive != null) toast("压缩包内用 ↑ 逐层返回");
                else askPath(p);
            }
        });
        header.addView(p.pathTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        p.foot = new TextView(this);
        p.foot.setTextColor(MUTE);
        p.foot.setTextSize(9.5f);
        p.foot.setSingleLine(true);
        p.foot.setEllipsize(TextUtils.TruncateAt.END);
        p.foot.setPadding(dp(9), dp(1), dp(9), dp(3));

        // 第二行：只有按钮。左半格"↑ 上一级"，右半格 ★ ⇅ ⟳ 三等分，正好 50 / 50
        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setGravity(Gravity.CENTER_VERTICAL);
        btnRow.setPadding(dp(2), dp(1), dp(2), dp(3));

        TextView btnUp = new TextView(this);
        btnUp.setText("↑ 上一级");
        btnUp.setTextSize(10);
        btnUp.setTextColor(TXT);
        btnUp.setGravity(Gravity.CENTER);
        btnUp.setIncludeFontPadding(false);
        GradientDrawable upBg = new GradientDrawable();
        upBg.setColor(Skin.ink(0x14));
        upBg.setCornerRadius(dp(11));
        upBg.setStroke(dp(1), Skin.ink(0x18));
        btnUp.setBackground(upBg);
        btnUp.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                setActive(p);
                up(p);
            }
        });
        pressFx(btnUp);
        LinearLayout.LayoutParams upLp = new LinearLayout.LayoutParams(0, dp(30), 1f);
        upLp.rightMargin = dp(6);
        btnRow.addView(btnUp, upLp);

        LinearLayout trio = new LinearLayout(this);
        trio.setOrientation(LinearLayout.HORIZONTAL);

        TextView bStar = small("★", new View.OnClickListener() {
            public void onClick(View v) {
                setActive(p);
                addBookmark(p.archive == null ? p.path : p.archive);
            }
        });
        TextView bSort = small("⇅", new View.OnClickListener() {
            public void onClick(View v) {
                setActive(p);
                showSort();
            }
        });
        TextView bReload = small("⟳", new View.OnClickListener() {
            public void onClick(View v) {
                setActive(p);
                reload(p);
            }
        });
        TextView[] tri = new TextView[]{bStar, bSort, bReload};
        for (int i = 0; i < tri.length; i++) {
            TextView b = tri[i];
            b.setTextSize(12);
            b.setIncludeFontPadding(false);
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(0, dp(30), 1f);
            if (i > 0) blp.leftMargin = dp(4);
            trio.addView(b, blp);
        }
        btnRow.addView(trio, new LinearLayout.LayoutParams(0, dp(30), 1f));

        // 路径行 + 操作行竖着摞，整体放进顶部玻璃
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(1), dp(1), dp(1), dp(1));
        box.addView(header);
        box.addView(btnRow);
        box.addView(p.foot);
        p.headerBox = box;
        p.root = box;

        p.pull = new PullList(this);
        p.lv = p.pull;
        p.lv.setDivider(null);
        p.lv.setDividerHeight(0);
        p.lv.setCacheColorHint(Color.TRANSPARENT);
        p.lv.setVerticalScrollBarEnabled(false);
        p.lv.setClipToPadding(false);
        p.ad = new FileAdapter(this, true);
        p.lv.setAdapter(p.ad);
        p.lv.setOnScrollListener(new android.widget.AbsListView.OnScrollListener() {
            public void onScrollStateChanged(android.widget.AbsListView v, int st) {
                syncMirrors();
            }
            public void onScroll(android.widget.AbsListView v, int x, int y, int z) {
                syncMirrors();
            }
        });

        // 手指一碰到这一栏就算“操作这一栏”；横滑选中、按住拖动选中一片
        p.lv.setOnTouchListener(new View.OnTouchListener() {
            public boolean onTouch(View v, MotionEvent e) {
                int act = e.getActionMasked();
                if (act == MotionEvent.ACTION_DOWN) {
                    setActive(p);
                    p.downX = e.getX();
                    p.downY = e.getY();
                    p.downIdx = p.lv.pointToPosition((int) e.getX(), (int) e.getY());
                    p.anchorIdx = p.downIdx;
                    p.lastCur = p.downIdx;
                    p.baseSel = new ArrayList<String>(p.ad.selected);
                    p.dragging = false;
                    p.armDrag = false;
                    p.noArm = false;
                    p.swept = false;
                    return false;
                }
                if (act == MotionEvent.ACTION_MOVE) {
                    float dx = Math.abs(e.getX() - p.downX);
                    float dy = Math.abs(e.getY() - p.downY);
                    // 横向为主地划一下 = 开始框选（MT 的横滑多选）
                    if (!p.armDrag && !p.noArm && p.downIdx >= 0 && dx > dp(24)
                            && dx > dy * 1.5f && dy < dp(30)) {
                        int start = p.downIdx;
                        // 上一段可能是横滑起的头，第二次横滑就从那里拉过来
                        if (p.ad.selecting && p.swipeAnchor >= 0 && p.swipeAnchor != p.downIdx) {
                            start = p.swipeAnchor;
                        }
                        p.armDrag = true;
                        p.anchorIdx = start;
                        p.baseSel = new ArrayList<String>(p.ad.selected);
                        p.ad.selecting = true;
                        p.lv.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP);
                    }
                    if (!p.armDrag) return false;
                    int cur = p.lv.pointToPosition((int) e.getX(), (int) e.getY());
                    if (cur < 0) return false;
                    p.lastCur = cur;
                    if (cur != p.anchorIdx) p.swept = true;
                    p.dragging = true;
                    selectRange(p, p.anchorIdx, cur);
                    return true;
                }
                if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                    boolean cancel = act == MotionEvent.ACTION_CANCEL;
                    boolean done = p.dragging || p.armDrag;
                    if (p.armDrag) {
                        int endIdx = p.lastCur >= 0 ? p.lastCur : p.anchorIdx;
                        // 扫过一段 → 锚点落到结尾，接着横滑能继续往后拉；只划一行 → 锚点就是这一行
                        p.swipeAnchor = p.swept ? endIdx : p.anchorIdx;
                        if (p.ad.selected.isEmpty()) {
                            p.ad.selecting = false;
                            p.swipeAnchor = -1;
                        }
                    } else if (!cancel && p.downIdx >= 0) {
                        float dx = e.getX() - p.downX;
                        float dy = e.getY() - p.downY;
                        if (Math.abs(dx) > dp(36) && Math.abs(dy) < dp(30)) {
                            swipeSelect(p, p.downIdx);
                            done = true;
                        }
                    }
                    p.armDrag = false;
                    p.noArm = false;
                    p.dragging = false;
                    p.baseSel = null;
                    p.anchorIdx = -1;
                    p.downIdx = -1;
                    p.lastCur = -1;
                    return done;
                }
                return false;
            }
        });
        p.foot.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { setActive(p); }
        });
        header.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { setActive(p); }
        });

        p.lv.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                setActive(p);
                FileItem it = p.ad.get(position);
                if (p.ad.selecting) {
                    toggleSelect(p, it);
                    // 点选哪一行，横滑锚点就落在哪一行；下次横滑从这行起拉区间
                    if (p.ad.selected.contains(it.path)) p.swipeAnchor = position;
                    else if (p.swipeAnchor == position) p.swipeAnchor = -1;
                } else if (it.dir) {
                    if (p.archive != null) openArchiveDir(p, it.path);
                    else openIn(p, it.path);
                } else if (p.archive == null && zipOpenable(it.name)) {
                    // 压缩包：点了就在这一栏里展开，弹菜单那一步去掉
                    openArchive(p, it.path);
                } else {
                    fileMenu(p, it);
                }
            }
        });
        p.lv.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            public boolean onItemLongClick(AdapterView<?> parent, View view, int position, long id) {
                setActive(p);
                FileItem it = p.ad.get(position);
                if (p.armDrag) {
                    // 手指没抬起，只是横滑途中停顿了一下：ListView 的长按计时器照样会响，
                    // 这时候绝不能再翻转一次选中，否则整段选区会被自己取消掉
                    return true;
                }
                // 长按只负责“进入多选并选中这一行”，不再顺带拖选，避免和横滑打架
                p.noArm = true;
                p.armDrag = false;
                p.swept = false;
                if (!p.ad.selecting) p.ad.selecting = true;
                if (!p.ad.selected.contains(it.path)) {
                    p.ad.selected.add(it.path);
                    p.ad.notifyDataSetChanged();
                    updateSelLabel();
                }
                p.swipeAnchor = position;
                p.anchorIdx = position;
                p.baseSel = new ArrayList<String>(p.ad.selected);
                p.lv.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
                return true;
            }
        });
        return p;
    }

    private LinearLayout.LayoutParams tinyLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(2);
        return lp;
    }

    /** 底栏大按钮：玻璃胶囊，按下缩一点（液态回弹），抬手弹回。 */
    private TextView bigBtn(String text, View.OnClickListener l) {
        return bigBtn(text, l, false);
    }

    private TextView bigBtn(String text, View.OnClickListener l, boolean accent) {
        final TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(12);
        tv.setTypeface(null, Typeface.BOLD);
        tv.setTextColor(TXT);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(2), 0, dp(2), 0);
        tv.setBackground(glassPill(accent));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(48), 1f);
        lp.setMargins(dp(4), 0, dp(4), 0);
        tv.setLayoutParams(lp);
        tv.setOnClickListener(l);
        Fx.press(tv, 0.95f);
        return tv;
    }

    /** 半透明白 + 顶部微亮的竖向渐变 + 1px 亮边，叠在模糊底上就是玻璃片。 */
    private android.graphics.drawable.StateListDrawable glassPill(boolean accent) {
        final boolean lt = Skin.light();
        int top = accent ? Skin.accentA(lt ? 0x2E : 0x70) : Skin.ink(lt ? 0x0A : 0x14);
        int bot = accent ? Skin.accentA(lt ? 0x18 : 0x30) : Skin.ink(lt ? 0x04 : 0x08);
        int line = accent ? Skin.accentA(lt ? 0x66 : 0x99) : Skin.ink(lt ? 0x16 : 0x1A);

        GradientDrawable idle = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{ top, bot });
        idle.setCornerRadius(dp(14));
        idle.setStroke(dp(1), line);

        GradientDrawable pressed = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{ accent ? Skin.accentA(lt ? 0x44 : 0x66) : Skin.ink(lt ? 0x14 : 0x40),
                        accent ? Skin.accentA(lt ? 0x22 : 0x33) : Skin.ink(lt ? 0x0A : 0x26) });
        pressed.setCornerRadius(dp(14));
        pressed.setStroke(dp(1), accent ? Skin.accentA(lt ? 0x66 : 0x99) : Skin.ink(lt ? 0x1A : 0x40));

        android.graphics.drawable.StateListDrawable s = new android.graphics.drawable.StateListDrawable();
        s.addState(new int[]{ android.R.attr.state_pressed }, pressed);
        s.addState(new int[]{}, idle);
        return s;
    }

    private void setBtn(NavBtn b, boolean on) {
        if (b != null) b.setOn(on);
    }

    /** 底栏按钮：上图标下文字，只有按下才有一层极淡的高光，不做常驻底色。 */
    static class NavBtn {
        LinearLayout box;
        NavIcon icon;
        TextView label;
        void setOn(boolean on) {
            if (box == null) return;
            if (box.isEnabled() == on) return;
            box.setEnabled(on);
            // 能不能按是渐变的，别一下子亮/一下子灰
            box.animate().cancel();
            box.animate().alpha(on ? 1f : 0.38f)
                    .setDuration(Fx.SWAP).setInterpolator(Fx.EASE).start();
        }
    }

    private NavBtn navBtn(String text, int kind, View.OnClickListener l) {
        NavBtn nb = new NavBtn();
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setClickable(true);
        box.setBackground(navPressBg());
        box.setOnClickListener(l);

        NavIcon ic = new NavIcon(this, kind);
        box.addView(ic, new LinearLayout.LayoutParams(dp(22), dp(22)));

        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(10.5f);
        tv.setGravity(Gravity.CENTER);
        tv.setTextColor(TXT);
        tv.setIncludeFontPadding(false);
        tv.setSingleLine(true);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = dp(3);
        box.addView(tv, tlp);

        nb.box = box;
        nb.icon = ic;
        nb.label = tv;
        Fx.press(box, 0.92f);
        return nb;
    }

    private android.graphics.drawable.StateListDrawable navPressBg() {
        android.graphics.drawable.StateListDrawable sd = new android.graphics.drawable.StateListDrawable();
        GradientDrawable pressed = new GradientDrawable();
        pressed.setColor(Skin.ink(0x12));
        pressed.setCornerRadius(dp(18));
        sd.addState(new int[]{android.R.attr.state_pressed}, pressed);
        GradientDrawable idle = new GradientDrawable();
        idle.setColor(0x00000000);
        idle.setCornerRadius(dp(18));
        sd.addState(new int[]{}, idle);
        return sd;
    }

    /** 按下缩一点、抬手弹回来 —— 跟底栏大按钮同一套手感，小按钮也不能按了没反应。 */
    private void pressFx(final View v) {
        Fx.press(v, 0.94f);
    }

    private TextView small(String text, View.OnClickListener l) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(TXT);
        tv.setTextSize(11.5f);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(8), dp(5), dp(8), dp(5));
        GradientDrawable g = new GradientDrawable();
        g.setColor(Skin.ink(0x0E));
        g.setCornerRadius(dp(13));
        g.setStroke(dp(1), Skin.ink(0x16));
        tv.setBackground(g);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(4);
        tv.setLayoutParams(lp);
        tv.setOnClickListener(l);
        pressFx(tv);
        return tv;
    }

    private void setActive(Pane p) {
        boolean changed = active != p;
        active = p;
        stylePane(left, left == p);
        stylePane(right, right == p);
        updateSelLabel();
    }

    private void stylePane(Pane p, boolean on) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(on ? (Skin.light() ? Skin.accentA(0x1F) : 0x4022344F) : Color.TRANSPARENT);
        g.setCornerRadius(dp(9));
        if (on) g.setStroke(dp(1), Skin.light() ? Skin.accentA(0x44) : 0x33A9C6FF);
        p.root.setBackground(g);
        p.header.setBackgroundColor(Color.TRANSPARENT);
        p.pathTv.setTextColor(on ? TXT : MUTE);
    }

    // ---------------- 导航 ----------------

    private String paneTitle(Pane p) {
        if (p.archive == null) return p.path;
        String innerPath = p.inner.length() == 0 ? "/" : "/" + p.inner;
        return "📦" + Shell.baseName(p.archive) + innerPath;
    }

    private void openIn(Pane p, String path) {
        if (path == null || path.length() == 0) path = "/";
        p.archive = null;
        p.inner = "";
        p.path = path;
        reload(p);
        if (p == active) updateSelLabel();
    }

    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleLocate(intent);
    }

    /** 外部"打开方式 → 定位所在位置"带过来的路径。 */
    private void handleLocate(Intent in) {
        if (in == null) return;
        String loc = null;
        try {
            loc = in.getStringExtra("locate");
        } catch (Throwable t) { }
        if (loc == null || loc.length() == 0) return;
        in.removeExtra("locate");
        locatePath(loc);
    }

    private void locatePath(String file) {
        if (file == null || file.length() == 0) return;
        String parent = Shell.parent(file);
        // 已经有一栏停在这个目录就别再重载，直接滚过去，免得整屏闪一下
        Pane p = null;
        if (left != null && left.archive == null && parent.equals(left.path)) p = left;
        else if (right != null && right.archive == null && parent.equals(right.path)) p = right;
        if (p == null) {
            p = active == null ? left : active;
            if (p == null) return;
            openIn(p, parent);
        }
        setActive(p);
        p.ad.highlight = file;
        p.ad.notifyDataSetChanged();
        pollRow(p, file, 0);
    }

    /** 列目录是后台线程，等它把这一行塞进 adapter 再滚过去。 */
    private void pollRow(final Pane p, final String target, final int tries) {
        if (p == null || target == null) return;
        int idx = -1;
        for (int i = 0; i < p.ad.getCount(); i++) {
            FileItem it = p.ad.get(i);
            if (it != null && target.equals(it.path)) { idx = i; break; }
        }
        if (idx >= 0) {
            final int row = idx;
            final int pos = Math.max(0, idx - 2);
            p.lv.setSelection(pos);
            p.ad.notifyDataSetChanged();
            // 数据刚换完时列表可能还没排版，setSelection 会被丢掉 —— 连推几次，最后一次再对准那一行
            p.lv.post(new Runnable() {
                public void run() { p.lv.setSelection(pos); }
            });
            p.lv.postDelayed(new Runnable() {
                public void run() { p.lv.setSelection(pos); }
            }, 120);
            p.lv.postDelayed(new Runnable() {
                public void run() { p.lv.smoothScrollToPosition(row); }
            }, 260);
            p.lv.postDelayed(new Runnable() {
                public void run() {
                    p.lv.setSelection(pos);
                    p.ad.highlight = null;
                    p.ad.notifyDataSetChanged();
                }
            }, 4200);
            return;
        }
        if (tries < 50) {
            p.lv.postDelayed(new Runnable() {
                public void run() {
                    pollRow(p, target, tries + 1);
                }
            }, 120);
        }
    }

    private void openArchive(Pane p, String archivePath) {
        p.archive = archivePath;
        p.inner = "";
        reload(p);
        toast("进入压缩包，长按选中后点「→ 另一栏」解压出去");
    }

    private void openArchiveDir(Pane p, String rel) {
        p.inner = rel;
        reload(p);
    }

    private void up(Pane p) {
        if (p.archive != null) {
            if (p.inner.length() == 0) {
                p.archive = null;
                reload(p);
            } else {
                p.inner = parentOf(p.inner);
                reload(p);
            }
            return;
        }
        openIn(p, Shell.parent(p.path));
    }

    private static String parentOf(String inner) {
        if (inner == null) return "";
        int i = inner.lastIndexOf('/');
        return i < 0 ? "" : inner.substring(0, i);
    }

    private void reload(final Pane p) {
        p.swipeAnchor = -1;
        p.anchorIdx = -1;
        final String title = paneTitle(p);
        p.pathTv.setText(title);
        Fx.fadeIn(p.pathTv, Fx.SWAP);
        p.foot.setText("载入中…");
        final String archive = p.archive;
        final String inner = p.inner;
        final String path = p.path;

        new Thread(new Runnable() {
            public void run() {
                final ArrayList<FileItem> list = new ArrayList<FileItem>();
                if (archive == null) {
                    list.addAll(Shell.list(path));
                    // Root 还没授权完时先等一下再拉，避免刚打开就空栏
                    int tries = 0;
                    while (list.isEmpty() && tries < 4 && !Shell.rootKnown()) {
                        try { Thread.sleep(600); } catch (Throwable t) { }
                        list.clear();
                        list.addAll(Shell.list(path));
                        tries++;
                    }
                    sortList(list);
                } else {
                    ArrayList<ArchiveUtil.Entry> es = ArchiveUtil.listDir(MainActivity.this, archive, inner);
                    String prefix = inner == null ? "" : inner;
                    for (int i = 0; i < es.size(); i++) {
                        ArchiveUtil.Entry e = es.get(i);
                        FileItem it = new FileItem();
                        it.name = e.name;
                        it.dir = e.dir;
                        it.size = e.size;
                        it.path = prefix.length() == 0 ? e.name : prefix + "/" + e.name;
                        list.add(it);
                    }
                }
                ui.post(new Runnable() {
                    public void run() {
                        if (!title.equals(paneTitle(p))) return;
                        p.ad.selecting = false;
                        p.ad.selected.clear();
                        p.ad.setData(list);
                        if (p.tip != null) {
                            p.tip.setVisibility(list.isEmpty() ? View.VISIBLE : View.GONE);
                        }
                        // 换目录时内容淡进来，硬切会很生硬
                        Fx.fadeIn(p.lv, Fx.SWAP);
                        String rootTag = Shell.hasRoot() ? "ROOT" : "无ROOT";
                        if (archive != null) {
                            p.foot.setText("压缩包 · " + list.size() + " 项");
                        } else if (list.isEmpty()) {
                            p.foot.setText(rootTag + " · 空目录或无权限");
                        } else {
                            p.foot.setText(rootTag + " · " + list.size() + " 项 · " + sortName());
                        }
                        updateSelLabel();
                    }
                });
            }
        }).start();
    }

    private void sortList(ArrayList<FileItem> list) {
        final int mode = sortMode;
        Collections.sort(list, new Comparator<FileItem>() {
            public int compare(FileItem a, FileItem b) {
                if (a.dir != b.dir) return a.dir ? -1 : 1;
                if (mode == 1) return a.size == b.size ? 0 : (a.size > b.size ? -1 : 1);
                if (mode == 2) return b.time.compareTo(a.time);
                if (mode == 3) {
                    String ea = ext(a.name);
                    String eb = ext(b.name);
                    int c = ea.compareToIgnoreCase(eb);
                    if (c != 0) return c;
                }
                return a.name.compareToIgnoreCase(b.name);
            }
        });
    }

    private static String ext(String n) {
        int i = n.lastIndexOf('.');
        return i > 0 ? n.substring(i + 1) : "";
    }

    private String sortLabel() {
        return "排序：" + sortName();
    }

    private void refreshSortBtn() {
        if (sortBtn != null) sortBtn.setText(sortLabel());
    }

    private String sortName() {
        switch (sortMode) {
            case 1: return "大小";
            case 2: return "时间";
            case 3: return "类型";
            default: return "名称";
        }
    }

    private void askPath(final Pane p) {
        final EditText et = new EditText(this);
        et.setText(p.path);
        et.setSelectAllOnFocus(true);
        et.setTextColor(TXT);
        et.setInputType(InputType.TYPE_CLASS_TEXT);
        FrameLayout wrap = new FrameLayout(this);
        wrap.setPadding(dp(16), dp(4), dp(16), dp(4));
        wrap.addView(et);
        Sheet.prompt(this, "跳转到路径", p.path, "输入完整路径，如 /sdcard/Download", "跳转",
                new Sheet.TextCallback() {
                    public void onText(String v) { openIn(p, v); }
                });
    }

    private Pane other(Pane p) {
        return p == left ? right : left;
    }

    // ---------------- 选择 ----------------

    private void toggleSelect(Pane p, FileItem it) {
        if (p.ad.selected.contains(it.path)) {
            p.ad.selected.remove(it.path);
        } else {
            p.ad.selected.add(it.path);
        }
        if (p.ad.selected.isEmpty()) {
            exitSelect(p);
            return;
        }
        p.ad.selecting = true;
        selFrom = p;
        p.ad.notifyDataSetChanged();
        updateSelLabel();
    }

    /** 从起点拖到当前位置，这一段全部选中（起点之前已选的不动）。 */
    private void selectRange(Pane p, int from, int to) {
        if (from < 0 || to < 0) return;
        int lo = Math.min(from, to);
        int hi = Math.max(from, to);
        if (hi >= p.ad.getCount()) hi = p.ad.getCount() - 1;
        p.ad.selected.clear();
        if (p.baseSel != null) p.ad.selected.addAll(p.baseSel);
        for (int i = lo; i <= hi; i++) {
            FileItem it = p.ad.get(i);
            if (it != null && !p.ad.selected.contains(it.path)) p.ad.selected.add(it.path);
        }
        p.ad.selecting = !p.ad.selected.isEmpty();
        if (!p.ad.selected.isEmpty()) selFrom = p;
        p.ad.notifyDataSetChanged();
        updateSelLabel();
    }

    /**
     * 横滑选中：
     * 第一次横滑 → 选中这一行并记成锚点；
     * 再横滑另一行 → 从锚点拉到这一行，中间全部选中（含两头）；
     * 横滑锚点这一行本身 → 取消它，锚点清掉。
     */
    private void swipeSelect(Pane p, int idx) {
        if (idx < 0 || idx >= p.ad.getCount()) return;
        FileItem it = p.ad.get(idx);
        if (it == null) return;
        if (p.ad.selecting && p.swipeAnchor >= 0 && p.swipeAnchor != idx) {
            p.baseSel = new ArrayList<String>(p.ad.selected);
            selectRange(p, p.swipeAnchor, idx);
            p.swipeAnchor = idx;
            p.lv.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
            return;
        }
        if (p.ad.selected.contains(it.path)) {
            p.ad.selected.remove(it.path);
            if (p.swipeAnchor == idx) p.swipeAnchor = -1;
            if (p.ad.selected.isEmpty()) p.ad.selecting = false;
            p.ad.notifyDataSetChanged();
            updateSelLabel();
            return;
        }
        p.ad.selecting = true;
        p.ad.selected.add(it.path);
        p.swipeAnchor = idx;
        p.ad.notifyDataSetChanged();
        updateSelLabel();
        p.lv.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP);
    }

    private void selectAll(Pane p) {
        for (int i = 0; i < p.ad.getCount(); i++) {
            FileItem it = p.ad.get(i);
            if (it != null && !p.ad.selected.contains(it.path)) p.ad.selected.add(it.path);
        }
        p.ad.selecting = true;
        if (!p.ad.selected.isEmpty()) selFrom = p;
        p.ad.notifyDataSetChanged();
        updateSelLabel();
    }

    private void exitSelect(Pane p) {
        p.ad.selecting = false;
        p.swipeAnchor = -1;
        p.ad.selected.clear();
        if (selFrom == p) selFrom = null;
        p.ad.notifyDataSetChanged();
        updateSelLabel();
    }

    /**
     * 真正要搬运的源栏：优先活动栏（里面有选中），
     * 否则看另一栏——这样选完文件再去点对栏目录，复制/移动按钮不会变灰。
     */
    private Pane srcPane() {
        // 选中的那一栏就是源，跟“手指现在点在哪一栏”无关：
        // 选完文件去另一栏挑目标目录，源不该跟着手指跑掉。
        if (selFrom != null && !selFrom.ad.selected.isEmpty()) return selFrom;
        if (active == null) return null;
        if (!active.ad.selected.isEmpty()) return active;
        Pane o = other(active);
        if (o != null && !o.ad.selected.isEmpty()) return o;
        return active;
    }

    private void updateSelLabel() {
        if (active == null) return;
        Pane src = srcPane();
        int n = src.ad.selected.size();
        String where = src.archive == null ? Shell.baseName(src.path) : "压缩包";
        if (n == 0) {
            selLabel.setText("横滑连选 · 长按进入多选");
        } else {
            Pane to = other(src);
            String dest = to == null ? "" : (to.archive == null ? Shell.baseName(to.path) : "压缩包");
            selLabel.setText("已选 " + n + " 项 · " + where + " → " + dest);
        }
        // 空闲提示看一眼就够，别一直杵在那儿抢眼
        selLabel.animate().cancel();
        selLabel.setAlpha(1f);
        selLabel.removeCallbacks(hintDim);
        if (n == 0) selLabel.postDelayed(hintDim, 2400);
        boolean has = n > 0;
        setBtn(btnCopy, has);
        setBtn(btnMove, has);
        setBtn(btnDel, has && src.archive == null);
    }

    /** 底栏「更多」：选择与文件操作用不到大按钮的那些。 */
    /** 只有真正的压缩包才"点了就展开"；apk/xapk 还是走菜单，免得点一下装不了。 */
    private boolean zipOpenable(String name) {
        if (name == null) return false;
        String n = name.toLowerCase();
        if (n.endsWith(".apk") || n.endsWith(".xapk")) return false;
        return ArchiveUtil.isArchive(name);
    }

    /** 更多：三列磁贴，一屏点完，不再是一长条单列。 */
    private void showMore() {
        if (active == null) return;
        final Pane p = active;

        Dialog d = new Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout sheet = new LinearLayout(this);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setPadding(dp(14), dp(14), dp(14), dp(12));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Skin.light() ? 0xFFFFFFFF : 0xFF181B21);
        bg.setCornerRadius(dp(22));
        bg.setStroke(dp(1), Skin.ink(0x1C));
        sheet.setBackground(bg);

        TextView title = new TextView(this);
        title.setText("更多");
        title.setTextColor(TXT);
        title.setTextSize(15);
        title.setTypeface(null, Typeface.BOLD);
        title.setPadding(dp(4), 0, 0, dp(10));
        sheet.addView(title);

        final Dialog dlg = d;
        String[][] tiles = {
                {"✦", "全选"}, {"◐", "反选"}, {"✕", "取消选择"},
                {"⇅", "排序"}, {"＋", "新建"}, {"⟳", "刷新"},
                {"ⓘ", "属性"}, {"⇪", "分享"}, {"⤵", "解压"},
                {"✎", "重命名"}, {"755", "设为 755"}, {"777", "设为 777"},
                {"⤴", "压缩 zip"}, {"◍", "模糊强度"}, {"⇱", "打开方式"},
                {"⤓", "安装 APK"},
        };
        for (int i = 0; i < tiles.length; i += 3) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rowLp.topMargin = dp(4);
            for (int c = 0; c < 3; c++) {
                final int idx = i + c;
                if (idx >= tiles.length) {
                    View pad = new View(this);
                    row.addView(pad, new LinearLayout.LayoutParams(0, dp(58), 1f));
                    continue;
                }
                final String glyph = tiles[idx][0];
                final String label = tiles[idx][1];
                LinearLayout box = new LinearLayout(this);
                box.setOrientation(LinearLayout.VERTICAL);
                box.setGravity(Gravity.CENTER);
                box.setClickable(true);
                GradientDrawable g = new GradientDrawable();
                g.setColor(Skin.ink(0x14));
                g.setCornerRadius(dp(14));
                g.setStroke(dp(1), Skin.ink(0x12));
                box.setBackground(g);
                TextView ic = new TextView(this);
                ic.setText(glyph);
                ic.setTextSize(15);
                ic.setTextColor(TXT);
                ic.setGravity(Gravity.CENTER);
                ic.setIncludeFontPadding(false);
                box.addView(ic);
                TextView tx = new TextView(this);
                tx.setText(label);
                tx.setTextSize(10);
                tx.setTextColor(MUTE);
                tx.setGravity(Gravity.CENTER);
                tx.setSingleLine(true);
                LinearLayout.LayoutParams tlp2 = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                tlp2.topMargin = dp(3);
                box.addView(tx, tlp2);
                LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(0, dp(58), 1f);
                blp.setMargins(dp(4), 0, dp(4), 0);
                box.setOnClickListener(new View.OnClickListener() {
                    public void onClick(View v) {
                        dlg.dismiss();
                        runMore(idx);
                    }
                });
                row.addView(box, blp);
            }
            sheet.addView(row, rowLp);
        }
        int sw = getResources().getDisplayMetrics().widthPixels;
        int pw = Math.round(sw * 0.88f);
        d.setContentView(sheet, new ViewGroup.LayoutParams(pw, ViewGroup.LayoutParams.WRAP_CONTENT));
        d.show();
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setLayout(pw, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
    }

    /** 外部"打开方式"自检：系统到底认不认识本应用的定位入口，一查就知道真伪。 */
    private void openWithSelfCheck() {
        StringBuilder sb = new StringBuilder();
        try {
            PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
            sb.append("版本 ").append(pi.versionName).append("（vc").append(pi.versionCode).append("）\n");
        } catch (Throwable t) {
            sb.append("版本未知\n");
        }
        sb.append("包名 ").append(getPackageName()).append("\n\n");

        checkOne(sb, "① 地址 + 类型（QQ 这种）",
                Uri.parse("content://com.tencent.mobileqq.fileprovider/x.sh"), "application/octet-stream");
        checkOne(sb, "② 只有地址（没有类型）",
                Uri.parse("file:///sdcard/Download/x.sh"), null);
        checkOne(sb, "③ 只有类型（没有地址）", null, "text/plain");

        boolean me = sb.indexOf(getPackageName() + "/") >= 0;
        sb.append("\n结论：");
        if (me) {
            sb.append("系统认得出「定位所在位置」，选择器里没出现就是系统那边的策略问题。");
        } else {
            sb.append("系统一个都没认出来 —— 说明装上去的这个包没有带定位入口，先确认版本号。");
        }
        final String msg = sb.toString();

        Sheet.message(this, "外部打开方式自检", msg, new String[]{"复制", "好"},
                new Runnable[]{new Runnable() {
                    public void run() {
                        try {
                            android.content.ClipboardManager cm =
                                    (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                            cm.setPrimaryClip(android.content.ClipData.newPlainText("filebox", msg));
                            toast("已复制");
                        } catch (Throwable t) { }
                    }
                }, null});
    }

    private void checkOne(StringBuilder sb, String label, Uri data, String type) {
        Intent probe = new Intent(Intent.ACTION_VIEW);
        if (data != null && type != null) probe.setDataAndType(data, type);
        else if (data != null) probe.setData(data);
        else probe.setType(type);
        java.util.List<ResolveInfo> rs = null;
        try {
            rs = getPackageManager().queryIntentActivities(probe, PackageManager.MATCH_DEFAULT_ONLY);
        } catch (Throwable t) { }
        sb.append(label).append("：").append(rs == null ? 0 : rs.size()).append(" 个\n");
        if (rs != null) {
            int show = Math.min(rs.size(), 6);
            for (int i = 0; i < show; i++) {
                ResolveInfo ri = rs.get(i);
                if (ri == null || ri.activityInfo == null) continue;
                sb.append("   · ").append(ri.activityInfo.packageName).append("/")
                        .append(ri.activityInfo.name).append("\n");
            }
            if (rs.size() > show) sb.append("   …\n");
        }
        sb.append("\n");
    }

    private void runMore(int idx) {
        Pane p = active;
        if (p == null) return;
        switch (idx) {
            case 0: selectAll(p); break;
            case 1: invertSelect(p); break;
            case 2: exitSelect(p); break;
            case 3: showSort(); break;
            case 4: newItem(p); break;
            case 5: reload(p); break;
            case 6: propsSel(p); break;
            case 7: shareSel(srcPane()); break;
            case 8: extractSelectedArchive(); break;
            case 9: renameSel(p); break;
            case 10: chmodSel("755"); break;
            case 11: chmodSel("777"); break;
            case 12: compressSel(p); break;
            case 13: showBlur(); break;
            case 14: openWithSel(); break;
            case 15: installSel(); break;
            default: break;
        }
    }

    /** 压缩包不再弹菜单，解压入口收到这里：按当前选中的那一个压缩包来。 */
    private void extractSelectedArchive() {
        Pane p = srcPane();
        if (p == null) p = active;
        if (p == null) return;
        ArrayList<String> sel = new ArrayList<String>(p.ad.selected);
        String path = sel.size() == 1 ? sel.get(0) : null;
        if (path == null || !ArchiveUtil.isArchive(Shell.baseName(path))) {
            toast("先选中一个压缩包再点解压");
            return;
        }
        final String one = path;
        final String target = other(p) == null ? p.path : other(p).path;
        final String[] items = {"解压到另一栏（保持包内路径）", "解压到指定目录…"};
        Sheet.list(this, Shell.baseName(one), "选中了一个压缩包",
                new String[]{"解压到另一栏（保持包内路径）", "解压到指定目录…"}, -1,
                new Runnable[]{
                        new Runnable() { public void run() { extractWholeFrom(one, target); } },
                        new Runnable() { public void run() { extractWholeToDir(one); } }
                });
    }

    private void extractWholeFrom(final String archive, final String dest) {
        showProgress("正在解压…");
        new Thread(new Runnable() {
            public void run() {
                final int ok = ArchiveUtil.extractAll(MainActivity.this, archive, dest);
                ui.post(new Runnable() {
                    public void run() {
                        hideProgress();
                        toast(ok > 0 ? "已解压 " + ok + " 个文件到 " + dest : "解压失败");
                        reload(left);
                        reload(right);
                    }
                });
            }
        }).start();
    }

    private void extractWholeToDir(final String archive) {
        final EditText et = new EditText(this);
        Pane o = other(active == null ? left : active);
        et.setText(o == null ? "/sdcard" : o.path);
        et.setTextColor(TXT);
        FrameLayout wrap = new FrameLayout(this);
        wrap.setPadding(dp(16), dp(4), dp(16), dp(4));
        wrap.addView(et);
        Sheet.prompt(this, "解压到目录", o == null ? "/sdcard" : o.path, "目标目录", "解压",
                new Sheet.TextCallback() {
                    public void onText(String path) { extractWholeFrom(archive, path); }
                });
    }

    private void invertSelect(Pane p) {
        ArrayList<String> old = new ArrayList<String>(p.ad.selected);
        ArrayList<String> next = new ArrayList<String>();
        for (int i = 0; i < p.ad.getCount(); i++) {
            FileItem it = p.ad.get(i);
            if (it != null && !old.contains(it.path)) next.add(it.path);
        }
        p.ad.selected.clear();
        p.ad.selected.addAll(next);
        p.ad.selecting = !next.isEmpty();
        if (!next.isEmpty()) selFrom = p;
        p.swipeAnchor = -1;
        p.ad.notifyDataSetChanged();
        updateSelLabel();
    }

    private ArrayList<String> selPaths(Pane p) {
        return new ArrayList<String>(p.ad.selected);
    }

    // ---------------- 文件操作 ----------------

    // ---------------- 寄存站 ----------------
    // 寄存站放在应用私有数据目录里：/data/data/<包名>/files/stash
    // 这样用备份工具（Swift Backup / 钛备份 / TWRP 备份 /data）连应用数据一起备份，
    // 卸载或刷机后恢复应用数据，寄存的文件原样还在，不需要额外挂外部存储。

    private File stashDir() {
        File d = new File(getFilesDir(), "stash");
        if (!d.exists()) {
            try { d.mkdirs(); } catch (Throwable t) { }
        }
        return d;
    }

    private String stashPath() {
        return stashDir().getAbsolutePath();
    }

    /** 是不是已经在寄存站里面（避免把寄存站自己再寄存一份）。 */
    private boolean inStash(String path) {
        if (path == null) return false;
        String root = stashPath();
        return path.equals(root) || path.startsWith(root + "/");
    }

    /** 在当前活动栏打开寄存站。 */
    private void openStash(Pane pane) {
        Pane p = pane == null ? active : pane;
        if (p == null) return;
        stashDir();
        if (p.archive != null) {
            toast("这一栏在压缩包里，先退出压缩包");
            return;
        }
        openIn(p, stashPath());
    }

    /** 把选中的条目复制一份到寄存站（原文件不动）。 */
    private void stashSel() {
        // 只认当前活动栏、且真的处于多选状态：避免另一栏残留的旧选中被一起搬走
        final Pane from = active;
        if (from == null || from.ad == null) return;
        if (!from.ad.selecting || from.ad.selected.isEmpty()) {
            toast("先长按选中要寄存的文件");
            return;
        }
        ArrayList<String> raw = selPaths(from);
        if (raw.isEmpty()) {
            toast("先长按选中要寄存的文件");
            return;
        }
        final ArrayList<String> paths = new ArrayList<String>();
        for (int i = 0; i < raw.size(); i++) {
            if (!inStash(raw.get(i))) paths.add(raw.get(i));
        }
        if (paths.isEmpty()) {
            toast("这些已经在寄存站里了");
            return;
        }
        final String dest = stashPath();
        if (from.archive != null) {
            final String archive = from.archive;
            showProgress("正在寄存…");
            new Thread(new Runnable() {
                public void run() {
                    final int ok = ArchiveUtil.extract(MainActivity.this, archive, paths, dest);
                    ui.post(new Runnable() {
                        public void run() {
                            hideProgress();
                            fixStashOwner(dest);
                            toast("已寄存 " + ok + " 项到寄存站");
                            exitSelect(from);
                            reload(from);
                            askOpenStash(dest);
                        }
                    });
                }
            }).start();
            return;
        }

        transferPolicy = -1;
        showProgress("正在寄存…", true);
        new Thread(new Runnable() {
            public void run() {
                final Transfer.Stats st = Transfer.run(paths, dest, false, new Transfer.Cb() {
                    public void progress(final String name, final long done, final long total,
                                         final int idx, final int count) {
                        ui.post(new Runnable() {
                            public void run() {
                                if (progBar == null || progTv == null) return;
                                int pct = total > 0 ? (int) (done * 1000 / total) : 0;
                                progBar.setProgress(pct);
                                StringBuilder sb = new StringBuilder();
                                sb.append(idx + 1).append('/').append(count).append("  ");
                                if (total > 0) sb.append(pct / 10).append("%  ");
                                sb.append(human(done));
                                if (total > 0) sb.append(" / ").append(human(total));
                                sb.append("\n").append(name.length() > 46
                                        ? "…" + name.substring(name.length() - 46) : name);
                                progTv.setText(sb.toString());
                            }
                        });
                    }

                    public int conflict(String name) {
                        return resolveConflict(name);
                    }

                    public boolean cancelled() {
                        return progCancelFlag;
                    }
                });

                ui.post(new Runnable() {
                    public void run() {
                        hideProgress();
                        if (st.copied > 0) fixStashOwner(dest);
                        StringBuilder sb = new StringBuilder("已寄存 ").append(st.copied).append(" 项");
                        if (st.skipped > 0) sb.append("，跳过 ").append(st.skipped);
                        if (st.failed > 0) sb.append("，失败 ").append(st.failed);
                        if (st.failed > 0 && st.lastError != null) {
                            toast(sb.toString() + "（" + st.lastError + "）");
                        } else {
                            toast(sb.toString());
                        }
                        exitSelect(from);
                        reload(from);
                        if (st.copied > 0) askOpenStash(dest);
                    }
                });
            }
        }).start();
    }

    /** root 的 cp 搬进来的文件属主是 root，改回应用自己：备份/删除/再次移动都不受影响。 */
    private void fixStashOwner(final String dest) {
        try {
            final int uid = android.os.Process.myUid();
            new Thread(new Runnable() {
                public void run() {
                    Shell.exec("chown -R " + uid + ":" + uid + " " + Shell.q(dest) + " 2>/dev/null");
                }
            }).start();
        } catch (Throwable t) { }
    }

    /** 寄存完问一句要不要直接看；顺手把路径摊开给人认。 */
    private void askOpenStash(final String dest) {
        Sheet.message(this, "已放进寄存站",
                "位置：" + dest + "\n随应用数据一起备份，卸载或刷机后恢复应用数据即可原样读回。",
                new String[]{"好", "去看"}, new Runnable[]{null, new Runnable() {
                    public void run() { openStash(active); }
                }});
    }

    /** 双栏搬运：普通目录复制/移动，压缩包内改为解压。 */
    private void transfer(final boolean move) {
        final Pane from = srcPane();
        final Pane to = other(from);
        final ArrayList<String> paths = selPaths(from);
        if (from == null || paths.isEmpty()) {
            toast("先在一栏里选中条目");
            return;
        }
        final String dest = to.path;
        if (from.archive != null) {
            if (move) toast("压缩包只读，已改为解压");
            final ArrayList<String> names = paths;
            final String archive = from.archive;
            showProgress("正在解压…");
            new Thread(new Runnable() {
                public void run() {
                    final int ok = ArchiveUtil.extract(MainActivity.this, archive, names, dest);
                    ui.post(new Runnable() {
                        public void run() {
                            hideProgress();
                            toast("已解压 " + ok + " 个文件到 " + dest);
                            exitSelect(from);
                            reload(to);
                        }
                    });
                }
            }).start();
            return;
        }
        if (to.archive != null) {
            toast("对方在压缩包里，改为放到它的上级目录 " + dest);
        }

        transferPolicy = -1;
        showProgress(move ? "正在移动…" : "正在复制…", true);
        new Thread(new Runnable() {
            public void run() {
                final Transfer.Stats st = Transfer.run(paths, dest, move, new Transfer.Cb() {
                    public void progress(final String name, final long done, final long total,
                                         final int idx, final int count) {
                        ui.post(new Runnable() {
                            public void run() {
                                if (progBar == null || progTv == null) return;
                                int pct = total > 0 ? (int) (done * 1000 / total) : 0;
                                progBar.setProgress(pct);
                                StringBuilder sb = new StringBuilder();
                                sb.append(idx + 1).append('/').append(count).append("  ");
                                if (total > 0) sb.append(pct / 10).append("%  ");
                                sb.append(human(done));
                                if (total > 0) sb.append(" / ").append(human(total));
                                sb.append("\n").append(name.length() > 46
                                        ? "…" + name.substring(name.length() - 46) : name);
                                progTv.setText(sb.toString());
                            }
                        });
                    }

                    public int conflict(String name) {
                        return resolveConflict(name);
                    }

                    public boolean cancelled() {
                        return progCancelFlag;
                    }
                });

                ui.post(new Runnable() {
                    public void run() {
                        hideProgress();
                        String verb = move ? "移动" : "复制";
                        StringBuilder sb = new StringBuilder();
                        sb.append(verb).append("完成 ").append(st.copied).append(" 项");
                        if (st.skipped > 0) sb.append("，跳过 ").append(st.skipped);
                        if (st.failed > 0) sb.append("，失败 ").append(st.failed);
                        if (st.cancelled) {
                            toast("已中断：" + (st.partialName == null ? "断点已保留" : st.partialName)
                                    + "，再" + verb + "同一个文件会接着传");
                        } else if (st.failed > 0 && st.lastError != null) {
                            toast(sb.toString() + "（" + st.lastError + "）");
                        } else {
                            toast(sb.toString());
                        }
                        exitSelect(from);
                        reload(from);
                        reload(to);
                    }
                });
            }
        }).start();
    }

    /** 目标重名时在后台线程问一句：覆盖 / 跳过 / 重命名 / 逐个问。 */
    private int resolveConflict(final String name) {
        if (transferPolicy >= 0 && transferPolicy != Transfer.ASK_EACH) return transferPolicy;
        conflictAnswer = Integer.MIN_VALUE;
        ui.post(new Runnable() {
            public void run() { showConflictSheet(name); }
        });
        synchronized (conflictLock) {
            long end = System.currentTimeMillis() + 120000;
            while (conflictAnswer == Integer.MIN_VALUE && System.currentTimeMillis() < end) {
                if (progCancelFlag) break;
                try {
                    conflictLock.wait(200);
                } catch (InterruptedException e) {
                    break;
                }
            }
        }
        int ans = conflictAnswer;
        if (ans == Integer.MIN_VALUE) return Transfer.SKIP;
        if (ans != Transfer.ASK_EACH) transferPolicy = ans;
        return ans;
    }

    private void showConflictSheet(String name) {
        ArrayList<Sheet.Item> l = new ArrayList<Sheet.Item>();
        l.add(new Sheet.Item("⇄", "覆盖").note("用新的替换旧的").run(answer(Transfer.OVERWRITE)));
        l.add(new Sheet.Item("⏭", "跳过").note("旧的留着，这次不搬").run(answer(Transfer.SKIP)));
        l.add(new Sheet.Item("✎", "重命名").note("新的自动加 (1)").run(answer(Transfer.RENAME)));
        l.add(new Sheet.Item("⋯", "逐个询问").note("每个冲突都问一次").run(answer(Transfer.ASK_EACH)));
        Sheet.show(this, "已有同名：" + name, "这一批后面按哪种处理？", l);
    }

    private Runnable answer(final int v) {
        return new Runnable() {
            public void run() {
                synchronized (conflictLock) {
                    conflictAnswer = v;
                    conflictLock.notifyAll();
                }
            }
        };
    }

    /** 分享选中项。压缩包内不行，先解压。 */
    private void shareSel(Pane p) {
        if (p == null) return;
        if (p.archive != null) {
            toast("压缩包内不能直接分享，先解压出来");
            return;
        }
        sharePaths(selPaths(p));
    }

    private final StringBuilder shareLog = new StringBuilder();

    private void logShare(String s) {
        synchronized (shareLog) { shareLog.append(s).append('\n'); }
    }

    private String brief(Shell.Res r) {
        if (r == null) return "null";
        String o = r.out == null ? "" : r.out.trim();
        if (o.length() > 300) o = o.substring(0, 300) + "…";
        return "exit=" + r.code + (o.length() > 0 ? " | " + o : "");
    }

    /** 用 root 判断源路径到底是什么。app 自己 stat 不到 /data/adb 这种 700 目录，exists() 恒为 false。 */
    private String rootKind(String p) {
        Shell.Res r = Shell.exec("if [ -f " + Shell.q(p) + " ]; then echo F; elif [ -d " + Shell.q(p)
                + " ]; then echo D; elif [ -e " + Shell.q(p) + " ]; then echo O; else echo N; fi");
        String o = r == null ? "" : r.out.trim();
        if (o.length() == 0) return "?";
        return String.valueOf(o.charAt(o.length() - 1));
    }

    private void sharePaths(final ArrayList<String> paths) {
        if (paths == null || paths.isEmpty()) {
            toast("先选中要分享的文件");
            return;
        }
        if (paths.size() > 20) {
            toast("一次最多分享 20 个");
            return;
        }
        toast("准备分享…");
        new Thread(new Runnable() {
            public void run() {
                synchronized (shareLog) { shareLog.setLength(0); }
                logShare("版本 4.2.3 / 共 " + paths.size() + " 项");
                File dir = ShareProvider.dir(MainActivity.this);
                logShare("缓存目录: " + dir.getAbsolutePath());
                logShare("  存在=" + dir.exists() + " 可写=" + dir.canWrite());
                ArrayList<Uri> uris = new ArrayList<Uri>();
                long total = 0;
                for (int i = 0; i < paths.size(); i++) {
                    String src = paths.get(i);
                    logShare("[" + (i + 1) + "] " + src);
                    String kind = rootKind(src);
                    logShare("  类型判断: " + kind);
                    if (!"F".equals(kind)) {
                        logShare("  跳过：不是普通文件");
                        continue;
                    }
                    File dst = uniqueShareFile(dir, Shell.baseName(src));
                    boolean ok = copyToShare(src, dst);
                    logShare("  本项结果: " + (ok ? "成功 " + dst.length() + "B" : "失败"));
                    if (ok) {
                        uris.add(ShareProvider.uriFor(MainActivity.this, dst));
                        total += dst.length();
                    }
                }
                logShare("合计成功 " + uris.size() + " 个，共 " + total + "B");
                final ArrayList<Uri> list = uris;
                final long size = total;
                ui.post(new Runnable() {
                    public void run() { openShareChooser(list, size); }
                });
            }
        }).start();
    }

    /**
     * 把 root 私有目录里的文件变成"本应用的一个文件"。
     * 关键：不依赖 app 自己的 stat（会因目录 700 而误判不存在），也不依赖 su 能写 app 私有目录。
     */
    private boolean copyToShare(String src, File dst) {
        String s = Shell.q(src);
        String d = Shell.q(dst.getAbsolutePath());

        try {
            new FileOutputStream(dst).close();
            logShare("  建空文件: OK");
        } catch (Throwable t) {
            logShare("  建空文件失败: " + t);
            return false;
        }

        logShare("  root 可读: " + brief(Shell.exec("test -r " + s + " && echo YES || echo NO")));
        long size = -1;
        try {
            Shell.Res rs = Shell.exec("wc -c < " + s + " 2>/dev/null");
            size = Long.parseLong(rs.out.trim());
        } catch (Throwable t) { }
        logShare("  源大小: " + size + "B");

        // 路 1：su 直接拷（有些环境允许写 app 目录）
        Shell.Res r1 = Shell.exec("cp -f " + s + " " + d + " 2>&1 ; echo RC=$?");
        logShare("  cp 直拷: " + brief(r1));
        if (dst.length() > 0) { logShare("  ✓ 走 cp"); return true; }
        if (size == 0) { logShare("  ✓ 源是空文件"); return true; }

        // 路 2：root 把内容吐到 stdout，本应用自己写盘（绕开所有写权限问题）
        Shell.Res r2 = Shell.exec("cat " + s + " 2>/dev/null");
        logShare("  cat 回读: exit=" + (r2 == null ? -1 : r2.code)
                + " 字节=" + (r2 == null || r2.raw == null ? 0 : r2.raw.length));
        if (r2 != null && r2.code == 0 && r2.raw != null && r2.raw.length > 0) {
            if (writeBytes(dst, r2.raw)) { logShare("  ✓ 走 cat"); return true; }
            logShare("  写盘失败");
        }

        // 路 3：dd 分块（大文件，不占内存）
        if (size > 0) {
            FileOutputStream fo = null;
            try {
                fo = new FileOutputStream(dst);
                final int CH = 4 * 1024 * 1024;
                long off = 0;
                int guard = 0;
                while (off < size && guard < 4096) {
                    Shell.Res r3 = Shell.exec("dd if=" + s + " bs=" + CH + " skip=" + (off / CH) + " count=1 2>/dev/null");
                    if (r3 == null || r3.raw == null || r3.raw.length == 0) break;
                    fo.write(r3.raw);
                    off += r3.raw.length;
                    guard++;
                    if (r3.raw.length < CH) break;
                }
                fo.flush();
                logShare("  dd 分块: " + off + "B");
                if (off > 0) return true;
            } catch (Throwable t) {
                logShare("  dd 异常: " + t);
            } finally {
                try { if (fo != null) fo.close(); } catch (Throwable t) { }
            }
        }

        logShare("  落盘诊断: " + brief(Shell.exec("ls -laZ " + d + " 2>&1")));
        return dst.length() > 0;
    }

    private void openShareChooser(ArrayList<Uri> uris, long size) {
        if (uris == null || uris.isEmpty()) {
            showShareLog();
            return;
        }
        Intent send;
        if (uris.size() == 1) {
            Uri u0 = uris.get(0);
            send = new Intent(Intent.ACTION_SEND);
            send.setType(ShareProvider.typeOf(u0.getLastPathSegment()));
            send.putExtra(Intent.EXTRA_STREAM, u0);
            // 有的接收方（微信、部分网盘）只认 clipData，不认 EXTRA_STREAM
            send.setClipData(ClipData.newUri(getContentResolver(), u0.getLastPathSegment(), u0));
        } else {
            send = new Intent(Intent.ACTION_SEND_MULTIPLE);
            send.setType("*/*");
            send.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris);
            ClipData cd = null;
            for (int i = 0; i < uris.size(); i++) {
                Uri u = uris.get(i);
                if (cd == null) cd = ClipData.newUri(getContentResolver(), u.getLastPathSegment(), u);
                else cd.addItem(new ClipData.Item(u));
            }
            if (cd != null) send.setClipData(cd);
        }
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        String title = uris.size() == 1 ? "分享文件" : "分享 " + uris.size() + " 个文件";
        if (size > 0) title += "（" + human(size) + "）";
        try {
            Intent chooser = Intent.createChooser(send, title);
            chooser.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(chooser);
        } catch (Throwable t) {
            toast("没有可用的分享应用");
        }
    }

    private static String human(long n) {
        if (n < 1024) return n + " B";
        if (n < 1024L * 1024) return (n / 1024) + " KB";
        if (n < 1024L * 1024 * 1024) return String.format(java.util.Locale.US, "%.1f MB", n / 1048576.0);
        return String.format(java.util.Locale.US, "%.2f GB", n / 1073741824.0);
    }

    private File uniqueShareFile(File dir, String name) {
        if (name == null || name.length() == 0) name = "file";
        File f = new File(dir, name);
        if (!f.exists()) return f;
        String base = name;
        String ext = "";
        int dot = name.lastIndexOf('.');
        if (dot > 0) {
            base = name.substring(0, dot);
            ext = name.substring(dot);
        }
        int k = 2;
        while (true) {
            File t = new File(dir, base + "(" + k + ")" + ext);
            if (!t.exists()) return t;
            k++;
        }
    }

    private boolean copyStream(File src, File dst) {
        java.io.InputStream in = null;
        java.io.OutputStream out = null;
        try {
            in = new java.io.FileInputStream(src);
            out = new java.io.FileOutputStream(dst);
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            out.flush();
            return true;
        } catch (Throwable t) {
            return false;
        } finally {
            try { if (in != null) in.close(); } catch (Throwable t) { }
            try { if (out != null) out.close(); } catch (Throwable t) { }
        }
    }

    /** 分享失败时把整条链路摊开，方便截图定位。 */
    private void showShareLog() {
        String text;
        synchronized (shareLog) { text = shareLog.toString(); }
        if (text.length() == 0) text = "（没有日志：可能在进线程之前就失败了）";
        final String dump = text;
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(11.5f);
        tv.setTextColor(TXT);
        tv.setTypeface(Typeface.MONOSPACE);
        int pad = (int) (getResources().getDisplayMetrics().density * 12);
        tv.setPadding(pad, pad, pad, pad);
        android.widget.ScrollView sv = new android.widget.ScrollView(this);
        sv.addView(tv);
        Sheet.message(this, "分享失败 · 诊断日志", dump, new String[]{"复制日志", "关闭"},
                new Runnable[]{new Runnable() {
                    public void run() {
                        android.content.ClipboardManager cm = (android.content.ClipboardManager)
                                getSystemService(CLIPBOARD_SERVICE);
                        cm.setPrimaryClip(ClipData.newPlainText("log", dump));
                        toast("日志已复制");
                    }
                }, null});
    }

    private boolean writeBytes(File dst, byte[] data) {
        FileOutputStream fo = null;
        try {
            fo = new FileOutputStream(dst);
            fo.write(data);
            fo.flush();
            return true;
        } catch (Throwable t) {
            return false;
        } finally {
            try { if (fo != null) fo.close(); } catch (Throwable t) { }
        }
    }

    /** 启动时把上次分享的副本清掉。 */
    private void cleanShareCache() {
        new Thread(new Runnable() {
            public void run() {
                File d = new File(getCacheDir(), ShareProvider.DIR);
                File[] fs = d.listFiles();
                if (fs != null) {
                    for (int i = 0; i < fs.length; i++) fs[i].delete();
                }
            }
        }).start();
    }

    /** 批量改权限（755 / 777）。 */
    private void chmodSel(final String mode) {
        final Pane p = srcPane();
        final ArrayList<String> paths = selPaths(p);
        if (paths.isEmpty()) {
            toast("先选中条目");
            return;
        }
        new Thread(new Runnable() {
            public void run() {
                int ok = 0;
                for (int i = 0; i < paths.size(); i++) {
                    Shell.Res r = Shell.exec("chmod " + mode + " " + Shell.q(paths.get(i)));
                    if (r != null && r.code == 0) ok++;
                }
                final int n = ok;
                ui.post(new Runnable() {
                    public void run() {
                        toast("已设为 " + mode + "：" + n + " 项");
                        reload(p);
                    }
                });
            }
        }).start();
    }

    /** 选权限，改完刷新当前栏。 */
    private void choosePermFor(final ArrayList<String> paths) {
        final String[] opts = new String[]{"644 · 普通文件（读写）", "755 · 可执行 / 脚本",
                "600 · 仅自己可读写", "777 · 全部权限"};
        final String[] vals = new String[]{"644", "755", "600", "777"};
        Runnable[] runs = new Runnable[vals.length];
        for (int i = 0; i < vals.length; i++) {
            final String mode = vals[i];
            runs[i] = new Runnable() {
                public void run() { applyPerm(paths, mode); }
            };
        }
        Sheet.list(this, "修改权限", paths.size() + " 个文件 · chmod", opts, -1, runs);
    }

    private void swapPanes() {
        String a = left.path;
        String aa = left.archive;
        String ai = left.inner;
        left.path = right.path;
        left.archive = right.archive;
        left.inner = right.inner;
        right.path = a;
        right.archive = aa;
        right.inner = ai;
        reload(left);
        reload(right);
        toast("已交换左右栏");
    }

    private void deleteSel(final Pane p) {
        if (p.archive != null) {
            toast("压缩包内不能删除");
            return;
        }
        final ArrayList<String> paths = selPaths(p);
        if (paths.isEmpty()) {
            toast("先选中文件");
            return;
        }
        Sheet.message(this, "删除确认", "永久删除 " + paths.size() + " 项，不可恢复",
                new String[]{"取消", "删除"}, new Runnable[]{null, new Runnable() {
                    public void run() {
                        for (int i = 0; i < paths.size(); i++) Shell.del(paths.get(i));
                        exitSelect(p);
                        reload(p);
                    }
                }});
    }

    /** 压缩失败时给出具体原因，不再只弹“压缩失败”。 */
    private String zipErr(int code, String dest) {
        if (code == ArchiveUtil.ERR_SPACE) return "空间不够：先清理或换个目标目录";
        if (code == ArchiveUtil.ERR_STAGE) return "中转失败：源没拷出来（" + ArchiveUtil.lastStageNote + "）";
        if (code == ArchiveUtil.ERR_PLACE) return "写到 " + Shell.parent(dest) + " 失败：目录不可写或被 SELinux 拦了";
        return "压包过程出错，已清理临时文件，重试一次";
    }

    private void renameSel(final Pane p) {
        if (p.archive != null) {
            toast("压缩包内不能改名");
            return;
        }
        ArrayList<String> paths = selPaths(p);
        if (paths.size() != 1) {
            toast("重命名请只选一个");
            return;
        }
        renameOne(paths.get(0), p);
    }

    /** 把当前栏选中的文件/目录打包成 zip，放到当前栏目录下。 */
    private void compressSel(final Pane p) {
        if (p.archive != null) {
            toast("压缩包内不能再压缩");
            return;
        }
        final ArrayList<String> paths = selPaths(p);
        if (paths.isEmpty()) {
            toast("先选中要压缩的文件");
            return;
        }
        String defName;
        if (paths.size() == 1) {
            String n = Shell.baseName(paths.get(0));
            int dot = n.lastIndexOf('.');
            defName = (dot > 0 ? n.substring(0, dot) : n) + ".zip";
        } else {
            defName = "archive.zip";
        }
        final EditText et = new EditText(this);
        et.setText(defName);
        et.setSelectAllOnFocus(true);
        et.setTextColor(TXT);
        Sheet.prompt(this, "压缩到当前栏", defName, "压缩包名", "压缩",
                new Sheet.TextCallback() {
                    public void onText(String name) { compressTo(paths, p, name); }
                });
    }

    private void renameOne(final String from, final Pane p) {
        final EditText et = new EditText(this);
        et.setText(Shell.baseName(from));
        et.setSelectAllOnFocus(true);
        et.setTextColor(TXT);
        Sheet.prompt(this, "重命名为", Shell.baseName(from), "新文件名", "确定",
                new Sheet.TextCallback() {
                    public void onText(String name) {
                        Shell.rename(from, Shell.join(Shell.parent(from), name));
                        reload(p);
                    }
                });
    }

    private void propsSel(final Pane p) {
        ArrayList<String> paths = selPaths(p);
        if (paths.size() != 1) {
            toast("属性请只选一个");
            return;
        }
        if (p.archive != null) {
            archiveProps(p, paths.get(0));
            return;
        }
        props(paths.get(0));
    }

    private void archiveProps(Pane p, String rel) {
        long size = 0;
        boolean isDir = false;
        ArrayList<ArchiveUtil.Entry> all = ArchiveUtil.list(this, p.archive);
        for (int i = 0; i < all.size(); i++) {
            if (all.get(i).name.equals(rel)) {
                size = all.get(i).size;
                isDir = all.get(i).dir;
                break;
            }
        }
        String msg;
        if (isDir) {
            long sum = 0;
            int files = 0, dirs = 0;
            String prefix = rel.endsWith("/") ? rel : rel + "/";
            for (int i = 0; i < all.size(); i++) {
                ArchiveUtil.Entry e = all.get(i);
                if (e.name.startsWith(prefix)) {
                    if (e.dir) dirs++; else { files++; sum += e.size; }
                }
            }
            msg = "所在压缩包：" + p.archive + "\n包内路径：" + rel
                    + "\n类型：文件夹\n内含：" + files + " 个文件，" + dirs + " 个文件夹（不含自身）"
                    + "\n未压缩合计：" + FileItem.sizeText(sum);
        } else {
            msg = "所在压缩包：" + p.archive + "\n包内路径：" + rel
                    + "\n类型：文件\n大小：" + FileItem.sizeText(size)
                    + "（" + size + " 字节）";
        }
        Sheet.message(this, Shell.baseName(rel), msg, null, null);
    }

    private void props(final String path) {
        toast("正在统计属性…");
        new Thread(new Runnable() {
            public void run() {
                final String msg = buildProps(path);
                ui.post(new Runnable() {
                    public void run() {
                        if (msg == null) {
                            toast("读不到这个条目的属性");
                            return;
                        }
                        Sheet.message(MainActivity.this, Shell.baseName(path), msg,
                                new String[]{"改755", "复制路径", "关闭"}, new Runnable[]{
                                        new Runnable() {
                                            public void run() {
                                                Shell.chmod(path, "755");
                                                toast("已尝试设为 755");
                                            }
                                        },
                                        new Runnable() { public void run() { copyPath(path); } },
                                        null});
                    }
                });
            }
        }).start();
    }

    /** 把 stat 的英文输出翻成人话：类型、大小、占用、权限、属主、时间。 */
    private String buildProps(String path) {
        StringBuilder sb = new StringBuilder();
        String typeRaw = "", sizeRaw = "0", octal = "", permRaw = "";
        String owner = "", group = "", uid = "", gid = "", mtime = "", target = "";

        Shell.Res r = Shell.exec("stat -c '%F|%s|%a|%A|%U|%G|%u|%g|%y|%N' " + Shell.q(path));
        if (r != null && r.code == 0 && r.out.trim().length() > 0) {
            String line = r.out.trim();
            String[] f = line.split("\\|", 10);
            if (f.length >= 10) {
                typeRaw = f[0].trim();
                sizeRaw = f[1].trim();
                octal = f[2].trim();
                permRaw = f[3].trim();
                owner = f[4].trim();
                group = f[5].trim();
                uid = f[6].trim();
                gid = f[7].trim();
                mtime = f[8].trim();
                target = f[9].trim();
            }
        }

        boolean dir = typeRaw.toLowerCase().contains("directory");
        boolean link = typeRaw.toLowerCase().contains("link");

        String typeCn;
        String tl = typeRaw.toLowerCase();
        if (tl.contains("directory")) typeCn = "文件夹";
        else if (tl.contains("symbolic link")) typeCn = "符号链接";
        else if (tl.contains("regular empty file")) typeCn = "空文件";
        else if (tl.contains("regular file")) typeCn = "文件";
        else if (tl.contains("socket")) typeCn = "套接字";
        else if (tl.contains("fifo")) typeCn = "管道";
        else if (tl.contains("character")) typeCn = "字符设备";
        else if (tl.contains("block")) typeCn = "块设备";
        else typeCn = typeRaw.length() > 0 ? typeRaw : "未知";

        long fileSize = 0;
        try { fileSize = Long.parseLong(sizeRaw); } catch (Throwable t) { }

        sb.append("名称：").append(Shell.baseName(path)).append("\n");
        sb.append("类型：").append(typeCn);
        if (link && target.length() > 0) {
            int arrow = target.indexOf("->");
            if (arrow > 0) sb.append("（指向 ").append(target.substring(arrow + 2).trim()).append("）");
        }
        sb.append("\n");

        if (dir) {
            long bytes = Shell.duBytes(path);
            int[] cnt = Shell.countTree(path);
            sb.append("占用空间：").append(FileItem.sizeText(bytes)).append("\n");
            sb.append("内含：").append(cnt[0]).append(" 个文件，")
              .append(cnt[1]).append(" 个文件夹\n");
        } else {
            sb.append("大小：").append(FileItem.sizeText(fileSize))
              .append("（").append(fileSize).append(" 字节）\n");
        }

        if (permRaw.length() > 0) {
            sb.append("权限：").append(permRaw);
            if (octal.length() > 0) sb.append("（").append(octal).append("）");
            String cn = permCn(permRaw);
            if (cn.length() > 0) sb.append("\n　　　").append(cn);
            sb.append("\n");
        }
        if (owner.length() > 0) {
            sb.append("属主：").append(owner).append(":").append(group);
            if (uid.length() > 0) sb.append("（uid ").append(uid).append(" / gid ").append(gid).append("）");
            sb.append("\n");
        }
        if (mtime.length() > 0) {
            String t = mtime.length() > 19 ? mtime.substring(0, 19) : mtime;
            sb.append("修改时间：").append(t).append("\n");
        }
        sb.append("路径：").append(path);
        return sb.toString();
    }

    /** 把 rwxr-xr-x 这种翻成中文一句话。 */
    private String permCn(String perm) {
        if (perm == null || perm.length() < 10) return "";
        StringBuilder sb = new StringBuilder();
        String[] who = {"属主", "同组", "其他人"};
        for (int i = 0; i < 3; i++) {
            char r = perm.charAt(1 + i * 3);
            char w = perm.charAt(2 + i * 3);
            char x = perm.charAt(3 + i * 3);
            StringBuilder p = new StringBuilder();
            if (r == 'r') p.append("读");
            if (w == 'w') p.append("写");
            if (x == 'x' || x == 's' || x == 't') p.append("执行");
            if (p.length() == 0) p.append("无权限");
            if (sb.length() > 0) sb.append("，");
            sb.append(who[i]).append(" ").append(p);
        }
        return sb.toString();
    }

    private void copyPath(String path) {
        android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        cm.setPrimaryClip(android.content.ClipData.newPlainText("path", path));
        toast("路径已复制");
    }

    private void newItem(final Pane p) {
        if (p.archive != null) {
            toast("压缩包内不能新建");
            return;
        }
        final String[] items = new String[]{"新建文件夹", "新建空文件"};
        Sheet.list(this, "在 " + Shell.baseName(p.path) + " 新建", null,
                new String[]{"新建文件夹", "新建空文件"}, -1, new Runnable[]{
                        new Runnable() { public void run() { askName(true, p); } },
                        new Runnable() { public void run() { askName(false, p); } }
                });
    }

    private void askName(final boolean dir, final Pane p) {
        final EditText et = new EditText(this);
        et.setText(dir ? "新文件夹" : "新建文件.txt");
        et.setSelectAllOnFocus(true);
        et.setTextColor(TXT);
        FrameLayout wrap = new FrameLayout(this);
        wrap.setPadding(dp(16), dp(4), dp(16), dp(4));
        wrap.addView(et);
        Sheet.prompt(this, dir ? "文件夹名称" : "文件名称",
                dir ? "新文件夹" : "新建文件.txt", dir ? "文件夹名" : "文件名", "创建",
                new Sheet.TextCallback() {
                    public void onText(String name) {
                        String target = Shell.join(p.path, name);
                        boolean ok = dir ? Shell.mkdir(target) : Shell.touch(target);
                        if (!ok) toast("创建失败，检查权限");
                        reload(p);
                    }
                });
    }

    // ---------------- 文件菜单 ----------------

    /** 能当脚本跑的：.sh/.bash/.zsh，或名字里根本没有后缀。 */
    private static boolean scriptish(String name) {
        if (name == null) return false;
        String t = name.toLowerCase();
        if (t.endsWith(".sh") || t.endsWith(".bash") || t.endsWith(".zsh")
                || t.endsWith(".mksh") || t.endsWith(".ash")) return true;
        int dot = name.lastIndexOf('.');
        return dot < 0 || dot == 0;
    }

    private void fileMenu(final Pane p, final FileItem it) {
        final ArrayList<String> items = new ArrayList<String>();
        if (p.archive != null) {
            items.add("预览内容");
            items.add("解压到另一栏（保持包内路径）");
            items.add("解压到另一栏（平铺，不带文件夹）");
            items.add("解压到指定目录");
            items.add("属性");
        } else {
            if (ArchiveUtil.isArchive(it.name)) items.add("用这一栏打开压缩包");
            if (scriptish(it.name)) {
                items.add("以脚本运行（可输入）");
                items.add("编辑脚本");
            }
            if (it.name.toLowerCase().endsWith(".apk")) items.add("安装（系统安装器）");
            items.add("用其他方式打开");
            items.add("文本编辑");
            items.add("权限（chmod）");
            items.add("属性");
            items.add("分享");
            items.add("寄存到寄存站");
            items.add("复制路径");
            items.add("重命名为");
            items.add("删除");
        }

        ArrayList<Sheet.Item> sheet = new ArrayList<Sheet.Item>();
        for (int i = 0; i < items.size(); i++) {
            final String label = items.get(i);
            Sheet.Item si = new Sheet.Item(menuIcon(label), label);
            if (label.equals("删除")) si.danger();
            si.run(new Runnable() {
                public void run() { fileMenuPick(p, it, label); }
            });
            sheet.add(si);
        }
        Sheet.show(this, it.name, it.sub(), sheet);
    }

    private void fileMenuPick(Pane p, FileItem it, String label) {
        if (label.equals("用这一栏打开压缩包")) {
            openArchive(p, it.path);
        } else if (label.equals("预览内容")) {
            previewEntry(p, it.path);
        } else if (label.equals("解压到另一栏（保持包内路径）")) {
            extractEntry(p, it.path, other(p).path, false);
        } else if (label.equals("解压到另一栏（平铺，不带文件夹）")) {
            extractEntry(p, it.path, other(p).path, true);
        } else if (label.equals("解压到指定目录")) {
            extractTo(p, it.path);
        } else if (label.equals("以脚本运行（可输入）")) {
            Intent i = new Intent(MainActivity.this, TerminalActivity.class);
            i.putExtra("script", it.path);
            startActivity(i);
        } else if (label.equals("编辑脚本")) {
            Intent i = new Intent(MainActivity.this, EditorActivity.class);
            i.putExtra("path", it.path);
            startActivity(i);
        } else if (label.equals("安装（系统安装器）")) {
            installApk(it.path);
        } else if (label.equals("用其他方式打开")) {
            openWithPath(it.path);
        } else if (label.equals("文本编辑")) {
            Intent i = new Intent(MainActivity.this, EditorActivity.class);
            i.putExtra("path", it.path);
            startActivity(i);
        } else if (label.equals("权限（chmod）")) {
            ArrayList<String> one = new ArrayList<String>();
            one.add(it.path);
            choosePermFor(one);
        } else if (label.equals("属性")) {
            if (p.archive != null) archiveProps(p, it.path);
            else props(it.path);
        } else if (label.equals("分享")) {
            ArrayList<String> one2 = new ArrayList<String>();
            one2.add(it.path);
            sharePaths(one2);
        } else if (label.equals("寄存到寄存站")) {
            final String dest = stashPath();
            stashDir();
            showProgress("正在寄存…");
            final String src = it.path;
            new Thread(new Runnable() {
                public void run() {
                    ArrayList<String> one = new ArrayList<String>();
                    one.add(src);
                    final Transfer.Stats st = Transfer.run(one, dest, false, null);
                    ui.post(new Runnable() {
                        public void run() {
                            hideProgress();
                            if (st.copied > 0) {
                                fixStashOwner(dest);
                                toast("已寄存：" + Shell.baseName(src));
                                askOpenStash(dest);
                            } else {
                                toast("寄存失败：" + (st.lastError == null ? "未知原因" : st.lastError));
                            }
                        }
                    });
                }
            }).start();
        } else if (label.equals("复制路径")) {
            copyPath(it.path);
        } else if (label.equals("重命名为")) {
            renameOne(it.path, p);
        } else if (label.equals("删除")) {
            confirmDelete(it.path, p);
        }
    }

    /** 当前要处理的那个文件：有选中就取第一个选中的，没有就提示。 */
    private String onePath() {
        Pane p = active;
        if (p == null) return null;
        if (p.ad.selecting && p.ad.selected.size() > 0) {
            return p.ad.selected.iterator().next();
        }
        if (p.ad.selecting && p.ad.selected.isEmpty()) return null;
        toast("先长按选中一个文件");
        return null;
    }

    private void openWithSel() {
        String path = onePath();
        if (path != null) openWithPath(path);
    }

    private void installSel() {
        String path = onePath();
        if (path == null) return;
        if (!path.toLowerCase().endsWith(".apk")) {
            toast("这不是 apk");
            return;
        }
        installApk(path);
    }

    /** 按后缀猜类型，猜不出就 octet-stream。 */
    private String mimeOf(String path) {
        String n = path == null ? "" : path.toLowerCase();
        if (n.endsWith(".sh")) return "text/x-sh";
        int i = n.lastIndexOf('.');
        if (i > 0 && i + 1 < n.length()) {
            String t = android.webkit.MimeTypeMap.getSingleton()
                    .getMimeTypeFromExtension(n.substring(i + 1));
            if (t != null) return t;
        }
        return "application/octet-stream";
    }

    /**
     * 把真实文件抄进 cache/share，换一个 content:// 地址给别的应用。
     * 安卓 7 以后本应用不能再往外递 file://（FileUriExposedException），只能这样递。
     */
    private Uri stageForView(String path) {
        if (path == null) return null;
        File d = ShareProvider.dir(this);
        String name = Shell.baseName(path);
        if (name == null || name.length() == 0) return null;
        final File dst = new File(d, name);
        final String dabs = dst.getAbsolutePath();
        // 上次可能留下 root 属主的同名文件，先清掉，否则 cp 覆盖后权限还是旧的
        if (dst.exists()) {
            Shell.exec("rm -f " + Shell.q(dabs));
        }
        Shell.exec("cp -f " + Shell.q(path) + " " + Shell.q(dabs));
        // root 的 cp 产出的文件属主是 root、权限可能是 600：
        // 本进程（提供 content:// 的那个）和安装器的扫描进程都会读不到，直接报 EACCES。
        final int myUid = android.os.Process.myUid();
        Shell.exec("chmod 644 " + Shell.q(dabs)
                + "; chown " + myUid + ":" + myUid + " " + Shell.q(dabs));
        if (!dst.isFile() || dst.length() == 0) {
            // 应用自己可能 stat 不到源文件，但 cp 是 root 做的，落盘再确认一次
            if (!Shell.exists(dabs)) {
                toast("复制到临时目录失败");
                return null;
            }
        }
        // 再验一次「本进程真的能读到」，读不到就放宽权限重来，
        // 免得外面拿到一个打不开的 content:// 才报 EACCES。
        if (!appCanRead(dabs)) {
            Shell.exec("chmod 666 " + Shell.q(dabs)
                    + "; chown " + myUid + ":" + myUid + " " + Shell.q(dabs));
            if (!appCanRead(dabs)) {
                toast("临时文件读不了，换个目录再试");
                return null;
            }
        }
        return ShareProvider.uriFor(this, dst);
    }

    /** 本进程能不能真的打开这个文件（属主/权限配错时 open 会 EACCES）。 */
    private boolean appCanRead(String path) {
        java.io.FileInputStream fis = null;
        try {
            fis = new java.io.FileInputStream(path);
            return true;
        } catch (Throwable t) {
            return false;
        } finally {
            if (fis != null) {
                try { fis.close(); } catch (Throwable t) { }
            }
        }
    }

    /** 弹系统的「用其他方式打开」——就是 QQ 长按文件那个面板。 */
    private void openWithPath(String path) {
        if (path == null) return;
        Uri u = stageForView(path);
        if (u == null) return;
        String name = Shell.baseName(path);
        Intent view = new Intent(Intent.ACTION_VIEW);
        view.setDataAndType(u, mimeOf(path));
        view.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        view.setClipData(ClipData.newUri(getContentResolver(), name, u));
        java.util.List<ResolveInfo> rs = getPackageManager()
                .queryIntentActivities(view, PackageManager.MATCH_DEFAULT_ONLY);
        if (rs == null || rs.isEmpty()) {
            // 没人认这个具体类型，退成 */* 让系统自己按候选来
            view.setDataAndType(u, "*/*");
        }
        Intent chooser = Intent.createChooser(view, "用其他方式打开");
        chooser.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivity(chooser);
        } catch (Throwable t) {
            toast("没有可用的打开方式");
        }
    }

    /** 调系统安装器装 apk。 */
    private void installApk(String path) {
        if (path == null) return;
        final Uri u = stageForView(path);
        if (u == null) return;
        final String name = Shell.baseName(path);

        // MIUI 的流程是：安装器收下 URI → 转给「安全中心」的扫描进程 → 再回安装器。
        // 那个扫描进程不在 Intent 的授权链上，只能提前把读权限点对点授给它，
        // 否则它 open 的时候就是 open failed: EACCES (Permission denied)。
        String[] readers = new String[]{
                "com.miui.packageinstaller",
                "com.android.packageinstaller",
                "com.google.android.packageinstaller",
                "com.miui.securitycenter",
                "com.lbe.security.miui",
        };
        for (int k = 0; k < readers.length; k++) {
            try {
                grantUriPermission(readers[k], u, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (Throwable t) { }
        }

        Intent i = new Intent(Intent.ACTION_VIEW);
        i.setDataAndType(u, "application/vnd.android.package-archive");
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
        // ClipData 是老系统上把授权跟着数据一起带走的关键，缺了它只有 target 拿到权限
        try {
            i.setClipData(ClipData.newUri(getContentResolver(), name, u));
        } catch (Throwable t) { }
        try {
            startActivity(i);
        } catch (Throwable t) {
            toast("调不起系统安装器，检查是否允许安装未知应用");
        }
    }

    private void previewEntry(final Pane p, final String rel) {
        toast("读取中…");
        final String archive = p.archive;
        new Thread(new Runnable() {
            public void run() {
                final byte[] data = ArchiveUtil.read(MainActivity.this, archive, rel, 512 * 1024);
                ui.post(new Runnable() {
                    public void run() {
                        if (data == null || data.length == 0) {
                            toast("空文件或读取失败");
                            return;
                        }
                        boolean bin = false;
                        for (int i = 0; i < Math.min(data.length, 4096); i++) {
                            if (data[i] == 0) {
                                bin = true;
                                break;
                            }
                        }
                        if (bin) {
                            toast("二进制文件，无法文本预览");
                            return;
                        }
                        String text;
                        try {
                            text = new String(data, "UTF-8");
                        } catch (Throwable t) {
                            text = new String(data);
                        }
                        Intent i = new Intent(MainActivity.this, EditorActivity.class);
                        i.putExtra("title", Shell.baseName(rel) + "（包内预览）");
                        i.putExtra("text", text);
                        i.putExtra("readonly", true);
                        startActivity(i);
                    }
                });
            }
        }).start();
    }

    private void extractEntry(final Pane p, final String rel, final String dest, final boolean flatten) {
        ArrayList<String> one = new ArrayList<String>();
        one.add(rel);
        final String archive = p.archive;
        showProgress("正在解压…");
        new Thread(new Runnable() {
            public void run() {
                final int ok = ArchiveUtil.extract(MainActivity.this, archive, one, dest, flatten);
                ui.post(new Runnable() {
                    public void run() {
                        hideProgress();
                        toast(ok > 0 ? "已解压 " + ok + " 个文件到 " + dest : "解压失败");
                        reload(other(p));
                    }
                });
            }
        }).start();
    }

    private void extractTo(final Pane p, final String rel) {
        final EditText et = new EditText(this);
        et.setText(other(p).path);
        et.setTextColor(TXT);
        FrameLayout wrap = new FrameLayout(this);
        wrap.setPadding(dp(16), dp(4), dp(16), dp(4));
        wrap.addView(et);
        Sheet.prompt(this, "解压到目录", other(p).path, "目标目录", "解压",
                new Sheet.TextCallback() {
                    public void onText(String path) { extractEntry(p, rel, path, false); }
                });
    }

    private void confirmDelete(final String path, final Pane p) {
        Sheet.message(this, "删除确认", path + "\n\n删除后不可恢复。",
                new String[]{"取消", "删除"}, new Runnable[]{null, new Runnable() {
                    public void run() {
                        if (!Shell.del(path)) toast("删除失败");
                        reload(p);
                    }
                }});
    }

    // ---------------- 书签 ----------------

    private void showBookmarks() {
        final ArrayList<String> names = new ArrayList<String>();
        final ArrayList<String> paths = new ArrayList<String>();
        String raw = sp().getString("labels", "");
        if (raw != null && raw.length() > 0) {
            String[] lines = raw.split("\n");
            for (int i = 0; i < lines.length; i++) {
                int tab = lines[i].indexOf('\t');
                if (tab > 0) {
                    names.add(lines[i].substring(0, tab));
                    paths.add(lines[i].substring(tab + 1));
                }
            }
        }
        names.add("＋ 把活动栏当前目录存为书签");
        paths.add("");
        ArrayList<Sheet.Item> marks = new ArrayList<Sheet.Item>();
        for (int i = 0; i < names.size(); i++) {
            final int idx = i;
            final boolean addNew = idx == names.size() - 1;
            marks.add(new Sheet.Item(addNew ? "＋" : "☆", names.get(i))
                    .note(addNew ? "存到当前栏所在目录" : paths.get(idx))
                    .run(new Runnable() {
                        public void run() {
                            if (addNew) {
                                addBookmark(active.archive == null ? active.path : active.archive);
                            } else {
                                openIn(active, paths.get(idx));
                            }
                        }
                    }));
        }
        marks.add(new Sheet.Item("🗑", "删除书签").danger().run(new Runnable() {
            public void run() { removeBookmark(); }
        }));
        Sheet.show(this, "书签", null, marks);
    }

    private void addBookmark(String path) {
        final EditText et = new EditText(this);
        et.setText(Shell.baseName(path));
        et.setTextColor(TXT);
        FrameLayout wrap = new FrameLayout(this);
        wrap.setPadding(dp(16), dp(4), dp(16), dp(4));
        wrap.addView(et);
        Sheet.prompt(this, "书签名称", Shell.baseName(path), "显示名称", "保存",
                new Sheet.TextCallback() {
                    public void onText(String name) {
                        String raw = sp().getString("labels", "");
                        String line = name + "\t" + path;
                        raw = (raw == null || raw.length() == 0) ? line : raw + "\n" + line;
                        sp().edit().putString("labels", raw).apply();
                        toast("已添加书签 " + name);
                    }
                });
    }

    private void removeBookmark() {
        final ArrayList<String> names = new ArrayList<String>();
        String raw = sp().getString("labels", "");
        if (raw != null && raw.length() > 0) {
            String[] lines = raw.split("\n");
            for (int i = 0; i < lines.length; i++) {
                int tab = lines[i].indexOf('\t');
                if (tab > 0) names.add(lines[i].substring(0, tab));
            }
        }
        if (names.isEmpty()) {
            toast("还没有书签");
            return;
        }
        final String[] all = names.toArray(new String[0]);
        Runnable[] rr = new Runnable[all.length];
        for (int i = 0; i < all.length; i++) {
            final int idx = i;
            rr[i] = new Runnable() {
                public void run() {
                    String raw2 = sp().getString("labels", "");
                    String[] lines = raw2.split("\n");
                    StringBuilder sb = new StringBuilder();
                    for (int k = 0; k < lines.length; k++) {
                        if (lines[k].startsWith(all[idx] + "\t")) continue;
                        if (lines[k].trim().length() == 0) continue;
                        if (sb.length() > 0) sb.append("\n");
                        sb.append(lines[k]);
                    }
                    sp().edit().putString("labels", sb.toString()).apply();
                    toast("已删除");
                }
            };
        }
        Sheet.list(this, "删除哪个书签", null, all, -1, rr);
    }

    // ---------------- 菜单 ----------------

    private void showSort() {
        final String[] items = new String[]{"按名称", "按大小", "按时间", "按类型"};
        ArrayList<Sheet.Item> list = new ArrayList<Sheet.Item>();
        for (int i = 0; i < items.length; i++) {
            final int idx = i;
            list.add(new Sheet.Item("⇅", items[i]).check(sortMode == idx).run(new Runnable() {
                public void run() {
                    sortMode = idx;
                    sp().edit().putInt("sort", idx).apply();
                    refreshSortBtn();
                    reload(left);
                    reload(right);
                }
            }));
        }
        Sheet.show(this, "排序方式", "两栏共用", list);
    }

    private void mainMenu() {
        final ArrayList<String> items = new ArrayList<String>();
        items.add("快速跳转（活动栏）");
        items.add("排序方式：" + sortName());
        items.add("外观：" + Skin.modeName(this));
        if (active != null && active.archive != null) items.add("整个压缩包解压到另一栏");
        items.add("打开终端");
        items.add("系统分区挂载为读写");
        items.add("脚本运行权限：" + permName());
        items.add("清空压缩包缓存");
        items.add("重新检测 Root");
        items.add("关于");

        ArrayList<Sheet.Item> sheet = new ArrayList<Sheet.Item>();
        for (int i = 0; i < items.size(); i++) {
            final String label = items.get(i);
            String[] sp2 = label.split("：", 2);
            Sheet.Item si = new Sheet.Item(menuIcon(label), sp2[0]);
            if (sp2.length > 1) si.note(sp2[1]);
            si.run(new Runnable() {
                public void run() { mainMenuPick(label); }
            });
            sheet.add(si);
        }
        Sheet.show(this, null, null, sheet);
    }

    /** 外观：跟随系统 / 浅色 / 深色。选了就重建界面，玻璃按新底色重采。 */
    private void showAppearance() {
        final int cur = Skin.mode(this);
        String[] names = {"跟随系统", "浅色", "深色"};
        String[] notes = {"跟着手机日夜模式自动切", "始终乳白玻璃", "始终暗色玻璃"};
        ArrayList<Sheet.Item> list = new ArrayList<Sheet.Item>();
        for (int i = 0; i < names.length; i++) {
            final int m = i;
            Sheet.Item it = new Sheet.Item(i == 0 ? "🌗" : (i == 1 ? "☀️" : "🌙"), names[i]);
            it.note(notes[i]);
            it.check(cur == i);
            it.run(new Runnable() {
                public void run() { pickSkin(m); }
            });
            list.add(it);
        }
        Sheet.show(this, "外观", "文件盒与管理器同色系，强调色跟着管理器走", list);
    }

    private void pickSkin(int m) {
        if (Skin.mode(this) == m) return;
        Skin.setMode(this, m);
        recreate();
    }

    @Override
    public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        // 清单里声明了 uiMode，系统不会自己重建：只有日夜模式真的翻了才重建，
        // 转屏/改字号这些都只是普通配置变化，重建会把滚动位置和选择一起丢掉。
        boolean night = (c.uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        if (Skin.mode(this) == Skin.FOLLOW && night != nightNow) {
            nightNow = night;
            recreate();
        }
    }

    private void mainMenuPick(String label) {
        if (label.startsWith("快速跳转")) {
            quickJump();
        } else if (label.startsWith("排序方式")) {
            showSort();
        } else if (label.startsWith("外观")) {
            showAppearance();
        } else if (label.startsWith("整个压缩包")) {
            extractWhole();
        } else if (label.startsWith("排序：")) {
            showSort();
        } else if (label.equals("打开终端")) {
            startActivity(new Intent(MainActivity.this, TerminalActivity.class));
        } else if (label.equals("系统分区挂载为读写")) {
            toast(Shell.remountRw().replace("\n", "  "));
        } else if (label.startsWith("脚本运行权限")) {
            choosePerm();
        } else if (label.equals("清空压缩包缓存")) {
            showCacheInfo();
        } else if (label.equals("重新检测 Root")) {
            Shell.resetRoot();
            toast("正在重新申请 Root…");
            new Thread(new Runnable() {
                public void run() {
                    final boolean r = Shell.hasRoot();
                    ui.post(new Runnable() {
                        public void run() {
                            toast(r ? "已获得 Root" : "未获得 Root");
                            reload(left);
                            reload(right);
                        }
                    });
                }
            }).start();
        } else if (label.equals("关于")) {
            about();
        }
    }

    /** 每个菜单项前面的小标记，按用途给，不再是一排文字。 */
    private static String menuIcon(String label) {
        if (label.startsWith("快速跳转")) return "🧭";
        if (label.startsWith("排序")) return "⇅";
        if (label.startsWith("整个压缩包")) return "⤵";
        if (label.equals("打开终端")) return "▶";
        if (label.startsWith("系统分区")) return "🔓";
        if (label.startsWith("脚本运行权限")) return "🔐";
        if (label.equals("清空压缩包缓存")) return "🧹";
        if (label.startsWith("重新检测")) return "⟳";
        if (label.equals("关于")) return "ⓘ";
        if (label.equals("安装（系统安装器）")) return "📲";
        if (label.equals("用其他方式打开")) return "⇱";
        if (label.equals("文本编辑") || label.equals("编辑脚本")) return "✏";
        if (label.equals("权限（chmod）")) return "🔐";
        if (label.equals("属性")) return "ⓘ";
        if (label.equals("寄存到寄存站")) return "📦";
        if (label.equals("分享")) return "⇪";
        if (label.equals("复制路径")) return "⧉";
        if (label.equals("重命名为")) return "✎";
        if (label.equals("删除")) return "🗑";
        if (label.equals("预览内容")) return "👁";
        if (label.startsWith("解压")) return "⤵";
        if (label.startsWith("以脚本运行")) return "▶";
        if (label.startsWith("用这一栏打开压缩包")) return "📦";
        return "·";
    }
    private void about() {
        ArrayList<Sheet.Item> list = new ArrayList<Sheet.Item>();
        String v = "";
        try {
            v = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Throwable t) { }
        list.add(new Sheet.Item("📦", "文件盒 " + v));
        list.add(new Sheet.Item("⇄", "双栏浏览 · Root 访问 · 压缩包内多级浏览"));
        list.add(new Sheet.Item("⌨", "内置终端 · 文本编辑 · 书签"));
        list.add(new Sheet.Item("👁", "外部「定位所在位置」与「用其他方式打开」"));
        Sheet.show(this, "关于", null, list);
    }

    private void extractWhole() {
        final String archive = active.archive;
        final String dest = other(active).path;
        showProgress("正在解压整个压缩包…");
        new Thread(new Runnable() {
            public void run() {
                final int ok = ArchiveUtil.extractAll(MainActivity.this, archive, dest);
                ui.post(new Runnable() {
                    public void run() {
                        hideProgress();
                        toast("已解压 " + ok + " 个文件到 " + dest);
                        reload(left);
                        reload(right);
                    }
                });
            }
        }).start();
    }

    private String permName() {
        int m = sp().getInt("scriptperm", 0);
        if (m == 1) return "777（不推荐）";
        if (m == 2) return "不改动";
        return "755（推荐）";
    }

    private void choosePerm() {
        final int cur = sp().getInt("scriptperm", 0);
        final int cur0 = sp().getInt("scriptperm", 0);
        String[] pn = {"755（推荐）", "777（不推荐）", "不改动"};
        String[] pd = {"属主可读写执行，别人只能读+执行",
                "所有人都能改这个脚本，root 脚本尤其危险",
                "保留文件原来的权限，直接 sh 跑"};
        ArrayList<Sheet.Item> pl = new ArrayList<Sheet.Item>();
        for (int i = 0; i < pn.length; i++) {
            final int idx = i;
            pl.add(new Sheet.Item("🔐", pn[i]).note(pd[i]).check(cur0 == idx).run(new Runnable() {
                public void run() {
                    sp().edit().putInt("scriptperm", idx).apply();
                    String[] names2 = {"755", "777", "不改动"};
                    toast("已设为 " + names2[idx]);
                }
            }));
        }
        Sheet.show(this, "脚本运行前的权限", "运行 .sh 前自动设置", pl);
    }

    private void showCacheInfo() {
        long bytes = ArchiveUtil.cacheBytes(getCacheDir());
        Sheet.message(this, "压缩包缓存",
                "位置：" + getCacheDir().getAbsolutePath()
                        + "\n占用：" + FileItem.sizeText(bytes)
                        + "\n\n这是应用私有目录，普通应用读不到；有 root 的检测工具能看到。"
                        + "\n离开应用（不在压缩包内时）会自动清空。",
                new String[]{"立即清空", "关闭"}, new Runnable[]{
                        new Runnable() { public void run() { cleanArchiveCache(false); } },
                        null});
    }

    private void quickJump() {
        final String[] names = new String[]{"根目录 /", "内部存储 /sdcard", "/data", "/data/adb", "/data/local/tmp", "/system/etc", "/system/app", "应用私有目录", "寄存站"};
        final String[] paths = new String[]{"/", "/sdcard", "/data", "/data/adb", "/data/local/tmp", "/system/etc", "/system/app", getFilesDir().getParent(), stashPath()};
        Runnable[] jr = new Runnable[names.length];
        for (int i = 0; i < names.length; i++) {
            final int idx = i;
            jr[i] = new Runnable() {
                public void run() { openIn(active, paths[idx]); }
            };
        }
        Sheet.list(this, "快速跳转", "跳到活动栏", names, -1, jr);
    }

    private void askAllFiles() {
        if (Build.VERSION.SDK_INT < 30) return;
        // 已经有「所有文件访问权限」就直接放行，不再弹任何框
        if (hasAllFiles()) return;
        // 以前问过一次（忽略或去授权都算），之后不再重复打扰
        if (sp().getBoolean("permAsked", false)) return;
        // 已 Root 时不需要「所有文件访问权限」，后台确认后再决定要不要弹窗，
        // 避免内置到管理器里每次打开都跳一次授权框。
        new Thread(new Runnable() {
            public void run() {
                if (Shell.hasRoot()) {
                    markPermAsked();
                    return;
                }
                ui.post(new Runnable() {
                    public void run() {
                        if (hasAllFiles()) return;
                        askAllFilesPrompt();
                    }
                });
            }
        }).start();
    }

    /** 是否已经拿到内部存储的完整访问能力（含 Root 场景下无需授权的情况）。 */
    private boolean hasAllFiles() {
        try {
            if (Build.VERSION.SDK_INT < 30) return true;
            return android.os.Environment.isExternalStorageManager();
        } catch (Throwable t) {
            return false;
        }
    }

    private void markPermAsked() {
        try {
            sp().edit().putBoolean("permAsked", true).apply();
        } catch (Throwable t) {
            // ignore
        }
    }

    private void askAllFilesPrompt() {
        try {
            if (hasAllFiles()) return;
            markPermAsked();
            Sheet.message(this, "授权文件访问",
                "非 Root 场景需要「所有文件访问权限」才能读写内部存储。已 Root 可忽略，此提示只出现一次。",
                new String[]{"忽略", "去授权"}, new Runnable[]{null, new Runnable() {
                    public void run() {
                        try {
                            Intent i = new Intent(android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION);
                            i.setData(android.net.Uri.parse("package:" + getPackageName()));
                            startActivity(i);
                        } catch (Throwable t) {
                            toast("请到系统设置手动授予");
                        }
                    }
                }});
        } catch (Throwable t) {
            // ignore
        }
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (left != null && right != null && left.archive == null && right.archive == null) {
            cleanArchiveCache(true);
        }
    }

    /** quiet=true 时不弹提示，只静默清理。 */
    private void cleanArchiveCache(final boolean quiet) {
        new Thread(new Runnable() {
            public void run() {
                final int n = ArchiveUtil.clearCache(getCacheDir());
                if (!quiet) {
                    ui.post(new Runnable() {
                        public void run() { toast(n > 0 ? "已清理 " + n + " 个缓存条目" : "缓存已经是干净的"); }
                    });
                }
            }
        }).start();
    }

    @Override
    protected void onPause() {
        sp().edit().putString("left", left.path).putString("right", right.path)
                .putInt("sort", sortMode).apply();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        if (panesView != null && panesView == Sheet.glassSource) Sheet.glassSource = null;
        super.onDestroy();
    }

    private boolean firstResume = true;

    @Override
    protected void onResume() {
        super.onResume();
        if (firstResume) {
            firstResume = false;
            return;
        }
        if (left != null && left.archive == null) reload(left);
        if (right != null && right.archive == null) reload(right);
        if (shot != null) shot.reset();
        if (panesView != null) panesView.invalidate();
        // 解锁后第一帧常常还没排好版，多推几帧，玻璃不用等下次交互才恢复
        kickGlass();
    }

    /**
     * 返回：先退多选，再退出压缩包，再回上一层目录；已经在根目录才返回 false 交给系统。
     * 返回键、返回手势、预测性返回三个入口都走这里。
     */
    private boolean handleBack() {
        Pane a = active;
        if (a == null) return false;
        if (a.ad != null && a.ad.selecting) {
            exitSelect(a);
            return true;
        }
        if (a.archive != null) {
            up(a);
            return true;
        }
        if (a.path != null && !"/".equals(a.path)) {
            openIn(a, Shell.parent(a.path));
            return true;
        }
        return false;
    }

    private void backOrFinish() {
        if (!handleBack()) finish();
    }

    @Override
    public void onBackPressed() {
        backOrFinish();
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            if (handleBack()) return true;
            finish();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    /** 批量 chmod，后台跑完提示并刷新。 */
    private void applyPerm(final ArrayList<String> paths, final String mode) {
        new Thread(new Runnable() {
            public void run() {
                int ok = 0;
                for (int i = 0; i < paths.size(); i++) {
                    Shell.Res r = Shell.exec("chmod " + mode + " " + Shell.q(paths.get(i)));
                    if (r != null && r.code == 0) ok++;
                }
                final int n = ok;
                ui.post(new Runnable() {
                    public void run() {
                        toast("已设为 " + mode + "：" + n + " 项");
                        reload(active);
                    }
                });
            }
        }).start();
    }

    /** 打包当前栏选中的文件，得到 dest 后刷新。 */
    private void compressTo(final ArrayList<String> paths, final Pane p, String name) {
        if (!name.toLowerCase().endsWith(".zip")) name = name + ".zip";
        final String dest = Shell.uniqueTarget(p.path, name);
        showProgress("正在压缩…");
        new Thread(new Runnable() {
            public void run() {
                final int ok = ArchiveUtil.compress(MainActivity.this, paths, dest);
                final int skipped = ArchiveUtil.lastSkipped;
                ui.post(new Runnable() {
                    public void run() {
                        hideProgress();
                        if (ok > 0) {
                            toast("已打包 " + ok + " 个文件 → " + Shell.baseName(dest)
                                    + (skipped > 0 ? "（跳过 " + skipped + " 个读不了的）" : ""));
                        } else {
                            toast(zipErr(ok, dest));
                        }
                        exitSelect(p);
                        reload(p);
                    }
                });
            }
        }).start();
    }
}
