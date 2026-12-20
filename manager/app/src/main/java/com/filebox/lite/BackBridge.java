package com.filebox.lite;

import android.app.Activity;
import android.os.Build;

/**
 * 宿主 Application 设了 android:enableOnBackInvokedCallback="true"（预测性返回），
 * 这时系统的返回手势/返回键不会再走 onKeyDown(KEYCODE_BACK) 和 onBackPressed，
 * 而是走 OnBackInvokedDispatcher，内置进来的 Activity 就会「一按返回直接退出」。
 * 这里把返回事件接回来交给自己的逻辑处理；Manifest 里也给这几个 Activity 显式关了
 * 预测性返回，两条路都兜住。
 */
final class BackBridge {

    private BackBridge() { }

    /** 把返回事件转成 action；action 内部决定是退一层还是自己 finish。 */
    static void bind(Activity a, final Runnable action) {
        if (a == null || action == null) return;
        if (Build.VERSION.SDK_INT < 33) return;
        try {
            a.getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                    new android.window.OnBackInvokedCallback() {
                        public void onBackInvoked() { action.run(); }
                    });
        } catch (Throwable t) {
            // 拿不到 dispatcher 就退回老的 onKeyDown / onBackPressed 路径
        }
    }
}
