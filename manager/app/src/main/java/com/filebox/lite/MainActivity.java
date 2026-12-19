package com.filebox.lite;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;

/**
 * 独立容器：外部「打开方式」直接进来时，把可复用的 {@link FileBoxPanel} 铺满屏幕。
 * 管理器内部则是把这个 Panel 直接嵌进「文件盒」那一页，两处共用同一套界面与逻辑。
 */
public class MainActivity extends Activity {

    private FileBoxPanel panel;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        edgeToEdge();
        panel = new FileBoxPanel(this);
        setContentView(panel);
        panel.openIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (panel != null) panel.openIntent(intent);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (panel != null) panel.onShown();
    }

    @Override
    protected void onPause() {
        if (panel != null) panel.saveState();
        super.onPause();
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (panel != null) panel.onHidden();
    }

    @Override
    protected void onDestroy() {
        if (panel != null) panel.release();
        super.onDestroy();
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK && panel != null && panel.handleBack()) return true;
        return super.onKeyDown(keyCode, event);
    }

    /** 全屏铺满：状态栏和底部手势条都透明，内容画到屏幕边缘。 */
    private void edgeToEdge() {
        try {
            Window w = getWindow();
            w.getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
            w.setStatusBarColor(Color.TRANSPARENT);
            w.setNavigationBarColor(Color.TRANSPARENT);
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
        } catch (Throwable t) {
        }
    }
}
