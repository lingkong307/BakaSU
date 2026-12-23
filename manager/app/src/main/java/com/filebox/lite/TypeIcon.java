package com.filebox.lite;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/**
 * 文件类型的线描图标：24×24 的逻辑网格画，缩放到多大都清楚。
 *
 * 之前整屏都是 emoji，颜色、粗细、大小全不统一，看着像系统拼贴。
 * 这里按类型给一套同风格、同线宽的图标，一眼能分清文件夹、图片、视频、压缩包。
 */
public class TypeIcon extends View {

    public static final int KIND_NONE = 0;
    public static final int KIND_FOLDER = 1;
    public static final int KIND_IMAGE = 2;
    public static final int KIND_VIDEO = 3;
    public static final int KIND_AUDIO = 4;
    public static final int KIND_ARCHIVE = 5;
    public static final int KIND_CODE = 6;
    public static final int KIND_DOC = 7;
    public static final int KIND_TEXT = 8;
    public static final int KIND_SHEET = 9;
    public static final int KIND_SLIDE = 10;
    public static final int KIND_PDF = 11;
    public static final int KIND_FONT = 12;
    public static final int KIND_DB = 13;
    public static final int KIND_DISC = 14;
    public static final int KIND_APK = 15;
    public static final int KIND_LINK = 16;

