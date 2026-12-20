package com.filebox.lite;

import android.app.Activity;
import android.os.Build;

/**
 * 宿主 Application 设了 android:enableOnBackInvokedCallback="true"（预测性返回），
 * 这时系统的返回手势/返回键不会再走 onKeyDown(KEYCODE_BACK) 和 onBackPressed，
 * 而是走 OnBackInvokedDispatcher。内置进来的这几个 Activity 原本只会被直接 finish，
 * 表现就是「按返回直接退出当前界面」。这里把返回事件接回来，交给我们自己的逻辑处理。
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
                    new Runnable() {
                        public void run() { action.run(); }
                    });
        } catch (Throwable t) {
            // 拿不到 dispatcher 就退回老的 onKeyDown 路径
        }
    }
}
