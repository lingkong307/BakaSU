package com.filebox.lite;

import android.app.Activity;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.os.Parcelable;
import android.provider.DocumentsContract;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;

/**
 * 给外部应用当"打开方式"用：把对方扔过来的 Uri 还原成真实路径，
 * 再让主界面那一栏直接跳到这个文件所在的目录，并把这一行闪一下。
 *
 * 判断"这个路径真的存在"一律走 Shell（有 root 就是 root），
 * 不能用 File.isFile() —— 应用自己 stat 不了别人的私有目录 / Android/data，
 * 会把本来正确的路径当成失败丢掉（4.7.1 就是这么全丢的）。
 */
public class LocateActivity extends Activity {

    private volatile boolean done;
    private volatile boolean copied;

    protected void onCreate(Bundle b) {
        super.onCreate(b);
        final Intent in = getIntent();
        new Thread(new Runnable() {
            public void run() {
                String path = null;
                try {
                    path = resolve(in);
                } catch (Throwable t) {
                    path = null;
                }
                final String p = path;
                runOnUiThread(new Runnable() {
                    public void run() {
                        go(p);
                    }
                });
            }
        }).start();
    }

    private void go(String path) {
        if (done) return;
        done = true;
        if (path == null || path.length() == 0) {
            Toast.makeText(this, "没能从外部链接里认出文件路径", Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        if (copied) {
            Toast.makeText(this, "原文件位置被系统藏起来了，已复制到 收件箱", Toast.LENGTH_LONG).show();
        }
        // 内置到管理器后不再另起一个界面：把路径交给管理器主界面，直接切到「文件盒」那一页
        Intent go = new Intent();
        go.setClassName(this, "ejyrc.anony.pzqrd.ui.MainActivity");
        go.putExtra("filebox_locate", path);
        // 必须 NEW_TASK：LocateActivity 是挤在 QQ 的任务里起来的，
        // 不带这个标记，主界面也会被压进 QQ 的窗口（用户看到的就是"占了 QQ 的窗口"）
        go.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP
                | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        try {
            startActivity(go);
        } catch (Throwable t) {
            Toast.makeText(this, "打不开文件盒", Toast.LENGTH_SHORT).show();
        }
        finish();
    }

    private String resolve(Intent in) {
        if (in == null) return null;
        Uri u = in.getData();
        if (u == null) {
            Parcelable extra = null;
            try {
                extra = in.getParcelableExtra(Intent.EXTRA_STREAM);
            } catch (Throwable t) { }
            if (extra instanceof Uri) u = (Uri) extra;
        }
        if (u == null) return null;
        String sch = u.getScheme() == null ? "" : u.getScheme().toLowerCase();

        if (sch.equals("file")) {
            String p = u.getPath();
            if (p != null && p.length() > 1) return p;
            return null;
        }
        if (!sch.equals("content")) return null;

        // 0) 各家 fileprovider 的地址段常常就是 /sdcard 下的相对路径
        //    QQ: content://com.tencent.mobileqq.fileprovider/external_files/tencent/QQfile_recv/x.zip
        String mapped = mapProviderPath(u.getPath());
        if (mapped != null && ok(mapped)) return mapped;

        // 1) SAF 文档
        String p = docPath(u);
        if (p != null && ok(p)) return p;

        // 2) 媒体库 / 下载管理器：问 DATA 列
        try {
            Cursor c = getContentResolver().query(u, new String[]{MediaStore.MediaColumns.DATA},
                    null, null, null);
            if (c != null) {
                try {
                    if (c.moveToFirst()) {
                        String d = c.getString(0);
                        if (d != null && d.length() > 0 && ok(d)) return d;
                    }
                } finally {
                    c.close();
                }
            }
        } catch (Throwable t) { }

        // 3) 文件描述符反查真实路径 —— FileProvider 最有效的一招
        String fd = fdPath(u);
        if (fd != null) return fd;

        // 3b) 地址本身是绝对路径且存在
        String raw = u.getPath();
        if (raw != null && raw.startsWith("/") && ok(raw)) return raw;

        // 4) 显示名 find（root 下不受权限限制）
        String name = displayName(u);
        if (name != null && name.length() > 0) {
            String hit = findByDisplayName(name);
            if (hit != null) return hit;
        }

        // 5) 实在认不出来：抄一份到收件箱
        if (name != null && name.length() > 0) {
            String cp = copyIn(u, name);
            if (cp != null) {
                copied = true;
                return cp;
            }
        }
        return null;
    }

    /** provider 相对路径 → 绝对路径。认不出返回 null。 */
    private String mapProviderPath(String p) {
        if (p == null || p.length() < 2) return null;
        if (p.startsWith("/storage/") || p.startsWith("/sdcard/") || p.startsWith("/data/")
                || p.startsWith("/system/")) return p;
        if (p.startsWith("/external_files/")) return "/sdcard/" + p.substring(16);
        if (p.startsWith("/external/")) return "/sdcard/" + p.substring(10);
        return null;
    }

    /** 存在性一律走 Shell（有 root 用 root），不用 File 的 API。 */
    private boolean ok(String p) {
        if (p == null || p.length() < 2 || !p.startsWith("/")) return false;
        if (p.startsWith("/proc/") || p.contains("pipe:[") || p.contains("socket:[")) return false;
        try {
            return Shell.exists(p);
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * /proc/self/fd/N 的软链接指哪儿，文件就在哪儿。
     * File.getCanonicalPath() 在 procfs 上不解析最后一级软链接，
     * 只会返回 /proc/<pid>/fd（4.7.0 就这么跳到 /proc/21914/fd），必须直接 readlink。
     */
    private String fdPath(Uri u) {
        ParcelFileDescriptor pfd = null;
        try {
            pfd = getContentResolver().openFileDescriptor(u, "r");
            if (pfd == null) return null;
            String p = android.system.Os.readlink("/proc/self/fd/" + pfd.getFd());
            if (p == null) return null;
            if (p.endsWith(" (deleted)")) p = p.substring(0, p.length() - 10);
            if (ok(p)) return p;
        } catch (Throwable t) {
            return null;
        } finally {
            try { if (pfd != null) pfd.close(); } catch (Throwable t) { }
        }
        return null;
    }

    private String displayName(Uri u) {
        try {
            Cursor c = getContentResolver().query(u, new String[]{OpenableColumns.DISPLAY_NAME},
                    null, null, null);
            if (c != null) {
                try {
                    if (c.moveToFirst()) {
                        String n = c.getString(0);
                        if (n != null && n.length() > 0) return n;
                    }
                } finally {
                    c.close();
                }
            }
        } catch (Throwable t) { }
        String p = u.getPath();
        if (p != null) {
            int i = p.lastIndexOf('/');
            if (i >= 0 && i + 1 < p.length()) return p.substring(i + 1);
        }
        return null;
    }

    /** find 找同名文件：root 下能看到 /sdcard 全盘和别人的私有目录，最多 4 层。 */
    private String findByDisplayName(String name) {
        String[] roots = {"/sdcard/Download", "/sdcard/tencent", "/sdcard/Documents",
                "/sdcard/Android/data/com.tencent.mobileqq", "/sdcard",
                "/data/data/com.tencent.mobileqq"};
        for (int i = 0; i < roots.length; i++) {
            String cmd = "find " + Shell.q(roots[i]) + " -maxdepth 4 -name " + Shell.q(name)
                    + " -type f 2>/dev/null | head -n 1";
            Shell.Res r = Shell.exec(cmd);
            if (r == null) continue;
            String out = r.out == null ? "" : r.out.trim();
            int nl = out.indexOf('\n');
            if (nl > 0) out = out.substring(0, nl).trim();
            if (out.startsWith("/") && ok(out)) return out;
        }
        return null;
    }

    /** 最后手段：把内容抄进 /sdcard/FileBox/收件箱，至少人能用上这个文件。 */
    private String copyIn(Uri u, String name) {
        String safe = name.replace('/', '_').replace("..", "_");
        if (safe.length() == 0) return null;
        File tmp = new File(getCacheDir(), "recv");
        if (!tmp.exists() && !tmp.mkdirs()) return null;
        File out = new File(tmp, safe);
        InputStream is = null;
        FileOutputStream os = null;
        try {
            is = getContentResolver().openInputStream(u);
            if (is == null) return null;
            os = new FileOutputStream(out);
            byte[] buf = new byte[65536];
            long total = 0;
            int n;
            while ((n = is.read(buf)) > 0) {
                total += n;
                if (total > 512L * 1024 * 1024) return null;
                os.write(buf, 0, n);
            }
            os.flush();
        } catch (Throwable t) {
            return null;
        } finally {
            try { if (is != null) is.close(); } catch (Throwable t) { }
            try { if (os != null) os.close(); } catch (Throwable t) { }
        }
        String dir = "/sdcard/FileBox/收件箱";
        Shell.Res r = Shell.exec("mkdir -p " + Shell.q(dir) + " && cp -f "
                + Shell.q(out.getAbsolutePath()) + " " + Shell.q(dir + "/" + safe));
        if (r != null && r.code == 0) {
            String dest = dir + "/" + safe;
            if (ok(dest)) return dest;
        }
        return out.getAbsolutePath();
    }

    private String docPath(Uri u) {
        if (Build.VERSION.SDK_INT < 19) return null;
        try {
            String id = DocumentsContract.getDocumentId(u);
            if (id == null) return null;
            int c = id.indexOf(':');
            if (c <= 0) return null;
            String vol = id.substring(0, c);
            String rest = id.substring(c + 1);
            if (rest.length() == 0) return null;
            if ("primary".equalsIgnoreCase(vol)) return "/storage/emulated/0/" + rest;
            if ("home".equalsIgnoreCase(vol)) return "/storage/emulated/0/Documents/" + rest;
            return "/storage/" + vol + "/" + rest;
        } catch (Throwable t) {
            return null;
        }
    }
}