    /** 每类一个色，饱和度控制在同一条线上，跟底色不打架；浅色下压深一档。 */
    public static int color(int kind) {
        int c = colorRaw(kind);
        if (!Skin.light()) return c;
        int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
        r = r * 72 / 100; g = g * 72 / 100; b = b * 72 / 100;
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    private static int colorRaw(int kind) {
        switch (kind) {
            case KIND_FOLDER: return 0xFFFFC15C;
            case KIND_IMAGE: return 0xFF4FD1C5;
            case KIND_VIDEO: return 0xFFA78BFA;
            case KIND_AUDIO: return 0xFFF472B6;
            case KIND_ARCHIVE: return 0xFFFB923C;
            case KIND_CODE: return 0xFF4ADE80;
            case KIND_DOC: return 0xFF60A5FA;
            case KIND_TEXT: return 0xFF93B4D7;
            case KIND_SHEET: return 0xFF34D399;
            case KIND_SLIDE: return 0xFFFBBF24;
            case KIND_PDF: return 0xFFF87171;
            case KIND_FONT: return 0xFFC084FC;
            case KIND_DB: return 0xFF7DD3FC;
            case KIND_DISC: return 0xFF9CA3AF;
            case KIND_APK: return 0xFF3DDC84;
            case KIND_LINK: return 0xFF8AB4F8;
            default: return 0xFF94A3B8;
        }
    }

    private int kind = KIND_DOC;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF r = new RectF();

    public TypeIcon(Context c) {
        super(c);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
    }

    public void setKind(int k) {
        if (kind == k) return;
        kind = k;
        p.setColor(color(k));
        invalidate();
    }

    public int getKind() { return kind; }

    @Override
    protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        float s = Math.min(w, h) / 24f;
        float ox = (w - 24f * s) / 2f, oy = (h - 24f * s) / 2f;
        c.save();
        c.translate(ox, oy);
        c.scale(s, s);
        p.setStrokeWidth(1.7f);
        p.setColor(color(kind));
        path.reset();
        switch (kind) {
            case KIND_FOLDER: {
                // 带小舌头的文件夹
                path.moveTo(2.6f, 8.4f);
                path.lineTo(2.6f, 18.2f);
                path.quadTo(2.6f, 20f, 4.4f, 20f);
                path.lineTo(19.6f, 20f);
                path.quadTo(21.4f, 20f, 21.4f, 18.2f);
                path.lineTo(21.4f, 9.6f);
                path.quadTo(21.4f, 7.8f, 19.6f, 7.8f);
                path.lineTo(11.6f, 7.8f);
                path.lineTo(9.4f, 5.4f);
                path.lineTo(4.4f, 5.4f);
                path.quadTo(2.6f, 5.4f, 2.6f, 7.2f);
                path.close();
                c.drawPath(path, p);
                // 上半片提亮，暗示是打开的
                p.setStyle(Paint.Style.FILL);
                p.setAlpha(46);
                c.drawRoundRect(new RectF(2.6f, 7.8f, 21.4f, 20f), 2f, 2f, p);
                p.setStyle(Paint.Style.STROKE);
                p.setAlpha(255);
                break;
            }
            case KIND_IMAGE: {
                r.set(2.8f, 4.2f, 21.2f, 19.8f);
                c.drawRoundRect(r, 3f, 3f, p);
                c.drawCircle(8.4f, 9.4f, 1.7f, p);
                path.moveTo(3.6f, 17.4f);
                path.lineTo(9.2f, 12.4f);
                path.lineTo(13.4f, 16.2f);
                path.lineTo(16.6f, 13.4f);
                path.lineTo(20.4f, 17.4f);
                c.drawPath(path, p);
                break;
            }
            case KIND_VIDEO: {
                r.set(2.8f, 4.6f, 21.2f, 19.4f);
                c.drawRoundRect(r, 3.4f, 3.4f, p);
                path.reset();
                path.moveTo(10.2f, 9.2f);
                path.lineTo(15.6f, 12f);
                path.lineTo(10.2f, 14.8f);
                path.close();
                p.setStyle(Paint.Style.FILL);
                c.drawPath(path, p);
                p.setStyle(Paint.Style.STROKE);
                break;
            }
            case KIND_AUDIO: {
                path.moveTo(9.4f, 17.2f);
                path.lineTo(9.4f, 6.6f);
                path.lineTo(18f, 4.8f);
                path.lineTo(18f, 15.2f);
                c.drawPath(path, p);
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(7.2f, 17.6f, 2.3f, p);
                c.drawCircle(15.8f, 15.6f, 2.3f, p);
                p.setStyle(Paint.Style.STROKE);
                break;
            }
            case KIND_ARCHIVE: {
                r.set(3.4f, 9.2f, 20.6f, 20.2f);
                c.drawRoundRect(r, 2.4f, 2.4f, p);
                r.set(2.6f, 4.2f, 21.4f, 9.2f);
                c.drawRoundRect(r, 2.2f, 2.2f, p);
                c.drawLine(9.4f, 13.2f, 14.6f, 13.2f, p);
                break;
            }
            case KIND_CODE: {
                path.moveTo(8.6f, 7.4f);
                path.lineTo(3.6f, 12f);
                path.lineTo(8.6f, 16.6f);
                c.drawPath(path, p);
                path.reset();
                path.moveTo(15.4f, 7.4f);
                path.lineTo(20.4f, 12f);
                path.lineTo(15.4f, 16.6f);
                c.drawPath(path, p);
                c.drawLine(13.4f, 5.6f, 10.6f, 18.4f, p);
                break;
            }
            case KIND_SHEET: {
                r.set(3.2f, 4.2f, 20.8f, 19.8f);
                c.drawRoundRect(r, 2.8f, 2.8f, p);
                c.drawLine(3.2f, 9.2f, 20.8f, 9.2f, p);
                c.drawLine(3.2f, 14.4f, 20.8f, 14.4f, p);
                c.drawLine(9.6f, 9.2f, 9.6f, 19.8f, p);
                c.drawLine(15f, 9.2f, 15f, 19.8f, p);
                break;
            }
            case KIND_SLIDE: {
                r.set(2.8f, 4.4f, 21.2f, 16.8f);
                c.drawRoundRect(r, 2.8f, 2.8f, p);
                c.drawLine(12f, 16.8f, 12f, 20f, p);
                c.drawLine(8.4f, 20.2f, 15.6f, 20.2f, p);
                break;
            }
            case KIND_FONT: {
                path.moveTo(5.4f, 19.6f);
                path.lineTo(12f, 4.6f);
                path.lineTo(18.6f, 19.6f);
                c.drawPath(path, p);
                c.drawLine(8.4f, 14.2f, 15.6f, 14.2f, p);
                break;
            }
            case KIND_DB: {
                r.set(4.4f, 3.4f, 19.6f, 20.6f);
                c.drawRoundRect(r, 6.4f, 6.4f, p);
                c.drawLine(4.4f, 8.4f, 19.6f, 8.4f, p);
                c.drawLine(4.4f, 15.4f, 19.6f, 15.4f, p);
                break;
            }
            case KIND_DISC: {
                c.drawCircle(12f, 12f, 8.6f, p);
                c.drawCircle(12f, 12f, 2.2f, p);
                break;
            }
            case KIND_APK: {
                // 兜底：还没解析出真图标时的安卓小头
                c.drawCircle(12f, 13.4f, 6.6f, p);
                c.drawLine(9f, 5.4f, 7.4f, 3.4f, p);
                c.drawLine(15f, 5.4f, 16.6f, 3.4f, p);
                c.drawLine(6.4f, 7.4f, 17.6f, 7.4f, p);
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(9.6f, 12.4f, 0.95f, p);
                c.drawCircle(14.4f, 12.4f, 0.95f, p);
                p.setStyle(Paint.Style.STROKE);
                break;
            }
            case KIND_LINK: {
                r.set(3.2f, 8.4f, 13.2f, 15.6f);
                c.drawRoundRect(r, 3.6f, 3.6f, p);
                r.set(10.8f, 8.4f, 20.8f, 15.6f);
                c.drawRoundRect(r, 3.6f, 3.6f, p);
                break;
            }
            case KIND_PDF:
            case KIND_DOC:
            case KIND_TEXT:
            default: {
                // 带折角的纸
                path.moveTo(5.6f, 3.6f);
                path.lineTo(13.4f, 3.6f);
                path.lineTo(18.4f, 8.6f);
                path.lineTo(18.4f, 20.4f);
                path.lineTo(5.6f, 20.4f);
                path.close();
                c.drawPath(path, p);
                path.reset();
                path.moveTo(13.4f, 3.6f);
                path.lineTo(13.4f, 8.6f);
                path.lineTo(18.4f, 8.6f);
                c.drawPath(path, p);
                c.drawLine(8.2f, 12.6f, 15.4f, 12.6f, p);
                c.drawLine(8.2f, 16f, 13.4f, 16f, p);
                break;
            }
        }
        c.restore();
    }
}
