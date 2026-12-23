package com.filebox.lite;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.text.SpannableStringBuilder;
import android.text.style.ForegroundColorSpan;
import android.view.ActionMode;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/** 简易终端：常驻 su/sh，支持 cd 保持、脚本执行、实时输出。 */
public class TerminalActivity extends Activity implements TerminalShell.Listener {

    private int BG, BAR, TXT, MUTE, ACCENT, OKC, ERRC;

    private TerminalShell shell;
    private TextView outView;
    private ScrollView scroll;
    private EditText input;
    private TextView statusTv;
    private final SpannableStringBuilder log = new SpannableStringBuilder();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private int busyId = -1;
    private int lastId = 0;
    private boolean oneshot = false;
    private boolean gotOutput = false;
    private RunSession session;
    private final Ansi.State ansi = new Ansi.State();
    private boolean hintShown = false;
    private boolean swallowNewline = false;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Skin.init(this, getIntent());
        BG = Skin.termBg();
        BAR = Skin.bar();
        TXT = Skin.termText();
        MUTE = Skin.mute();
        ACCENT = Skin.accent();
        OKC = Skin.okColor();
        ERRC = Skin.errColor();
        // 有些 ROM 默认是全屏（键盘浮在内容上），这里强制让窗口跟着键盘缩小
        getWindow().setSoftInputMode(
                android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                        | android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_UNSPECIFIED);
        applyBars();
        buildUi();
        startShell(true);
        String cmd = getIntent().getStringExtra("cmd");
        String script = getIntent().getStringExtra("script");
        if (script != null && script.length() > 0) {
            final String q = Shell.q(script);
            ui.postDelayed(new Runnable() {
                public void run() { startSession(scriptCmdForPath(q)); }
            }, 1200);
        } else if (cmd != null && cmd.length() > 0) {
            if (looksInteractive(cmd)) startSession(scriptCmd(cmd));
            else run(cmd);
        }
    }

    /** 状态栏/导航栏跟着皮肤走，不然浅色页面上挂一排白图标，什么都看不见。 */
    private void applyBars() {
        Window w = getWindow();
        w.setStatusBarColor(BG);
        w.setNavigationBarColor(BG);
        int vis = w.getDecorView().getSystemUiVisibility();
        if (Skin.light()) {
            vis |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        } else {
            vis &= ~(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        }
        w.getDecorView().setSystemUiVisibility(vis);
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setFitsSystemWindows(true);

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.VERTICAL);
        bar.setBackgroundColor(BAR);

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(10), dp(7), dp(6), dp(2));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView t1 = new TextView(this);
        t1.setText("终端");
        t1.setTextColor(TXT);
        t1.setTextSize(15);
        t1.setTypeface(null, Typeface.BOLD);
        col.addView(t1);
        statusTv = new TextView(this);
        statusTv.setText("启动中…");
        statusTv.setTextColor(MUTE);
        statusTv.setTextSize(10);
        col.addView(statusTv);
        top.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        bar.addView(top);

        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout btns = new LinearLayout(this);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        btns.setPadding(dp(10), 0, dp(4), dp(6));
        btns.addView(btn("重启", new View.OnClickListener() {
            public void onClick(View v) { startShell(true); }
        }));
        btns.addView(btn("交互", new View.OnClickListener() {
            public void onClick(View v) { toggleSession(); }
        }));
        btns.addView(btn("自检", new View.OnClickListener() {
            public void onClick(View v) { selfCheck(); }
        }));
        btns.addView(btn("清屏", new View.OnClickListener() {
            public void onClick(View v) { log.clear(); render(); }
        }));
        btns.addView(btn("复制", new View.OnClickListener() {
            public void onClick(View v) { copyAll(); }
        }));
        btns.addView(btn("关闭", new View.OnClickListener() {
            public void onClick(View v) { finish(); }
        }));
        hs.addView(btns);
        bar.addView(hs);
        root.addView(bar);

        scroll = new ScrollView(this);
        outView = new TextView(this);
        outView.setTextColor(TXT);
        outView.setTextSize(11);
        outView.setTypeface(Typeface.MONOSPACE);
        outView.setTextIsSelectable(true);
        outView.setPadding(dp(10), dp(8), dp(10), dp(8));
        scroll.addView(outView, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout inputRow = new LinearLayout(this);
        inputRow.setOrientation(LinearLayout.HORIZONTAL);
        inputRow.setGravity(Gravity.CENTER_VERTICAL);
        inputRow.setBackgroundColor(BAR);
        inputRow.setPadding(dp(8), dp(8), dp(8), dp(8));

        TextView prompt = new TextView(this);
        prompt.setText("➜");
        prompt.setTextColor(ACCENT);
        prompt.setTextSize(14);
        inputRow.addView(prompt);

        input = new EditText(this);
        input.setHint("输入命令，如 ls -la /data/adb");
        input.setHintTextColor(MUTE);
        input.setTextColor(TXT);
        input.setTextSize(14);
        input.setTypeface(Typeface.MONOSPACE);
        // 多行输入 + 只显示一行：英文输入法的回车会变成 commitText("\n")，
        // 单行模式下 \n 会被悄悄换成空格（这正是“回车打出一个空格”的原因）。
        // 设成多行，\n 就能落进文本里，再由 TextWatcher 截下来当提交。
        input.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setSingleLine(false);
        input.setMaxLines(1);
        input.setHorizontallyScrolling(true);
        input.setImeOptions(EditorInfo.IME_ACTION_NONE);
        // 显式保证：能点进来、光标可见。个别 ROM 在多行+单行高度组合下会把光标记成不可见
        input.setFocusableInTouchMode(true);
        input.setCursorVisible(true);
        GradientDrawable ibg = new GradientDrawable();
        ibg.setColor(Skin.light() ? 0xFFE9EBF0 : 0xFF22262F);
        ibg.setCornerRadius(dp(9));
        input.setBackground(ibg);
        input.setPadding(dp(10), dp(11), dp(10), dp(11));
        input.setMinHeight(dp(46));
        inputRow.addView(input, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView execBtn = btn("执行", new View.OnClickListener() {
            public void onClick(View v) { submit(); }
        });
        execBtn.setTextSize(13);
        execBtn.setPadding(dp(16), dp(11), dp(16), dp(11));
        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        elp.leftMargin = dp(6);
        inputRow.addView(execBtn, elp);
        root.addView(inputRow);
        // 打开时自动跑一次痕迹自检，能直接看到有没有占 pts
        outView.postDelayed(new Runnable() {
            public void run() { selfCheck(); }
        }, 900);

        input.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            public boolean onEditorAction(TextView v, int actionId, KeyEvent e) {
                // 只认明确的动作键；actionId==0 时回车是靠插入 \n 进来的，交给下面的 TextWatcher
                if (actionId == EditorInfo.IME_ACTION_SEND || actionId == EditorInfo.IME_ACTION_DONE
                        || actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_SEARCH
                        || actionId == EditorInfo.IME_ACTION_NEXT) {
                    submit();
                    return true;
                }
                return false;
            }
        });
        // 所有“回车”最终都会以 \n 的形式落到文本里（中英文输入法、物理键盘都一样），
        // 在这里截住就统一了：删掉换行，把前面的内容当命令提交。
        input.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { }
            public void afterTextChanged(android.text.Editable e) {
                if (swallowNewline) return;
                int idx = -1;
                for (int i = 0; i < e.length(); i++) {
                    if (e.charAt(i) == '\n') { idx = i; break; }
                }
                if (idx < 0) return;
                swallowNewline = true;
                try { e.delete(idx, idx + 1); } finally { swallowNewline = false; }
                submit();
            }
        });

        // 输出区恢复长按选中/复制。之前为了防抢焦点把它设成不可聚焦，
        // 结果把 textIsSelectable 也一起废掉了，长按选不中文字。
        // 现在的做法：保留可选，单击（没选中任何文字）时把焦点还回输入框。
        outView.setOnTouchListener(new View.OnTouchListener() {
            private long downAt;

            public boolean onTouch(View v, MotionEvent e) {
                int a = e.getActionMasked();
                if (a == MotionEvent.ACTION_DOWN) {
                    downAt = System.currentTimeMillis();
                    // 已经有选中文字时，别让 ScrollView 把手势抢走，否则拖选择手柄会变成滚页面
                    if (outView.hasSelection()) scroll.requestDisallowInterceptTouchEvent(true);
                    return false;
                }
                if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                    scroll.requestDisallowInterceptTouchEvent(false);
                    boolean quick = System.currentTimeMillis() - downAt < 250;
                    boolean noSel = outView.getSelectionStart() == outView.getSelectionEnd();
                    if (quick && noSel && !input.hasFocus()) input.requestFocus();
                }
                return false;
            }
        });

        // 长按后的菜单加一个“复制全部”，日志长的时候不用先全选
        outView.setCustomSelectionActionModeCallback(new ActionMode.Callback() {
            public boolean onCreateActionMode(ActionMode m, android.view.Menu menu) {
                menu.add(0, 100, 0, "复制全部");
                return true;
            }

            public boolean onPrepareActionMode(ActionMode m, android.view.Menu menu) { return false; }
            public boolean onActionItemClicked(ActionMode m, android.view.MenuItem item) {
                if (item.getItemId() == 100) {
                    android.content.ClipboardManager cm =
                            (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("filebox", outView.getText().toString()));
                    m.finish();
                    return true;
                }
                return false;
            }

            public void onDestroyActionMode(ActionMode m) { }
        });

        // 键盘弹出/收起时窗口高度会变，跟着把最新输出滚到可见处，别被键盘盖住
        root.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            public void onLayoutChange(View v, int l, int t, int r, int b,
                                       int ol, int ot, int or2, int ob) {
                if ((b - t) != (ob - ot)) {
                    scroll.post(new Runnable() {
                        public void run() { scrollBottom(); }
                    });
                }
            }
        });

        setContentView(root);
    }

    private TextView btn(String s, View.OnClickListener l) {
        TextView tv = new TextView(this);
        tv.setText(s);
        tv.setTextColor(TXT);
        tv.setTextSize(11);
        tv.setPadding(dp(8), dp(5), dp(8), dp(5));
        GradientDrawable g = new GradientDrawable();
        g.setColor(Skin.light() ? 0xFFE9EBF0 : 0xFF22262F);
        g.setCornerRadius(dp(12));
        tv.setBackground(g);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(5);
        tv.setLayoutParams(lp);
        tv.setOnClickListener(l);
        return tv;
    }

    private void startShell(boolean reset) {
        oneshot = false;
        gotOutput = false;
        if (shell != null) shell.close();
        if (reset) {
            log.clear();
            render();
        }
        boolean root = Shell.hasRoot();
        ansi.fg = -1;
        ansi.bold = false;
        shell = new TerminalShell(root ? "su" : "sh");
        shell.setListener(this);
        boolean ok = shell.start();
        ui.removeCallbacks(probe);
        if (ok) {
            statusTv.setText((root ? "su (root)" : "sh (无root)") + " · 就绪");
            append("文件盒终端 · " + (root ? "已取得 root，可直接读写系统目录" : "未取得 root，只能普通权限") + "\n", MUTE);
            shell.send("echo");
            ui.postDelayed(probe, 2500);
        } else {
            statusTv.setText("启动失败");
            append("无法启动 " + (root ? "su" : "sh") + "，检查环境\n", ERRC);
        }
    }

    private final Runnable probe = new Runnable() {
        public void run() {
            if (gotOutput) return;
            if (oneshot) return;
            oneshot = true;
            if (shell != null) shell.close();
            statusTv.setText("单次命令模式（交互式 su 无响应）");
            append("交互式 su 没有回应，已切换为「单次命令模式」：每条命令独立执行，cd 不会保持\n", ERRC);
        }
    };

    private void submit() {
        try {
            String c = input.getText().toString().trim();
            if (c.length() == 0) {
                if (session != null && session.alive()) {
                    session.sendEmpty();
                    append("\n", MUTE);
                }
                return;
            }
            swallowNewline = true;
            try {
                input.getText().clear();   // 比 setText("") 轻，不会让输入法重连
            } finally {
                swallowNewline = false;
            }
            // 会话运行中：原样喂给程序，绝不插标记
            if (session != null && session.alive()) {
                if (session.send(c)) {
                    append(c + "\n", ACCENT);
                } else {
                    append("[输入发送失败，会话可能已结束]\n", ERRC);
                }
                return;
            }
            if (looksInteractive(c)) {
                startSession(scriptCmd(c));
                return;
            }
            run(c);
        } finally {
            // 回车后把焦点和键盘都留在输入框上，不用再点一次
            showKeyboard();
        }
    }

    /** 让输入框拿到焦点并保持键盘（输了就还能接着输，不用再点一次）。 */
    /**
     * 滚到底，但绝不抢焦点。
     * ScrollView.fullScroll(FOCUS_DOWN) 内部走的是 scrollAndFocus，会主动给子视图请求焦点，
     * 所以每刷一行输出、每次键盘把窗口顶高，都会把焦点从输入框抢走——表现就是光标消失、打不了字。
     */
    private void scrollBottom() {
        if (scroll == null || outView == null) return;
        scroll.post(new Runnable() {
            public void run() {
                int y = outView.getBottom() - scroll.getHeight();
                if (y < 0) y = 0;
                scroll.scrollTo(0, y);
            }
        });
    }

    private void showKeyboard() {
        if (input == null) return;
        if (!input.hasFocus()) input.requestFocus();
        input.setSelection(input.getText().length());
        final InputMethodManager im =
                (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (im == null) return;
        try {
            // 不调 restartInput：它会重建输入连接，在部分 ROM 上直接表现为“焦点丢了、打不了字”。
            // 键盘已经活着就什么都不做，只有真的收起来了才叫出来。
            if (!im.isActive(input)) im.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT);
        } catch (Throwable t) { }
    }

    /** 已知脚本路径时的包装（路径带空格也安全）。 */
    private String scriptCmdForPath(String quotedPath) {
        int mode = getSharedPreferences("filebox", MODE_PRIVATE).getInt("scriptperm", 0);
        if (mode == 2) return "sh " + quotedPath;
        String perm = mode == 1 ? "777" : "755";
        return "chmod " + perm + " " + quotedPath + " ; sh " + quotedPath;
    }

    /** 按设置给脚本调用加一层 chmod；只处理「sh 单个路径」这种简单调用，不往复杂命令里乱插。 */
    private String scriptCmd(String cmd) {
        int mode = getSharedPreferences("filebox", MODE_PRIVATE).getInt("scriptperm", 0);
        if (mode == 2) return cmd;
        String perm = mode == 1 ? "777" : "755";
        String t = cmd.trim();
        String[] p = t.split("\\s+");
        if (p.length != 2) return cmd;
        String head = p[0];
        if (!(head.equals("sh") || head.equals("bash") || head.equals("mksh") || head.equals("ash"))) return cmd;
        String arg = p[1];
        if (arg.contains(";") || arg.contains("|") || arg.contains("&") || arg.contains(">") || arg.contains("<")) return cmd;
        return "chmod " + perm + " " + Shell.q(arg) + " ; " + t;
    }

    /** 看着像要跑脚本/交互程序，就自动开交互会话，免得常驻 shell 的标记被脚本读走。 */
    private boolean looksInteractive(String c) {
        String t = c.trim().toLowerCase();
        if (t.length() == 0) return false;
        if (t.startsWith("sh ") || t.startsWith("bash ") || t.startsWith("./")) return true;
        if (t.startsWith("sh\t") || t.startsWith("bash\t")) return true;
        if (t.endsWith(".sh") || t.endsWith(".sh'") || t.endsWith(".sh\"")) return true;
        if (t.contains(" read ") || t.startsWith("read ") || t.contains("getopts")) return true;
        return false;
    }

    private void toggleSession() {
        if (session != null && session.alive()) {
            stopSession(true);
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("开一个交互会话")
                .setMessage("输入要跑的命令或脚本路径，之后敲的内容会原样交给它（适合带 1/2/3 菜单、要回车确认的脚本）。\n\n会话不占用 pts，退出后不留痕迹。")
                .setNegativeButton("取消", null)
                .setPositiveButton("用输入框里的命令", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        String c = input.getText().toString().trim();
                        if (c.length() == 0) {
                            toast("输入框是空的，先把命令写进去");
                            return;
                        }
                        startSession(scriptCmd(c));
                    }
                }).show();
    }

    private void startSession(final String cmd) {
        stopSession(false);
        final boolean root = Shell.hasRoot();
        append("▶ 交互会话：" + cmd + "\n", ACCENT);
        append("  下面输入的内容会原样交给程序（不插任何标记），程序结束才显示退出码\n", MUTE);
        ansi.fg = -1;
        ansi.bold = false;
        final RunSession s = new RunSession(cmd);
        session = s;
        s.setListener(new RunSession.Listener() {
            public void onOut(final String text) {
                ui.post(new Runnable() {
                    public void run() {
                        if (session != s) return;
                        appendRaw(text);
                    }
                });
            }

            public void onExit(final int code) {
                ui.post(new Runnable() {
                    public void run() {
                        append("\n[会话结束 · 退出码 " + code + "]\n", code == 0 ? OKC : ERRC);
                        if (session == s) session = null;
                        statusTv.setText("交互会话 · 已结束");
                    }
                });
            }
        });
        if (s.start(cmd, root)) {
            statusTv.setText("交互会话 · 运行中（输入即喂给程序）");
        } else {
            session = null;
            append("启动失败，检查命令或脚本是否存在\n", ERRC);
            statusTv.setText("启动失败");
        }
    }

    private void stopSession(boolean notify) {
        if (session == null) return;
        boolean wasAlive = session.alive();
        session.close();
        session = null;
        if (notify && wasAlive) append("\n[已结束交互会话]\n", MUTE);
        statusTv.setText("交互会话 · 已结束");
    }

    private void runQuiet(final String cmd) {
        if (oneshot) {
            new Thread(new Runnable() {
                public void run() {
                    final Shell.Res r = Shell.exec(cmd);
                    ui.post(new Runnable() {
                        public void run() {
                            if (r.out != null && r.out.length() > 0) append(r.out, TXT);
                        }
                    });
                }
            }).start();
            return;
        }
        if (shell == null || !shell.isRunning()) {
            append("终端未就绪，点顶部「重启」\n", ERRC);
            return;
        }
        if (busyId >= 0) return;
        busyId = shell.send(cmd);
        lastId = busyId;
        if (busyId < 0) busyId = -1;
    }

    private void run(final String cmd) {
        if (oneshot) {
            append("➜ " + cmd + "\n", ACCENT);
            new Thread(new Runnable() {
                public void run() {
                    final Shell.Res r = Shell.exec(cmd);
                    ui.post(new Runnable() {
                        public void run() {
                            if (r.out != null && r.out.length() > 0) append(r.out, TXT);
                            append("[退出码 " + r.code + "]\n", r.code == 0 ? OKC : ERRC);
                        }
                    });
                }
            }).start();
            return;
        }
        if (shell == null || !shell.isRunning()) {
            append("终端未就绪，点顶部「重启」\n", ERRC);
            return;
        }
        if (busyId >= 0) {
            toast("上一条命令还在跑，稍等");
            return;
        }
        append("➜ " + cmd + "\n", ACCENT);
        hintShown = false;
        busyId = shell.send(cmd);
        lastId = busyId;
        if (busyId < 0) {
            append("发送失败\n", ERRC);
            busyId = -1;
        }
    }

    @Override
    public void onText(String s) {
        if (s.length() > 0) gotOutput = true;
        appendRaw(s);
        if (busyId >= 0 && !hintShown && looksLikePrompt(s)) {
            hintShown = true;
            statusTv.setText("像是在等输入 → 点顶部「交互」用会话模式重跑");
        }
    }

    /** 输出末尾像不像在等人敲键盘。 */
    private boolean looksLikePrompt(String s) {
        if (s == null || s.length() == 0) return false;
        String t = s.replace("\u001b", "");
        if (t.contains("请输入") || t.contains("请选择") || t.contains("选择编号")
                || t.contains("选项") || t.contains("[Y/n]") || t.contains("[y/N]")
                || t.toLowerCase().contains("password") || t.toLowerCase().contains("press any key")
                || t.contains("(y/n)") || t.contains("(Y/n)")) return true;
        String tail = t.trim();
        return tail.endsWith("➜") || tail.endsWith(">") || tail.endsWith(":") || tail.endsWith("：");
    }

    @Override
    public void onDone(int id, int code) {
        gotOutput = true;
        if (id == lastId) {
            append("[退出码 " + code + "]\n", code == 0 ? OKC : ERRC);
        }
        if (id == busyId) busyId = -1;
    }

    @Override
    public void onDead() {
        statusTv.setText("shell 已结束");
        append("\n[shell 已退出，点「重启」重新进入]\n", ERRC);
        busyId = -1;
    }

    private void append(String s, int color) {
        ui.removeCallbacks(probe);
        if (s == null) return;
        if (log.length() > 200000) {
            log.delete(0, log.length() - 150000);
        }
        int start = log.length();
        log.append(s);
        log.setSpan(new ForegroundColorSpan(color), start, log.length(),
                android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        render();
    }

    private void appendRaw(String s) {
        if (s == null || s.length() == 0) return;
        ui.removeCallbacks(probe);
        if (log.length() > 200000) log.delete(0, log.length() - 150000);
        Ansi.render(log, s, ansi, TXT);
        render();
    }

    private void render() {
        outView.setText(log);
        scroll.post(new Runnable() {
            public void run() {
                scrollBottom();
            }
        });
    }

    private void copyAll() {
        ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        cm.setPrimaryClip(ClipData.newPlainText("terminal", log.toString()));
        toast("已复制全部输出");
    }

    private void selfCheck() {
        String cmd = "printf 'tty: '; tty 2>&1 | tr -d '\n'; printf ' | stdin 指向: ';"
                + " readlink /proc/$$/fd/0 | tr -d '\n'; printf ' | tty_nr: ';"
                + " awk '{print $7}' /proc/$$/stat | tr -d '\n'; printf ' | /dev/pts: ';"
                + " ls /dev/pts 2>/dev/null | tr '\n' ' '; echo";
        if (oneshot) {
            new Thread(new Runnable() {
                public void run() {
                    final Shell.Res r = Shell.exec(cmd);
                    ui.post(new Runnable() {
                        public void run() {
                            if (r.out != null && r.out.length() > 0) append(r.out, TXT);
                        }
                    });
                }
            }).start();
        } else {
            runQuiet(cmd);
        }
    }

    @Override
    protected void onDestroy() {
        ui.removeCallbacks(probe);
        if (session != null) session.close();
        if (shell != null) shell.close();
        super.onDestroy();
    }
}
