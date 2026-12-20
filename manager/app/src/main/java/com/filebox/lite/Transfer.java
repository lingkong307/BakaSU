package com.filebox.lite;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;

/**
 * 复制 / 移动的执行层：进度、冲突策略、断点续传，读写两端都能走 root。
 *
 * 关键点：/data/adb 这类目录应用自己既读不了也写不了。
 * 写目标时 FileOutputStream 打不开，就开一个 su 进程用 cat 收字节，收完用 root 的 mv 改名；
 * 读源文件同理走 tail。只有两端都能 root，进度和续传在深目录里才成立。
 */
public class Transfer {

    public static final int OVERWRITE = 0;
    public static final int SKIP = 1;
    public static final int RENAME = 2;
    public static final int ASK_EACH = 3;

    public interface Cb {
        void progress(String name, long done, long total, int index, int count);

        int conflict(String name);

        boolean cancelled();
    }

    public static class Stats {
        public int copied;
        public int skipped;
        public int failed;
        public boolean cancelled;
        public String lastError;
        public String partialName;
    }

    private static final int BUF = 128 * 1024;

    public static Stats run(ArrayList<String> srcs, String destDir, boolean move, Cb cb) {
        Stats st = new Stats();
        if (srcs == null) return st;
        // 目标目录可能还不存在（比如刚选完一个要新建的子目录）
        if (destDir != null && !Shell.exists(destDir)) Shell.mkdir(destDir);
        int n = srcs.size();
        for (int i = 0; i < n; i++) {
            if (cb != null && cb.cancelled()) {
                st.cancelled = true;
                break;
            }
            String src = srcs.get(i);
            String name = Shell.baseName(src);
            String dst = Shell.join(destDir, name);
            boolean dstExists = Shell.exists(dst);
            // 同一个目录里"移动"等于什么都不做
            if (move && !dstExists && Shell.parent(src).equals(destDir)) {
                st.skipped++;
                continue;
            }
            int policy = -1;
            if (dstExists) {
                policy = cb == null ? RENAME : cb.conflict(name);
                if (policy == SKIP) {
                    st.skipped++;
                    continue;
                }
                if (policy == RENAME) dst = Shell.uniqueTarget(destDir, name);
            }
            // 有一侧是普通应用碰不到的地方（/data/adb、别的应用私有目录…）：
            // 交给 root 侧的原生 cp/mv，一次命令搬整棵树，数据不再穿过两条 Java 管道。
            if (needsRoot(src, destDir)) {
                boolean ok = nativeCopy(src, dst, move, dstExists && policy == OVERWRITE, cb, st, i, n);
                if (ok) {
                    st.copied++;
                } else if (st.cancelled) {
                    break;
                } else {
                    st.failed++;
                }
                continue;
            }
            // 同一个分区里移动就是改个目录项，秒完成
            if (move && sameDevice(src, destDir) && Shell.move(src, dst)) {
                st.copied++;
                continue;
            }
            boolean ok = copyNode(src, dst, move, cb, st, i, n);
            if (ok) {
                st.copied++;
            } else if (st.cancelled) {
                break;
            } else {
                st.failed++;
            }
        }
        return st;
    }

    /** 有一侧应用自己够不着，就必须借 root 的 cp/mv。 */
    private static boolean needsRoot(String src, String destDir) {
        if (!Shell.hasRoot()) return false;
        try {
            File f = new File(src);
            if (!f.exists() || !f.canRead()) return true;   // 读不到 = 在 root 才进得去的地方
        } catch (Throwable t) {
            return true;
        }
        if (destDir == null) return false;
        try {
            File d = new File(destDir);
            return !d.exists() || !d.canWrite();
        } catch (Throwable t) {
            return true;
        }
    }

