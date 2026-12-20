package com.filebox.lite;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/** 底栏用的线性图标：细描边、圆头，跟参考图那种单色线性图标一个路子。 */
public class NavIcon extends View {

    public static final int COPY = 0, MOVE = 1, TRASH = 2, MORE = 3, STASH = 4;

    private final int kind;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint f = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF rr = new RectF();
    private final float d;
    private int color = 0xFFEDEDF0;

    public NavIcon(Context c, int kind) {
        super(c);
        this.kind = kind;
        d = c.getResources().getDisplayMetrics().density;
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.85f * d);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setColor(color);
        f.setStyle(Paint.Style.FILL);
        f.setColor(color);
    }

    public void setColor(int c) {
        if (c == color) return;
        color = c;
        p.setColor(c);
        f.setColor(c);
        invalidate();
    }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        int s = Math.round(22 * d);
        setMeasuredDimension(resolveSize(s, wSpec), resolveSize(s, hSpec));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        final float s = Math.min(getWidth(), getHeight()) / 22f;   // 以 22×22 为设计尺寸
        canvas.save();
        canvas.scale(s, s);
        switch (kind) {
            case COPY: {
                // 后面那张纸
                rr.set(3.6f, 3.2f, 13.4f, 14.2f);
                canvas.drawRoundRect(rr, 2.4f, 2.4f, p);
                // 前面那张，压住一个角，读起来就是"叠一份"
                rr.set(8.0f, 7.4f, 18.4f, 19.0f);
                canvas.drawRoundRect(rr, 2.4f, 2.4f, p);
                break;
            }
            case MOVE: {
                // 箭头指向另一栏：一根横线 + 三根斜头，左端带一条竖档
                canvas.drawLine(4.2f, 11f, 16.6f, 11f, p);
                path.reset();
                path.moveTo(12.6f, 6.6f);
                path.lineTo(17.4f, 11f);
                path.lineTo(12.6f, 15.4f);
                canvas.drawPath(path, p);
                canvas.drawLine(4.2f, 6.4f, 4.2f, 15.6f, p);
                break;
            }
            case TRASH: {
                canvas.drawLine(4.6f, 6.4f, 17.4f, 6.4f, p);          // 盖
                canvas.drawLine(9.2f, 3.9f, 12.8f, 3.9f, p);          // 提手
                path.reset();
                path.moveTo(6.6f, 6.8f);
                path.lineTo(7.3f, 18.4f);
                path.lineTo(14.7f, 18.4f);
                path.lineTo(15.4f, 6.8f);
                canvas.drawPath(path, p);                              // 桶身
                canvas.drawLine(9.7f, 9.6f, 9.9f, 15.6f, p);
                canvas.drawLine(12.3f, 9.6f, 12.1f, 15.6f, p);
                break;
            }
            case STASH: {
                // 敞口箱 + 向下箭头：往箱子里放东西
                path.reset();
                path.moveTo(4.6f, 10.2f);
                path.lineTo(4.6f, 17.6f);
                path.lineTo(17.4f, 17.6f);
                path.lineTo(17.4f, 10.2f);
                canvas.drawPath(path, p);                              // 箱体
                canvas.drawLine(3.8f, 9.4f, 18.2f, 9.4f, p);           // 箱口
                canvas.drawLine(11f, 3.4f, 11f, 8.0f, p);              // 箭头杆
                path.reset();
                path.moveTo(8.4f, 5.8f);
                path.lineTo(11f, 8.4f);
                path.lineTo(13.6f, 5.8f);
                canvas.drawPath(path, p);                              // 箭头尖
                break;
            }
            default: {
                canvas.drawCircle(5.6f, 11f, 1.62f, f);
                canvas.drawCircle(11f, 11f, 1.62f, f);
                canvas.drawCircle(16.4f, 11f, 1.62f, f);
                break;
            }
        }
        canvas.restore();
    }
}