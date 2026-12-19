package com.filebox.lite;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.os.Build;

/**
 * 液体玻璃折射层。
 *
 * AGSL 着色器取自 BakaSU 的 ui/component/liquid/Lens.kt（GPL-3.0-or-later），
 * 其上游为 Kyant0/AndroidLiquidGlass（Apache-2.0）—— 圆角矩形 SDF + 边缘法线位移，
 * 也就是"玻璃边缘把背景往里挤"的那段折射。
 *
 * 与 Compose 版唯一的区别是 content 的来源：Compose 走 RenderNode 的 backdrop 采样，
 * 我们走"把列表画进一张位图再模糊"。数学完全一样。
 */
public class LiquidGlass {

    private static final String SHADER =
            "uniform shader content;\n" +
            "uniform float2 size;\n" +
            "uniform float2 offset;\n" +
            "uniform float4 cornerRadii;\n" +
            "uniform float refractionHeight;\n" +
            "uniform float refractionAmount;\n" +
            "uniform float depthEffect;\n" +
            "float radiusAt(float2 coord, float4 radii) {\n" +
            "    if (coord.x >= 0.0) {\n" +
            "        if (coord.y <= 0.0) return radii.y;\n" +
            "        else return radii.z;\n" +
            "    } else {\n" +
            "        if (coord.y <= 0.0) return radii.x;\n" +
            "        else return radii.w;\n" +
            "    }\n" +
            "}\n" +
            "float sdRoundedRect(float2 coord, float2 halfSize, float radius) {\n" +
            "    float2 cornerCoord = abs(coord) - (halfSize - float2(radius));\n" +
            "    float outside = length(max(cornerCoord, 0.0)) - radius;\n" +
            "    float inside = min(max(cornerCoord.x, cornerCoord.y), 0.0);\n" +
            "    return outside + inside;\n" +
            "}\n" +
            "float2 gradSdRoundedRect(float2 coord, float2 halfSize, float radius) {\n" +
            "    float2 cornerCoord = abs(coord) - (halfSize - float2(radius));\n" +
            "    if (cornerCoord.x >= 0.0 || cornerCoord.y >= 0.0) {\n" +
            "        return sign(coord) * normalize(max(cornerCoord, 0.0));\n" +
            "    } else {\n" +
            "        float gradX = step(cornerCoord.y, cornerCoord.x);\n" +
            "        return sign(coord) * float2(gradX, 1.0 - gradX);\n" +
            "    }\n" +
            "}\n" +
            "float circleMap(float x) { return 1.0 - sqrt(1.0 - x * x); }\n" +
            "half4 main(float2 coord) {\n" +
            "    float2 halfSize = size * 0.5;\n" +
            "    float2 centeredCoord = (coord + offset) - halfSize;\n" +
            "    float radius = radiusAt(coord, cornerRadii);\n" +
            "    float sd = sdRoundedRect(centeredCoord, halfSize, radius);\n" +
            "    if (refractionHeight <= 0.0) return content.eval(coord);\n" +
            "    if (-sd >= refractionHeight) return content.eval(coord);\n" +
            "    sd = min(sd, 0.0);\n" +
            "    float d = circleMap(1.0 - -sd / refractionHeight) * refractionAmount;\n" +
            "    float gradRadius = min(radius * 1.5, min(halfSize.x, halfSize.y));\n" +
            "    float2 grad = normalize(gradSdRoundedRect(centeredCoord, halfSize, gradRadius)\n" +
            "            + depthEffect * normalize(centeredCoord));\n" +
            "    float2 refractedCoord = coord + d * grad;\n" +
            "    return content.eval(refractedCoord);\n" +
            "}\n";

    private RuntimeShader rs;
    private Shader content;
    private Bitmap bound;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Matrix m = new Matrix();
    private final float[] radii = new float[4];
    private final float density;

    public boolean ok;
    private float refHeightDp = 10f, refAmountDp = 14f;

    /**
     * 折射强度（dp）。贴屏边的通栏面板必须关掉：它左/右/上三面都在屏幕外，
     * 边缘采样会被 CLAMP 到最外侧一列像素并整条抹开 —— 左上角那块"印子"就是这么来的。
     */
    public void setRefraction(float heightDp, float amountDp) {
        refHeightDp = heightDp;
        refAmountDp = amountDp;
    }

    public LiquidGlass(float density) {
        this.density = density;
        if (Build.VERSION.SDK_INT < 33) return;
        try {
            rs = new RuntimeShader(SHADER);
            ok = true;
        } catch (Throwable t) {
            ok = false;
        }
    }

    /** 面板：屏幕坐标 (left, top) + 尺寸 (w, h) + 圆角。纹理由是整屏背景，缩放 ds。 */
    public void update(Bitmap backdrop, float ds, int left, int top,
                       float w, float h, float radiusPx) {
        if (!ok || backdrop == null || backdrop.isRecycled()) return;
        if (content == null || bound != backdrop) {
            content = new BitmapShader(backdrop, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            bound = backdrop;
        }
        m.reset();
        m.setScale(1f / ds, 1f / ds);
        m.postTranslate(left / ds, top / ds);
        content.setLocalMatrix(m);

        rs.setInputShader("content", content);
        rs.setFloatUniform("size", w, h);
        rs.setFloatUniform("offset", 0f, 0f);
        float r = Math.max(0f, radiusPx);
        radii[0] = r; radii[1] = r; radii[2] = r; radii[3] = r;
        rs.setFloatUniform("cornerRadii", radii);
        rs.setFloatUniform("refractionHeight", refHeightDp * density);
        rs.setFloatUniform("refractionAmount", refAmountDp * density);
        rs.setFloatUniform("depthEffect", 0f);
        paint.setShader(rs);
    }

    public Paint paint() { return paint; }

    public void release() {
        paint.setShader(null);
        content = null;
        rs = null;
        ok = false;
    }

}