    /**
     * root 侧原生搬运：一个顶层条目一条命令（目录树整棵一次搬完），
     * 大文件走内核 copy_file_range，小文件不再每个都 fork 一次 su。
     */
    private static boolean nativeCopy(final String src, final String dst, boolean move, boolean overwrite,
                                      final Cb cb, Stats st, final int index, final int count) {
        // /sdcard 是 FUSE 文件系统，cp -a 想保留权限/属主会报错并返回非 0，
        // 所以落到这类目标时只带 -rf；mv 跨文件系统失败就退成「复制 + 删源」。
        String qs = Shell.q(src), qd = Shell.q(dst);
        boolean fuse = fuseTarget(dst);
        StringBuilder sb = new StringBuilder();
        if (overwrite) sb.append("rm -rf ").append(qd).append("; ");
        if (move) {
            sb.append("mv -f ").append(qs).append(" ").append(qd)
              .append(" || { cp -rf ").append(qs).append(" ").append(qd)
              .append(" && rm -rf ").append(qs).append("; }");
        } else {
            sb.append(fuse ? "cp -rf " : "cp -a ").append(qs).append(" ").append(qd);
        }
        final String cmd = sb.toString();

        final long totalBytes = duBytes(src);
        final String label = Shell.baseName(src);
        Process p = null;
        try {
            p = new ProcessBuilder("su", "-c", cmd).redirectErrorStream(true).start();
            final InputStream in = p.getInputStream();
            final StringBuilder tail = new StringBuilder();
            Thread drain = new Thread(new Runnable() {
                public void run() {
                    try {
                        byte[] b = new byte[4096];
                        int r;
                        while ((r = in.read(b)) > 0) {
                            if (tail.length() < 8192) tail.append(new String(b, 0, r, "UTF-8"));
                        }
                    } catch (Throwable t) { }
                }
            });
            drain.setDaemon(true);
            drain.start();

            long lastPost = 0;
            long lastBytes = -1;
            while (p.isAlive()) {
                if (cb != null && cb.cancelled()) {
                    st.cancelled = true;
                    st.partialName = label;
                    try { p.destroyForcibly(); } catch (Throwable t) { }
                    return false;
                }
                long now = System.currentTimeMillis();
                if (cb != null && totalBytes > 0 && now - lastPost > 600) {
                    long done = duBytes(dst);
                    if (done > totalBytes) done = totalBytes;
                    long speed = lastBytes < 0 ? 0 : (done - lastBytes) * 1000L / Math.max(1, now - lastPost);
                    String tag = speed > 0 ? "  " + speedText(speed) + "/s" : "";
                    cb.progress(label + tag, done, totalBytes, index, count);
                    lastPost = now;
                    lastBytes = done;
                }
                Thread.sleep(150);
            }
            int code = p.exitValue();
            if (code != 0) {
                st.lastError = tail.length() > 0 ? tail.toString().trim() : ("退出码 " + code);
                return false;
            }
            if (cb != null) cb.progress(label, totalBytes, totalBytes, index, count);
            return true;
        } catch (Throwable t) {
            st.lastError = t.getClass().getSimpleName() + "：" + label;
            return false;
        } finally {
            if (p != null) {
                try { p.destroy(); } catch (Throwable t) { }
            }
        }
    }

    /** 目标在 FUSE 挂载点（/sdcard、/storage、/mnt/user）上时不能带 -a。 */
    private static boolean fuseTarget(String dst) {
        if (dst == null) return false;
        return dst.startsWith("/sdcard") || dst.startsWith("/storage/")
                || dst.startsWith("/mnt/media_rw") || dst.startsWith("/mnt/user")
                || dst.startsWith("/mnt/runtime");
    }

    /** 粗算一个条目的总字节数，只用来给进度条定标。 */
    private static long duBytes(String path) {
        try {
            Shell.Res r = Shell.exec("du -sk " + Shell.q(path) + " 2>/dev/null");
            if (r == null) return 0;
            String[] parts = r.out.trim().split("\\s+");
            if (parts.length == 0 || parts[0].length() == 0) return 0;
            return Long.parseLong(parts[0].trim()) * 1024L;
        } catch (Throwable t) {
            return 0;
        }
    }

