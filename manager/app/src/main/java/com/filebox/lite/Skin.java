package com.filebox.lite;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;

/**
 * 文件盒的皮肤（深浅两套）+ 外观偏好。
 *
 * 深色沿用老的玻璃配色，浅色照管理器那套 Material3 乳白：底是极浅的冷灰，
 * 卡片纯白，字近黑，强调色跟着管理器走（宿主用 Compose 卡片的 MaterialTheme.primary
 * 通过 Intent 带过来，取不到就退回文件盒自己的蓝）。
 *
 * 所有颜色都在 Activity 创建时算一次写进字段里，切换外观直接 recreate()，
 * 不做局部刷新 —— 玻璃、镜像、模糊都是按旧底色采的，局部刷新只会花。
 */
public final class Skin {

    public static final int FOLLOW = 0;   // 跟随系统
    public static final int LIGHT = 1;    // 强制浅色
    public static final int DARK = 2;     // 强制深色

    public static final String EXTRA_ACCENT = "filebox.accent";
    public static final String EXTRA_ACCENT_LIGHT = "filebox.accent_light";

    private static final String PREF = "filebox";
    private static final String KEY_MODE = "skin_mode";

    private static boolean light = false;
    private static int accent = 0xFF4C8DFF;

    private Skin() { }

    // ---------------- 偏好 ----------------

    public static int mode(Context c) {
        return c.getSharedPreferences(PREF, 0).getInt(KEY_MODE, FOLLOW);
    }

    public static void setMode(Context c, int m) {
        c.getSharedPreferences(PREF, 0).edit().putInt(KEY_MODE, m).apply();
    }

    public static String modeName(Context c) {
        int m = mode(c);
        return m == LIGHT ? "浅色" : (m == DARK ? "深色" : "跟随系统");
    }

    /** 每个 Activity 起来时调一次；Intent 里带了宿主的强调色就顺手接住。 */
    public static void init(Context c, Intent in) {
        int m = mode(c);
        boolean sysDark = (c.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        light = m == LIGHT || (m == FOLLOW && !sysDark);

        int a = 0;
        if (in != null) {
            a = in.getIntExtra(light ? EXTRA_ACCENT_LIGHT : EXTRA_ACCENT, 0);
            if (a == 0) a = in.getIntExtra(EXTRA_ACCENT, 0);
        }
        accent = a != 0 ? a : (light ? 0xFF2F6BE2 : 0xFF4C8DFF);
        if (light) accent = deepen(accent);
    }

    public static boolean light() { return light; }

    /** 宿主给的强调色是浅色主题下的 40 号色，亮底上当文字偏淡，压一档。 */
    private static int deepen(int c) {
        int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
        r = r * 84 / 100;
        g = g * 84 / 100;
        b = b * 84 / 100;
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    // ---------------- 结构色 ----------------

    /** 整屏底色 */
    public static int bg() { return light ? 0xFFF3F4F7 : 0xFF0E0F12; }

    /** 工具栏/普通条底 */
    public static int bar() { return light ? 0xFFFFFFFF : 0xFF171920; }

    /** 正文 */
    public static int text() { return light ? 0xFF16171B : 0xFFEDEDF0; }

    /** 列表主标题 */
    public static int textRow() { return light ? 0xFF1B1D22 : 0xFFF2F3F6; }

    /** 次要文字 */
    public static int mute() { return light ? 0xFF6B6F79 : 0xFF8A8E98; }

    /** 更淡的注脚 */
    public static int faint() { return light ? 0xFF9AA0AB : 0xFF6C727E; }

    /** 强调色 */
    public static int accent() { return accent; }

    /** 强调色带透明度 */
    public static int accentA(int a) {
        return (accent & 0x00FFFFFF) | (a << 24);
    }

    /** 选中行底 */
    public static int selBg() { return light ? accentA(0x1F) : 0xFF22344F; }

    /** 两栏之间的竖线 */
    public static int paneDivider() { return light ? 0xFFE2E5EB : 0xFF1B202A; }

    /** 叠在底色上的线/雾：深色是白雾，浅色是黑雾 */
    public static int ink(int a) {
        return light ? ((a << 24)) : ((a << 24) | 0x00FFFFFF);
    }

    // ---------------- 弹窗卡片 ----------------

    public static int cardTop() { return light ? 0xF7FFFFFF : 0xB81C202A; }
    public static int cardBot() { return light ? 0xF2F6F7FA : 0xAE15181E; }
    public static int cardTopTranslucent() { return light ? 0xE6FFFFFF : 0x8E1C202A; }
    public static int cardBotTranslucent() { return light ? 0xE2F6F7FA : 0x8615181E; }

    /** 输入框/内嵌小块底 */
    public static int fieldBg() { return light ? 0xFFF1F2F6 : 0xFF20242E; }

    /** 弹窗里的危险色 */
    public static int danger() { return light ? 0xFFD93B3B : 0xFFFF7B7B; }

    /** 弹窗里的强调文字 */
    public static int sheetAccent() { return light ? accent : 0xFF6EA8FF; }

    // ---------------- 玻璃栏 ----------------

    /** 顶部通栏：乳面（上/下） */
    public static int topDockTop() { return light ? 0xE8F7F8FB : 0x66262E3A; }
    public static int topDockBot() { return light ? 0xE0FFFFFF : 0x661B212B; }

    /** 底部胶囊 */
    public static int dockTop() { return light ? 0xE8FFFFFF : 0x2E46536B; }
    public static int dockBot() { return light ? 0xD8F4F6FA : 0x24323D4F; }

    // ---------------- 编辑器 / 终端 ----------------

    public static int editorBg() { return light ? 0xFFFFFFFF : 0xFF0E0F12; }
    public static int editorGutter() { return light ? 0xFFF2F3F6 : 0xFF22262F; }
    public static int termBg() { return light ? 0xFFF8F9FB : 0xFF0B0C0F; }
    public static int termText() { return light ? 0xFF1B1D22 : 0xFFD8DCE4; }
    public static int okColor() { return light ? 0xFF1E9E5A : 0xFF5BD08A; }
    public static int errColor() { return light ? 0xFFC62828 : 0xFFFF7A7A; }
}
