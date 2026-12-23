package com.filebox.lite;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

public class EditorActivity extends Activity {

    private int BG, BAR, TXT, MUTE;
    private static final int MAX = 4 * 1024 * 1024;

    private String path;
    private String presetText;
    private boolean readonly = false;
    private EditText editor;
    private TextView info;
    private TextView saveBtn;
    private boolean dirty = false;
    private boolean loading = false;
    private int fontSize = 13;

    private final Handler ui = new Handler(Looper.getMainLooper());

    /** 宽度永远跟随父容器、绝不横向滚动的输入框：长行必须折行，不能跑出屏幕。 */
    static class WrapEditText extends EditText {
        WrapEditText(android.content.Context c) {
            super(c);
            setHorizontallyScrolling(false);
        }

        protected void onMeasure(int wSpec, int hSpec) {
            int w = MeasureSpec.getSize(wSpec);
            if (w <= 0) {
                super.onMeasure(wSpec, hSpec);
                return;
            }
            super.onMeasure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), hSpec);
        }
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Skin.init(this, getIntent());
        BG = Skin.editorBg();
        BAR = Skin.bar();
        TXT = Skin.text();
        MUTE = Skin.mute();
        path = getIntent().getStringExtra("path");
        presetText = getIntent().getStringExtra("text");
        readonly = getIntent().getBooleanExtra("readonly", false);
        applyBars();
        buildUi();
        // 宿主的预测性返回已开启，必须显式接住，否则「有未保存修改」的确认会被跳过
        BackBridge.bind(this, new Runnable() {
            public void run() { confirmExit(); }
        });
        if (presetText != null) {
            loading = true;
            editor.setText(presetText);
            editor.setSelection(0);
            loading = false;
            dirty = false;
            updateInfo();
            return;
        }
        if (path == null || path.length() == 0) {
            toast("路径为空");
            finish();
            return;
        }
        load();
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
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(BAR);
        bar.setPadding(dp(10), dp(8), dp(6), dp(8));

        String titleStr = getIntent().getStringExtra("title");
        if (titleStr == null) titleStr = readonly ? "预览" : "编辑";
        final TextView title = new TextView(this);
        title.setText(titleStr);
        title.setTextColor(TXT);
        title.setTextSize(13);
        title.setTypeface(null, Typeface.BOLD);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        bar.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (!readonly) {
            saveBtn = btn("保存", new View.OnClickListener() {
                public void onClick(View v) { save(); }
            });
            bar.addView(saveBtn);
            bar.addView(btn("重载", new View.OnClickListener() {
                public void onClick(View v) { load(); }
            }));
        }
        bar.addView(btn("A+", new View.OnClickListener() {
            public void onClick(View v) { fontSize += 2; applyFont(); }
        }));
        bar.addView(btn("A-", new View.OnClickListener() {
            public void onClick(View v) { fontSize -= 2; if (fontSize < 9) fontSize = 9; applyFont(); }
        }));
        bar.addView(btn("复制", new View.OnClickListener() {
            public void onClick(View v) { copyAll(); }
        }));
        bar.addView(btn("退出", new View.OnClickListener() {
            public void onClick(View v) { confirmExit(); }
        }));
        root.addView(bar);

        info = new TextView(this);
        info.setTextColor(MUTE);
        info.setTextSize(10);
        info.setBackgroundColor(BAR);
        info.setPadding(dp(10), 0, dp(10), dp(6));
        info.setSingleLine(true);
        root.addView(info);

        editor = new WrapEditText(this);
        editor.setBackgroundColor(BG);
        editor.setTextColor(TXT);
        editor.setTextSize(fontSize);
        editor.setTypeface(Typeface.MONOSPACE);
        editor.setGravity(Gravity.TOP | Gravity.START);
        editor.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        // 换行必须放在 setInputType 之后：setInputType 内部会按 MULTI_LINE 重设单行/横滚状态，
        // 先设会被它覆盖掉，长行就跑到屏幕外看不见了。
        editor.setSingleLine(false);
        editor.setMaxLines(Integer.MAX_VALUE);
        editor.setHorizontallyScrolling(false);
        editor.setEllipsize(null);
        if (android.os.Build.VERSION.SDK_INT >= 23) {
            editor.setBreakStrategy(android.text.Layout.BREAK_STRATEGY_SIMPLE);
            editor.setHyphenationFrequency(android.text.Layout.HYPHENATION_FREQUENCY_NONE);
        }
        editor.setPadding(dp(10), dp(10), dp(10), dp(10));
        if (readonly) {
            editor.setFocusable(false);
            editor.setTextIsSelectable(true);
            // 选择模式会重建 Editor，可能把横滚重新打开，这里再压一次
            editor.setHorizontallyScrolling(false);
            editor.setSingleLine(false);
        }
        editor.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { }
            public void afterTextChanged(Editable s) {
                if (!loading && !readonly) {
                    dirty = true;
                    updateInfo();
                }
            }
        });
        root.addView(editor, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        // 布局完成后再说一次，防止别处把横滚又打开
        editor.post(new Runnable() {
            public void run() {
                editor.setHorizontallyScrolling(false);
                editor.setSingleLine(false);
                editor.requestLayout();
            }
        });

        setContentView(root);
    }

    private TextView btn(String t, View.OnClickListener l) {
        TextView tv = new TextView(this);
        tv.setText(t);
        tv.setTextColor(TXT);
        tv.setTextSize(12);
        tv.setPadding(dp(9), dp(5), dp(9), dp(5));
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setColor(Skin.editorGutter());
        g.setCornerRadius(dp(13));
        tv.setBackground(g);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(5);
        tv.setLayoutParams(lp);
        tv.setOnClickListener(l);
        return tv;
    }

    private void applyFont() {
        editor.setTextSize(fontSize);
    }

    private void updateInfo() {
        String text = editor.getText().toString();
        int lines = text.length() == 0 ? 1 : text.split("\n", -1).length;
        String head = readonly ? "  只读预览  " : (dirty ? "● 未保存  " : "  已保存  ");
        info.setText(head + lines + " 行 · " + text.getBytes().length + " 字节 · "
                + (path == null ? "" : path));
    }

    private void load() {
        loading = true;
        info.setText("读取中… " + path);
        new Thread(new Runnable() {
            public void run() {
                final String content = Shell.readText(path, MAX);
                ui.post(new Runnable() {
                    public void run() {
                        loading = false;
                        if (content == null) {
                            editor.setText("");
                            info.setText("无法读取（可能仅 root 可读或无权限）");
                            return;
                        }
                        editor.setText(content);
                        editor.setSelection(0);
                        dirty = false;
                        updateInfo();
                    }
                });
            }
        }).start();
    }

    private void save() {
        if (path == null) return;
        final String content = editor.getText().toString();
        new Thread(new Runnable() {
            public void run() {
                final boolean ok = Shell.writeText(getCacheDir(), path, content);
                ui.post(new Runnable() {
                    public void run() {
                        if (ok) {
                            dirty = false;
                            updateInfo();
                            toast("已保存");
                        } else {
                            toast("保存失败：权限不足或分区只读");
                        }
                    }
                });
            }
        }).start();
    }

    private void copyAll() {
        android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        cm.setPrimaryClip(android.content.ClipData.newPlainText("text", editor.getText().toString()));
        toast("已复制全文");
    }

    private void confirmExit() {
        if (!dirty) {
            finish();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("有未保存的修改")
                .setPositiveButton("保存并退出", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        save();
                        finish();
                    }
                })
                .setNeutralButton("放弃修改", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) { finish(); }
                })
                .setNegativeButton("继续编辑", null)
                .show();
    }

    @Override
    public void onBackPressed() {
        confirmExit();
    }

    @Override
    public boolean onKeyDown(int keyCode, android.view.KeyEvent event) {
        if (keyCode == android.view.KeyEvent.KEYCODE_BACK) {
            confirmExit();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }
}