    private static boolean copyNode(String src, String dst, boolean move, Cb cb, Stats st,
                                    int index, int count) {
        if (Shell.isDir(src)) {
            if (!Shell.exists(dst)) Shell.mkdir(dst);
            ArrayList<FileItem> kids = Shell.list(src);
            for (int i = 0; i < kids.size(); i++) {
                FileItem k = kids.get(i);
                if (k == null || k.name.equals(".") || k.name.equals("..")) continue;
                if (cb != null && cb.cancelled()) {
                    st.cancelled = true;
                    return false;
                }
                if (!copyNode(k.path, Shell.join(dst, k.name), move, cb, st, index, count)) {
                    if (st.cancelled) return false;
                    st.failed++;
                }
            }
            if (move) Shell.del(src);
            return true;
        }
        boolean ok = copyFile(src, dst, cb, st, index, count);
        if (ok && move) Shell.del(src);
        return ok;
    }

    /** 单文件搬运：先写 .fbpart，传完改名，中断后可续。 */
    private static boolean copyFile(String src, String dst, Cb cb, Stats st, int index, int count) {
        String name = Shell.baseName(src);
        long total = sizeOf(src);
        String part = dst + ".fbpart";
        File mark = markFile(part);

        long off = partLen(part);
        if (!resumeFits(src, total, mark, off)) {
            Shell.del(part);
            off = 0;
        }
        if (total > 0 && off >= total) {
            return finish(dst, part, mark);
        }

        InputStream in = null;
        Sink out = null;
        long done = off;
        long lastPost = System.currentTimeMillis();
        long lastBytes = done;
        try {
            if (off == 0) writeMark(mark, src, total);
            in = openRead(src, off);
            if (in == null) {
                st.lastError = "读不了 " + name;
                return false;
            }
            out = openWrite(part, off > 0);
            if (out == null) {
                st.lastError = "写不进 " + Shell.parent(dst);
                return false;
            }
            if (cb != null) cb.progress(name, done, total, index, count);
            byte[] buf = new byte[BUF];
            int r;
            while ((r = in.read(buf)) > 0) {
                if (cb != null && cb.cancelled()) {
                    st.cancelled = true;
                    st.partialName = name;
                    closeQuiet(in);
                    out.close();
                    return false;
                }
                out.out.write(buf, 0, r);
                done += r;
                long now = System.currentTimeMillis();
                if (now - lastPost > 60) {
                    long speed = (done - lastBytes) * 1000L / Math.max(1, now - lastPost);
                    if (cb != null) {
                        cb.progress(name + "  " + speedText(speed) + "/s", done, total, index, count);
                    }
                    lastPost = now;
                    lastBytes = done;
                }
            }
            out.out.flush();
            closeQuiet(in);
            in = null;
            Sink fin = out;
            out = null;
            fin.close();
            if (!fin.ok) {
                st.lastError = "写入中断：" + name;
                st.partialName = name;
                return false;
            }
            if (cb != null) cb.progress(name, done, total, index, count);
            return finish(dst, part, mark);
        } catch (Throwable t) {
            st.lastError = t.getClass().getSimpleName() + "：" + name;
            st.partialName = name;
            return false;
        } finally {
            closeQuiet(in);
            if (out != null) out.close();
        }
    }

    /** 传完改名；目标目录只有 root 能写就用 root 的 mv。 */
    private static boolean finish(String dst, String part, File mark) {
        boolean moved = false;
        try {
            File p = new File(part);
            File d = new File(dst);
            if (p.exists()) {
                if (d.exists()) d.delete();
                moved = p.renameTo(d);
            }
        } catch (Throwable t) { }
        if (!moved) {
            Shell.Res r = Shell.exec("mv -f " + Shell.q(part) + " " + Shell.q(dst));
            moved = r != null && r.code == 0;
        }
        if (moved && mark != null) {
            try { mark.delete(); } catch (Throwable t) { }
        }
        return moved;
    }

    // ---------------- 读写：先自己来，不行换 root ----------------

    private static class Sink {
        OutputStream out;
        Process proc;
        boolean ok = true;

        void close() {
            try {
                if (out != null) out.close();
            } catch (Throwable t) { }
            if (proc != null) {
                try {
                    int code = proc.waitFor();
                    if (code != 0) ok = false;
                } catch (Throwable t) {
                    ok = false;
                }
                try { proc.destroy(); } catch (Throwable t) { }
            }
        }
    }

