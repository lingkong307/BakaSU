package com.filebox.lite;

import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;

/** 把脚本输出的 ANSI 颜色转成真正的颜色，其余控制序列直接丢掉。 */
public final class Ansi {

    public static class State {
        public int fg = -1;
        public boolean bold = false;
    }

    /** 浅色终端要的是一组压深的色，不然亮黄亮青在白底上等于看不见。 */
    private static final int[] BASE_LIGHT = {
            0xFF5B6068,
            0xFFC62828,
            0xFF1E8449,
            0xFF9A6B00,
            0xFF1E5FD0,
            0xFF7B1FA2,
            0xFF00695C,
            0xFF2A2D34
    };

    private static final int[] BRIGHT_LIGHT = {
            0xFF6E737C, 0xFFE53935, 0xFF2E9E5B, 0xFFB07A00,
            0xFF2F6BE2, 0xFF8E24AA, 0xFF00897B, 0xFF16181C
    };

    private static final int[] BASE = {
            0xFF5A5F6A, // 30 黑，提亮成深灰才看得见
            0xFFFF6B6B, // 31 红
            0xFF5BD08A, // 32 绿
            0xFFF2C14E, // 33 黄
            0xFF6FA8FF, // 34 蓝
            0xFFC77DFF, // 35 洋红
            0xFF57D9D9, // 36 青
            0xFFD8DCE4  // 37 白
    };

    private static final int[] BRIGHT = {
            0xFF8A8F99, 0xFFFF8F8F, 0xFF7DEBA6, 0xFFFFD870,
            0xFF9CC2FF, 0xFFDBAAFF, 0xFF8AF0F0, 0xFFFFFFFF
    };

    private Ansi() {
    }

    /** 把 raw 追加到 out，按当前状态上色，同时更新 st。 */
    public static void render(SpannableStringBuilder out, String raw, State st, int baseColor) {
        if (raw == null || raw.length() == 0) return;
        StringBuilder buf = new StringBuilder();
        int i = 0;
        while (i < raw.length()) {
            char ch = raw.charAt(i);
            if (ch == 0x1B && i + 1 < raw.length()) {
                char n = raw.charAt(i + 1);
                if (n == '[') {
                    int j = i + 2;
                    while (j < raw.length() && raw.charAt(j) >= 0x20 && raw.charAt(j) <= 0x3F) j++;
                    if (j < raw.length()) {
                        char fin = raw.charAt(j);
                        if (fin == 'm') {
                            flush(out, buf, st, baseColor);
                            applySgr(raw.substring(i + 2, j), st);
                        }
                        i = j + 1;
                        continue;
                    }
                    i = raw.length();
                    continue;
                } else if (n == ']') {
                    int j = i + 2;
                    while (j < raw.length()) {
                        if (raw.charAt(j) == 0x07) {
                            j++;
                            break;
                        }
                        if (raw.charAt(j) == 0x1B && j + 1 < raw.length() && raw.charAt(j + 1) == '\\') {
                            j += 2;
                            break;
                        }
                        j++;
                    }
                    i = j;
                    continue;
                } else {
                    i += 2;
                    continue;
                }
            }
            if (ch == '\r') {
                // 进度条靠回车覆盖同一行，这里换行处理，至少不会叠成一团
                if (i + 1 < raw.length() && raw.charAt(i + 1) == '\n') i++;
                buf.append('\n');
                i++;
                continue;
            }
            buf.append(ch);
            i++;
        }
        flush(out, buf, st, baseColor);
    }

    private static void flush(SpannableStringBuilder out, StringBuilder buf, State st, int baseColor) {
        if (buf.length() == 0) return;
        int start = out.length();
        out.append(buf.toString());
        int end = out.length();
        int color = st.fg == -1 ? baseColor : st.fg;
        out.setSpan(new ForegroundColorSpan(color), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        if (st.bold) {
            out.setSpan(new StyleSpan(Typeface.BOLD), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        buf.setLength(0);
    }

    private static void applySgr(String params, State st) {
        if (params.length() == 0) {
            st.fg = -1;
            st.bold = false;
            return;
        }
        String[] ps = params.split(";");
        for (int i = 0; i < ps.length; i++) {
            int v;
            try {
                v = Integer.parseInt(ps[i].trim().length() == 0 ? "0" : ps[i].trim());
            } catch (Throwable t) {
                continue;
            }
            if (v == 0) {
                st.fg = -1;
                st.bold = false;
            } else if (v == 1) {
                st.bold = true;
            } else if (v == 22) {
                st.bold = false;
            } else if (v == 39) {
                st.fg = -1;
            } else if (v >= 30 && v <= 37) {
                st.fg = (Skin.light() ? BASE_LIGHT : BASE)[v - 30];
            } else if (v >= 90 && v <= 97) {
                st.fg = (Skin.light() ? BRIGHT_LIGHT : BRIGHT)[v - 90];
            }
            // 背景色、下划线等忽略
        }
    }
}