    private static InputStream openRead(String src, long off) {
        try {
            FileInputStream fis = new FileInputStream(src);
            long skipped = 0;
            while (skipped < off) {
                long s = fis.skip(off - skipped);
                if (s <= 0) break;
                skipped += s;
            }
            if (skipped < off) {
                closeQuiet(fis);
                return null;
            }
            return fis;
        } catch (Throwable t) {
            // 落到 root
        }
        try {
            Process p = new ProcessBuilder("su", "-c",
                    "tail -c +" + (off + 1) + " " + Shell.q(src)).redirectErrorStream(true).start();
            return p.getInputStream();
        } catch (Throwable t) {
            return null;
        }
    }

    private static Sink openWrite(String path, boolean append) {
        Sink s = new Sink();
        try {
            s.out = new FileOutputStream(new File(path), append);
            return s;
        } catch (Throwable t) {
            s.out = null;
        }
        try {
            Process p = new ProcessBuilder("su", "-c",
                    "cat " + (append ? ">> " : "> ") + Shell.q(path)).start();
            s.out = p.getOutputStream();
            s.proc = p;
            return s;
        } catch (Throwable t) {
            return null;
        }
    }

    // ---------------- 断点与大小 ----------------

    private static File markFile(String part) {
        String tmp = System.getProperty("java.io.tmpdir");
        if (tmp == null) return null;
        return new File(tmp, "fbx_" + Integer.toHexString(part.hashCode()) + ".mark");
    }

    private static void writeMark(File mark, String src, long total) {
        if (mark == null) return;
        try {
            FileOutputStream fos = new FileOutputStream(mark);
            fos.write((src + "\n" + total + "\n").getBytes("UTF-8"));
            fos.close();
        } catch (Throwable t) { }
    }

    /** 断点只在源文件没变过的时候才可信：路径和大小都对得上才续。 */
    private static boolean resumeFits(String src, long total, File mark, long off) {
        if (off <= 0) return true;
        if (total > 0 && off > total) return false;
        if (mark == null) return false;
        try {
            FileInputStream fis = new FileInputStream(mark);
            byte[] b = new byte[1024];
            int n = fis.read(b);
            fis.close();
            if (n <= 0) return false;
            String[] lines = new String(b, 0, n, "UTF-8").split("\n");
            if (lines.length < 2) return false;
            if (!lines[0].equals(src)) return false;
            long t = Long.parseLong(lines[1].trim());
            return total <= 0 || t == total;
        } catch (Throwable t) {
            return false;
        }
    }

    private static long partLen(String path) {
        try {
            File f = new File(path);
            if (f.exists()) return f.length();
        } catch (Throwable t) { }
        try {
            Shell.Res r = Shell.exec("stat -c %s " + Shell.q(path) + " 2>/dev/null");
            if (r != null && r.code == 0) {
                String s = r.out.trim();
                if (s.length() > 0) return Long.parseLong(s);
            }
        } catch (Throwable t) { }
        return 0;
    }

    private static long sizeOf(String path) {
        try {
            File f = new File(path);
            long len = f.length();
            if (len > 0) return len;
        } catch (Throwable t) { }
        try {
            Shell.Res r = Shell.exec("stat -c %s " + Shell.q(path));
            if (r != null && r.code == 0) {
                String s = r.out.trim();
                if (s.length() > 0) return Long.parseLong(s);
            }
        } catch (Throwable t) { }
        return 0;
    }

    private static boolean sameDevice(String a, String b) {
        try {
            Shell.Res r1 = Shell.exec("stat -c %d " + Shell.q(a));
            Shell.Res r2 = Shell.exec("stat -c %d " + Shell.q(b));
            if (r1 != null && r2 != null && r1.code == 0 && r2.code == 0) {
                return r1.out.trim().equals(r2.out.trim());
            }
        } catch (Throwable t) { }
        return false;
    }

    public static String speedText(long bps) {
        if (bps < 1024) return bps + " B";
        if (bps < 1024 * 1024) return String.format("%.1f KB", bps / 1024f);
        return String.format("%.1f MB", bps / (1024f * 1024f));
    }

    private static void closeQuiet(Object o) {
        try {
            if (o instanceof InputStream) ((InputStream) o).close();
            else if (o instanceof OutputStream) ((OutputStream) o).close();
        } catch (Throwable t) { }
    }
}
