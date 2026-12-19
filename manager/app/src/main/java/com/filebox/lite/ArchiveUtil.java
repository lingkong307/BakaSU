package com.filebox.lite;

import android.content.Context;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.GZIPInputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/** zip / tar / tar.gz 的层级浏览与批量解压。 */
public class ArchiveUtil {

    public static class Entry {
        public String name;   // 包内相对路径，不带前导 ./
        public long size;
        public boolean dir;
    }


    /** 缓存痕迹统计：包副本 + 解压中转 + 预览临时文件。 */
    public static long cacheBytes(File cacheDir) {
        long sum = 0;
        File[] fs = cacheDir.listFiles();
        if (fs == null) return 0;
        for (int i = 0; i < fs.length; i++) {
            String n = fs[i].getName();
            if (n.startsWith("arc_") || n.equals("tree") || n.equals("prev.tmp")) {
                sum += sizeOf(fs[i]);
            }
        }
        return sum;
    }

    private static long sizeOf(File f) {
        if (f.isFile()) return f.length();
        long s = 0;
        File[] cs = f.listFiles();
        if (cs != null) for (int i = 0; i < cs.length; i++) s += sizeOf(cs[i]);
        return s;
    }

    /** 清掉我们自己的压缩包痕迹，返回删掉的条目数。 */
    public static int clearCache(File cacheDir) {
        int n = 0;
        File[] fs = cacheDir.listFiles();
        if (fs == null) return 0;
        for (int i = 0; i < fs.length; i++) {
            String name = fs[i].getName();
            if (name.startsWith("arc_") || name.equals("tree") || name.equals("prev.tmp")) {
                deleteTree(fs[i]);
                n++;
            }
        }
        return n;
    }

    public static boolean isArchive(String name) {
        return kind(name).length() > 0;
    }

    public static String kind(String name) {
        if (name == null) return "";
        String n = name.toLowerCase();
        if (n.endsWith(".zip") || n.endsWith(".jar") || n.endsWith(".apk") || n.endsWith(".xapk")) return "zip";
        if (n.endsWith(".tar")) return "tar";
        if (n.endsWith(".tgz") || n.endsWith(".tar.gz")) return "tgz";
        return "";
    }

    private static long sourceSize(String path) {
        Shell.Res r = Shell.exec("stat -c %s " + Shell.q(path) + " 2>/dev/null");
        if (r == null) return -1;
        try {
            return Long.parseLong(r.out.trim());
        } catch (Throwable t) {
            return -1;
        }
    }

    public static String localCopy(Context ctx, String path) {
        return localCopy(ctx.getCacheDir(), path);
    }

    /** 拿一个 java 能直接读的本地副本；根权限目录会先复制到缓存目录。 */
    public static String localCopy(File cacheDir, String path) {
        File f = new File(path);
        if (f.canRead() && f.isFile()) return path;
        String ext = ".arc";
        String low = path.toLowerCase();
        if (low.endsWith(".zip") || low.endsWith(".apk") || low.endsWith(".jar")) ext = ".zip";
        else if (low.endsWith(".tgz") || low.endsWith(".tar.gz")) ext = ".tgz";
        else if (low.endsWith(".tar")) ext = ".tar";
        File cache = new File(cacheDir, "arc_" + Integer.toHexString(path.hashCode()) + ext);
        long size = sourceSize(path);
        if (cache.exists() && cache.length() > 0 && (size <= 0 || cache.length() == size)) {
            return cache.getAbsolutePath();
        }
        int uid = android.os.Process.myUid();
        Shell.exec("cat " + Shell.q(path) + " > " + Shell.q(cache.getAbsolutePath())
                + " ; chmod 644 " + Shell.q(cache.getAbsolutePath())
                + " ; chown " + uid + ":" + uid + " " + Shell.q(cache.getAbsolutePath())
                + " 2>/dev/null ; true");
        if (cache.exists() && cache.length() > 0) return cache.getAbsolutePath();
        return null;
    }

    private static String cleanPath(String n) {
        String s = norm(n);
        while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        return s;
    }

    /** 重名时加 (2)(3)…，扩展名保持在末尾。 */
    private static String newName(String base, java.util.Set<String> used) {
        if (base == null || base.length() == 0) base = "item";
        String name = base;
        int k = 2;
        while (used.contains(name)) {
            int dot = base.lastIndexOf('.');
            if (dot > 0 && dot < base.length() - 1) {
                name = base.substring(0, dot) + "(" + k + ")" + base.substring(dot);
            } else {
                name = base + "(" + k + ")";
            }
            k++;
        }
        used.add(name);
        return name;
    }

    private static String norm(String n) {
        if (n == null) return "";
        String s = n.replace('\\', '/');
        while (s.startsWith("./")) s = s.substring(2);
        while (s.startsWith("/")) s = s.substring(1);
        return s;
    }

    /** 整个包的扁平条目列表。 */
    public static ArrayList<Entry> list(Context ctx, String path) {
        return list(ctx.getCacheDir(), path);
    }

    public static ArrayList<Entry> list(File cacheDir, String path) {
        ArrayList<Entry> out = new ArrayList<Entry>();
        String local = localCopy(cacheDir, path);
        if (local == null) return out;
        String k = kind(path);
        try {
            if ("zip".equals(k)) {
                walkZip(new File(local), out, null);
            } else if ("tar".equals(k)) {
                FileInputStream in = new FileInputStream(local);
                walkTar(in, out, null);
                in.close();
            } else if ("tgz".equals(k)) {
                GZIPInputStream in = new GZIPInputStream(new FileInputStream(local));
                walkTar(in, out, null);
                in.close();
            }
        } catch (Throwable t) {
            // 返回能解析的部分
        }
        return out;
    }

    /** 只列某一层：文件 + 由前缀聚合出来的子目录。 */
    public static ArrayList<Entry> listDir(Context ctx, String path, String inner) {
        return listDir(ctx.getCacheDir(), path, inner);
    }

    public static ArrayList<Entry> listDir(File cacheDir, String path, String inner) {
        ArrayList<Entry> all = list(cacheDir, path);
        String prefix = inner == null ? "" : norm(inner);
        if (prefix.length() > 0 && !prefix.endsWith("/")) prefix = prefix + "/";

        LinkedHashMap<String, Entry> dirs = new LinkedHashMap<String, Entry>();
        ArrayList<Entry> files = new ArrayList<Entry>();

        for (int i = 0; i < all.size(); i++) {
            Entry e = all.get(i);
            String n = norm(e.name);
            if (!n.startsWith(prefix)) continue;
            String rest = n.substring(prefix.length());
            if (rest.length() == 0) continue;
            int slash = rest.indexOf('/');
            if (e.dir || slash >= 0) {
                String d = slash >= 0 ? rest.substring(0, slash) : rest;
                if (d.length() == 0) continue;
                if (!dirs.containsKey(d)) {
                    Entry de = new Entry();
                    de.name = d;
                    de.dir = true;
                    de.size = 0;
                    dirs.put(d, de);
                }
            } else {
                Entry fe = new Entry();
                fe.name = rest;
                fe.dir = false;
                fe.size = e.size;
                files.add(fe);
            }
        }

        ArrayList<String> dn = new ArrayList<String>(dirs.keySet());
        java.util.Collections.sort(dn, String.CASE_INSENSITIVE_ORDER);
        ArrayList<Entry> out = new ArrayList<Entry>();
        for (int i = 0; i < dn.size(); i++) out.add(dirs.get(dn.get(i)));
        java.util.Collections.sort(files, new java.util.Comparator<Entry>() {
            public int compare(Entry a, Entry b) {
                return a.name.compareToIgnoreCase(b.name);
            }
        });
        out.addAll(files);
        return out;
    }

    /** 预览单个文件内容。 */
    public static byte[] read(Context ctx, String path, String name, int max) {
        return read(ctx.getCacheDir(), path, name, max);
    }

    public static byte[] read(File cacheDir, String path, String name, int max) {
        String local = localCopy(cacheDir, path);
        if (local == null) return null;
        File tmp = new File(cacheDir, "prev.tmp");
        tmp.delete();
        Map<String, File> targets = new LinkedHashMap<String, File>();
        targets.put(norm(name), tmp);
        try {
            if ("zip".equals(kind(path))) walkZip(new File(local), null, targets);
            else if ("tar".equals(kind(path))) {
                FileInputStream in = new FileInputStream(local);
                walkTar(in, null, targets);
                in.close();
            } else if ("tgz".equals(kind(path))) {
                GZIPInputStream in = new GZIPInputStream(new FileInputStream(local));
                walkTar(in, null, targets);
                in.close();
            }
        } catch (Throwable t) {
            tmp.delete();
            return null;
        }
        if (!tmp.exists()) {
            tmp.delete();
            return null;
        }
        byte[] data = readLimited(tmp, max);
        tmp.delete();
        return data;
    }

    /** 批量解压选中条目（选中目录会连带其下全部文件）到目标目录，返回落地文件数。 */
    public static int extract(Context ctx, String archivePath, ArrayList<String> names, String destDir) {
        return extract(workRoot(ctx), archivePath, names, destDir, false);
    }

    /** flatten=true：不保留包内中间目录，文件直接落到目标目录下。 */
    public static int extract(Context ctx, String archivePath, ArrayList<String> names, String destDir, boolean flatten) {
        return extract(workRoot(ctx), archivePath, names, destDir, flatten);
    }

    public static int extract(File cacheDir, String archivePath, ArrayList<String> names, String destDir) {
        return extract(cacheDir, archivePath, names, destDir, false);
    }

    public static int extract(File cacheDir, String archivePath, ArrayList<String> names, String destDir, boolean flatten) {
        ArrayList<Entry> all = list(cacheDir, archivePath);

        File tree = new File(cacheDir, "tree");
        deleteTree(tree);
        if (!tree.mkdirs()) return 0;

        Map<String, File> targets = new LinkedHashMap<String, File>();
        java.util.HashSet<String> usedTop = new java.util.HashSet<String>();
        int fileTargets = 0;

        for (int i = 0; i < names.size(); i++) {
            String n = cleanPath(names.get(i));
            if (n.length() == 0 || n.indexOf("..") >= 0) continue;

            // 规则一：包里只要有和 n 完全同名的普通文件条目，就只解这一个，
            // 绝不再按前缀展开——否则选一个文件会把整目录带出来。
            boolean isFile = false;
            for (int j = 0; j < all.size(); j++) {
                if (!all.get(j).dir && cleanPath(all.get(j).name).equals(n)) { isFile = true; break; }
            }
            if (!isFile) {
                boolean isDir = false;
                for (int j = 0; j < all.size(); j++) {
                    String en = cleanPath(all.get(j).name);
                    if (en.equals(n) || en.startsWith(n + "/")) { isDir = true; break; }
                }
                if (!isDir) continue;
            }

            // 规则二（本次修的重点）：只保留选中项自己那一层的名字，父级路径全部丢掉。
            // 选 sub/inner 解出来是 dest/inner/…，不再是 dest/sub/inner/…
            String top = n.substring(n.lastIndexOf('/') + 1);

            if (isFile) {
                String outRel = newName(top, usedTop);
                File f = new File(tree, outRel);
                File parent = f.getParentFile();
                if (parent != null && !parent.exists()) parent.mkdirs();
                for (int j = 0; j < all.size(); j++) {
                    if (!all.get(j).dir && cleanPath(all.get(j).name).equals(n)) {
                        targets.put(cleanPath(all.get(j).name), f);
                        fileTargets++;
                        break;
                    }
                }
                continue;
            }

            String head = "";
            if (!flatten) head = newName(top, usedTop) + "/";

            for (int j = 0; j < all.size(); j++) {
                Entry e = all.get(j);
                String en = cleanPath(e.name);
                if (en.length() == 0) continue;
                if (!en.equals(n) && !en.startsWith(n + "/")) continue;

                String rel = en.equals(n) ? "" : en.substring(n.length() + 1);
                String outRel;
                if (flatten) {
                    // 平铺：目录条目全部丢掉，只把文件单独摊到目标根下
                    if (e.dir || rel.length() == 0) continue;
                    int sl = rel.lastIndexOf('/');
                    String leaf = sl >= 0 ? rel.substring(sl + 1) : rel;
                    outRel = newName(leaf, usedTop);
                } else {
                    outRel = rel.length() == 0 ? head.substring(0, head.length() - 1) : head + rel;
                }
                if (outRel.length() == 0) continue;
                File f = new File(tree, outRel);
                File parent = f.getParentFile();
                if (parent != null && !parent.exists()) parent.mkdirs();
                if (e.dir) f.mkdirs();
                targets.put(en, f);
                if (!e.dir) fileTargets++;
            }
        }
        if (targets.isEmpty()) {
            deleteTree(tree);
            return 0;
        }

        long wantBytes = 0;
        for (int j = 0; j < all.size(); j++) {
            Entry e = all.get(j);
            if (e.dir) continue;
            if (targets.containsKey(cleanPath(e.name))) wantBytes += e.size > 0 ? e.size : 0;
        }
        beginProgress(wantBytes);

        String local = localCopy(cacheDir, archivePath);
        if (local == null) {
            deleteTree(tree);
            return 0;
        }
        try {
            if ("zip".equals(kind(archivePath))) walkZip(new File(local), null, targets);
            else if ("tar".equals(kind(archivePath))) {
                FileInputStream in = new FileInputStream(local);
                walkTar(in, null, targets);
                in.close();
            } else if ("tgz".equals(kind(archivePath))) {
                GZIPInputStream in = new GZIPInputStream(new FileInputStream(local));
                walkTar(in, null, targets);
                in.close();
            }
        } catch (Throwable t) {
            deleteTree(tree);
            return 0;
        }

        fixDirs(tree);
        postNote("正在写入 " + destDir);
        String cmd = "mkdir -p " + Shell.q(destDir)
                + " && cp -af " + Shell.q(tree.getAbsolutePath() + "/.") + " " + Shell.q(destDir) + "/";
        Shell.Res r = Shell.exec(cmd);
        int ok = 0;
        if (r != null && r.code == 0) {
            ok = fileTargets;
        } else {
            // 目标可能在 /data/adb 这种本应用 stat 不到的地方，
            // 用本应用自己的 exists() 判断会一律 false，改成让 root 数。
            StringBuilder chk = new StringBuilder();
            for (Map.Entry<String, File> en : targets.entrySet()) {
                chk.append("[ -e ").append(Shell.q(en.getValue().getAbsolutePath()))
                   .append(" ] && echo 1 ; ");
            }
            Shell.Res rc = Shell.exec(chk.toString());
            if (rc != null) {
                int idx = 0;
                while (true) {
                    int p2 = rc.out.indexOf("1", idx);
                    if (p2 < 0) break;
                    ok++;
                    idx = p2 + 1;
                }
                if (ok > fileTargets) ok = fileTargets;
            }
        }
        deleteTree(tree);
        return ok;
    }

    /** 解压整个包。 */
    public static int extractAll(Context ctx, String archivePath, String destDir) {
        return extractAll(workRoot(ctx), archivePath, destDir);
    }

    public static int extractAll(File cacheDir, String archivePath, String destDir) {
        ArrayList<Entry> all = list(cacheDir, archivePath);
        ArrayList<String> top = new ArrayList<String>();
        for (int i = 0; i < all.size(); i++) {
            String n = norm(all.get(i).name);
            if (n.length() == 0) continue;
            int slash = n.indexOf('/');
            String first = slash > 0 ? n.substring(0, slash) : n;
            if (!top.contains(first)) top.add(first);
        }
        return extract(cacheDir, archivePath, top, destDir);
    }

    /** 压缩失败原因码（返回负数时对应这里的值）。 */
    public static final int ERR_STAGE = -1;   // 源文件读不了 / 复制到中转失败
    public static final int ERR_SPACE = -2;   // 空间不够
    public static final int ERR_WRITE = -3;   // 写 zip 出错
    public static final int ERR_PLACE = -4;   // 成品搬到目标目录失败

    /** 上一次压缩里因为读不了被跳过的条目数。 */
    public static int lastSkipped = 0;
    public static String lastStageNote = "";

    // ---------------- 进度回调（压缩 / 解压共用） ----------------
    public interface Progress { void onProgress(long done, long total, String note); }

    public static volatile Progress progress;
    private static long progDone = 0;
    private static long progTotal = 0;
    private static long progLastMs = 0;

    public static void beginProgress(long total) {
        progDone = 0;
        progTotal = total;
        progLastMs = 0;
    }

    public static void postNote(String note) { tick(0, note); }

    private static void tick(long add, String note) {
        progDone += add;
        long now = System.currentTimeMillis();
        if (progLastMs != 0 && now - progLastMs < 120) return;
        progLastMs = now;
        Progress p = progress;
        if (p != null) p.onProgress(progDone, progTotal, note);
    }

    /** 中转 / 临时目录：优先用外部缓存（fuse），su 才能读写；拿不到再退回内部私有缓存。 */
    public static File workRoot(Context ctx) {
        File o = null;
        try { o = ctx.getExternalCacheDir(); } catch (Throwable t) { }
        if (o != null) {
            try {
                if (!o.exists()) o.mkdirs();
                if (o.isDirectory() && o.canWrite()) return o;
            } catch (Throwable t) { }
        }
        return ctx.getCacheDir();
    }

    private static void copyTick(InputStream in, OutputStream out, long limit, String note) {
        try {
            byte[] buf = new byte[65536];
            long left = limit;
            while (left > 0) {
                int n = in.read(buf, 0, (int) Math.min(buf.length, left));
                if (n <= 0) break;
                out.write(buf, 0, n);
                left -= n;
                tick(n, note);
            }
        } catch (Throwable t) {
            // 交给上层按“条目不完整”处理
            throw new RuntimeException(t);
        }
    }

    private static int myUid() {
        try {
            return android.os.Process.myUid();
        } catch (Throwable t) {
            return -1;
        }
    }

    private static boolean isLink(File f) {
        try {
            return android.system.OsConstants.S_ISLNK(android.system.Os.lstat(f.getAbsolutePath()).st_mode);
        } catch (Throwable t) {
            return false;
        }
    }

    private static long freeSpace(File dir) {
        try {
            android.os.StatFs st = new android.os.StatFs(dir.getAbsolutePath());
            return st.getAvailableBytes();
        } catch (Throwable t) {
            return Long.MAX_VALUE;
        }
    }

    private static long totalSize(ArrayList<File> roots) {
        // 先用 du 一把量完（比 Java 递归快得多），量不到再退回逐项统计
        StringBuilder sb = new StringBuilder("du -sk");
        for (int i = 0; i < roots.size(); i++) sb.append(' ').append(Shell.q(roots.get(i).getAbsolutePath()));
        long sum = 0;
        try {
            Shell.Res r = Shell.exec(sb.toString() + " 2>/dev/null");
            if (r != null && r.out.length() > 0) {
                String[] lines = r.out.trim().split("\n");
                for (int i = 0; i < lines.length; i++) {
                    String[] tk = lines[i].trim().split("\\s+");
                    if (tk.length >= 1) {
                        try { sum += Long.parseLong(tk[0]) * 1024L; } catch (Throwable t) { }
                    }
                }
            }
        } catch (Throwable t) { }
        if (sum > 0) return sum;
        for (int i = 0; i < roots.size(); i++) sum += sizeOf(roots.get(i));
        return sum;
    }

    /**
     * 把选中的文件/目录打包成 zip 到 destZip，返回写入的文件数（负数见上面的 ERR_*）。
     * 能直接读的源就原地读，读不了（root 或 media_rw 属主）才复制到 cache 中转，并把属主收回给自己。
     */
    public static int compress(Context ctx, ArrayList<String> srcPaths, String destZip) {
        File inner = ctx.getCacheDir();
        File outer = null;
        try { outer = ctx.getExternalCacheDir(); } catch (Throwable t) { }
        return compress(inner, outer, srcPaths, destZip);
    }

    public static int compress(File cacheDir, ArrayList<String> srcPaths, String destZip) {
        return compress(cacheDir, null, srcPaths, destZip);
    }

    public static int compress(File cacheDir, File outerCache, ArrayList<String> srcPaths, String destZip) {
        lastSkipped = 0;
        lastStageNote = "";
        if (srcPaths == null || srcPaths.isEmpty() || destZip == null) return ERR_WRITE;
        final int uid = myUid();

        // 1. 判断能否直接读源
        File stage = null;
        ArrayList<File> roots = new ArrayList<File>();
        boolean direct = true;
        for (int i = 0; i < srcPaths.size(); i++) {
            File f = new File(srcPaths.get(i));
            if (!f.exists() || !f.canRead() || (f.isDirectory() && f.listFiles() == null)) {
                direct = false;
                break;
            }
        }
        if (direct) {
            for (int i = 0; i < srcPaths.size(); i++) roots.add(new File(srcPaths.get(i)));
        } else {
            // 中转目录优先放"外部缓存"（/sdcard/Android/data/包名/cache）：
            // ① su 对应用私有目录 /data/user/0/包名 没有写权限，而 sdcard 是 fuse，root 能写；
            // ② fuse 上本应用后面对自己的外部缓存当然可读；
            // ③ fuse 没有 SELinux 文件标签那一套，不会被源文件的 adb_data_file 标签带脏。
            // 外部缓存拿不到时再退回内部私有缓存。
            File[] cand = new File[]{ outerCache, cacheDir };
            String tag = "stage_" + Integer.toHexString((int) System.nanoTime());
            for (int ci = 0; ci < cand.length && stage == null; ci++) {
                File base = cand[ci];
                if (base == null) continue;
                File st = new File(base, tag);
                deleteTree(st);
                if (!st.mkdirs()) continue;
                // 分批拷，免得一次命令太长
                for (int i = 0; i < srcPaths.size(); i += 15) {
                    StringBuilder cp = new StringBuilder();
                    for (int k = i; k < i + 15 && k < srcPaths.size(); k++) {
                        cp.append("cp -afL ").append(Shell.q(srcPaths.get(k))).append(' ')
                          .append(Shell.q(st.getAbsolutePath())).append(" 2>/dev/null ; ");
                    }
                    Shell.exec(cp.toString());
                }
                // cp -af 会把属主/权限原样保留，app 自己反而读不了，这里务必收回
                Shell.exec("chmod -R a+rX " + Shell.q(st.getAbsolutePath()) + " 2>/dev/null ; true");
                Shell.exec("restorecon -R " + Shell.q(st.getAbsolutePath()) + " 2>/dev/null ; true");
                if (uid > 0) {
                    Shell.exec("chown -R " + uid + ":" + uid + " " + Shell.q(st.getAbsolutePath())
                            + " 2>/dev/null ; true");
                }
                File[] cs = st.listFiles();
                if (cs != null && cs.length > 0) {
                    stage = st;
                    lastStageNote = "中转：" + st.getAbsolutePath() + "（" + cs.length + " 项）";
                    for (int i = 0; i < cs.length; i++) roots.add(cs[i]);
                } else {
                    lastStageNote = "中转失败：" + st.getAbsolutePath();
                    deleteTree(st);
                }
            }
            if (stage == null) return ERR_STAGE;
        }

        // 2. 决定成品先写哪儿：目标目录能写就直接写，否则写到 cache 再由 root 搬
        File destParent = new File(Shell.parent(destZip));
        boolean appWrites = destParent.canWrite();
        File workDir = outerCache != null && outerCache.isDirectory() ? outerCache : cacheDir;
        File out = appWrites ? new File(destZip + ".fbpart") : new File(workDir, "compress_tmp.zip");

        long need = totalSize(roots);
        beginProgress(need);
        long free = freeSpace(out.getParentFile() == null ? cacheDir : out.getParentFile());
        if (free < need / 2 + (24L << 20)) {
            if (stage != null) deleteTree(stage);
            return ERR_SPACE;
        }

        // 3. 写 zip（单个文件读不了就跳过，不让整包失败）
        out.delete();
        int files = 0;
        int[] c = new int[2];
        try {
            ZipOutputStream zos = new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(out)));
            for (int i = 0; i < roots.size(); i++) {
                File r = roots.get(i);
                c[0] = 0;
                c[1] = 0;
                zipInto(r, Shell.baseName(r.getAbsolutePath()), zos, out, c, 0);
                files += c[0];
                lastSkipped += c[1];
            }
            zos.close();
        } catch (Throwable t) {
            out.delete();
            if (stage != null) deleteTree(stage);
            return ERR_WRITE;
        }
        if (files == 0) {
            out.delete();
            if (stage != null) deleteTree(stage);
            return ERR_WRITE;
        }

        // 4. 落地
        boolean placed;
        if (appWrites) {
            File dest = new File(destZip);
            dest.delete();
            placed = out.renameTo(dest);
            if (!placed) placed = Shell.copy(out.getAbsolutePath(), destZip);
            if (placed) out.delete();
        } else {
            postNote("正在写入 " + destParent.getAbsolutePath());
            Shell.exec("mkdir -p " + Shell.q(destParent.getAbsolutePath())
                    + " && cp -f " + Shell.q(out.getAbsolutePath()) + " " + Shell.q(destZip)
                    + " && chmod 644 " + Shell.q(destZip));
            // 目标可能在 /data/adb（本应用 stat 不到），必须让 root 判有没有落地
            Shell.Res rc = Shell.exec("[ -s " + Shell.q(destZip) + " ] && echo YES || echo NO");
            placed = rc != null && rc.out.indexOf("YES") >= 0;
            out.delete();
        }
        // 只有落在本应用能写的位置（/sdcard 之类）才把属主收回自己；
        // 目标是 /data/adb 这种系统目录时保持原样，别把 root 目录里的东西改成应用属主。
        if (placed && uid > 0 && appWrites) {
            Shell.exec("chown " + uid + ":" + uid + " " + Shell.q(destZip) + " 2>/dev/null ; true");
        }
        if (stage != null) deleteTree(stage);
        return placed ? files : ERR_PLACE;
    }

    /** 递归往 zip 里加：目录先建条目再进，读不了的条目计数跳过，别让整包失败。 */
    private static void zipInto(File f, String arc, ZipOutputStream zos, File out, int[] c, int depth) {
        if (depth > 40) { c[1]++; return; }
        try {
            if (out != null && f.getAbsolutePath().equals(out.getAbsolutePath())) return;
            if (isLink(f)) { c[1]++; return; }
            if (f.isDirectory()) {
                zos.putNextEntry(entry(arc.endsWith("/") ? arc : arc + "/", modeOf(f)));
                zos.closeEntry();
                File[] cs = f.listFiles();
                if (cs == null) { c[1]++; return; }
                for (int i = 0; i < cs.length; i++) {
                    zipInto(cs[i], arc + "/" + cs[i].getName(), zos, out, c, depth + 1);
                }
            } else {
                if (!f.isFile()) { c[1]++; return; }
                FileInputStream fis = new FileInputStream(f);
                try {
                    zos.putNextEntry(entry(arc, modeOf(f)));
                    copyTick(fis, zos, f.length(), arc);
                    zos.closeEntry();
                    c[0]++;
                } finally {
                    fis.close();
                }
            }
        } catch (Throwable t) {
            c[1]++;
        }
    }

    // ---------------- 内部：zip / tar 遍历 ----------------

    /** 从 zip 的中央目录读出每个条目记录下来的 Unix 权限（external attributes 高 16 位）。 */
    private static Map<String, Integer> zipModes(File zip) {
        Map<String, Integer> m = new LinkedHashMap<String, Integer>();
        java.io.RandomAccessFile raf = null;
        try {
            raf = new java.io.RandomAccessFile(zip, "r");
            long len = raf.length();
            if (len < 22) return m;
            int tail = (int) Math.min(len, 66000);
            byte[] buf = new byte[tail];
            raf.seek(len - tail);
            raf.readFully(buf);
            int eocd = -1;
            for (int i = buf.length - 22; i >= 0; i--) {
                if ((buf[i] & 0xff) == 0x50 && (buf[i + 1] & 0xff) == 0x4b
                        && (buf[i + 2] & 0xff) == 0x05 && (buf[i + 3] & 0xff) == 0x06) { eocd = i; break; }
            }
            if (eocd < 0) return m;
            int count = u16(buf, eocd + 10);
            long cdOff = u32(buf, eocd + 16);
            raf.seek(cdOff);
            byte[] h = new byte[46];
            for (int i = 0; i < count; i++) {
                raf.readFully(h);
                if (u32(h, 0) != 0x02014b50L) break;
                int madeBy = u16(h, 4);
                int nameLen = u16(h, 28), extraLen = u16(h, 30), cmtLen = u16(h, 32);
                long extAttr = u32(h, 38);
                byte[] nm = new byte[nameLen];
                raf.readFully(nm);
                raf.seek(raf.getFilePointer() + extraLen + cmtLen);
                if ((madeBy >> 8) != 3) continue; // 3 = Unix，别的主机（FAT/Windows）没有权限位
                int mode = (int) ((extAttr >> 16) & 0xFFFF);
                if (mode == 0) continue;
                m.put(norm(new String(nm, "UTF-8")), mode & 07777);
            }
        } catch (Throwable t) {
            // 读不出来就当没有权限信息，按默认走
        } finally {
            if (raf != null) try { raf.close(); } catch (Throwable t) { }
        }
        return m;
    }

    private static int u16(byte[] b, int off) {
        return (b[off] & 0xff) | ((b[off + 1] & 0xff) << 8);
    }

    private static long u32(byte[] b, int off) {
        return (b[off] & 0xffL) | ((b[off + 1] & 0xffL) << 8)
                | ((b[off + 2] & 0xffL) << 16) | ((b[off + 3] & 0xffL) << 24);
    }

    /** 我们自己的压缩器写在 extra 里的 mode（header id "FB"）。 */
    private static int entryMode(ZipEntry ze) {
        try {
            byte[] ex = ze.getExtra();
            if (ex == null) return 0;
            int i = 0;
            while (i + 4 <= ex.length) {
                int id = (ex[i] & 0xff) | ((ex[i + 1] & 0xff) << 8);
                int sz = (ex[i + 2] & 0xff) | ((ex[i + 3] & 0xff) << 8);
                if (i + 4 + sz > ex.length) break;
                if (id == 0x4246 && sz >= 2) {
                    return ((ex[i + 4] & 0xff) | ((ex[i + 5] & 0xff) << 8)) & 07777;
                }
                i += 4 + sz;
            }
        } catch (Throwable t) { }
        return 0;
    }

    private static int modeOf(File f) {
        try {
            return (int) (android.system.Os.lstat(f.getAbsolutePath()).st_mode & 07777);
        } catch (Throwable t) {
            return 0;
        }
    }

    /** 建条目时把源文件权限塞进 extra（header id "FB"），解压时能原样还原。 */
    private static ZipEntry entry(String name, int mode) {
        ZipEntry ze = new ZipEntry(name);
        if (mode > 0) {
            ze.setExtra(new byte[]{0x46, 0x42, (byte) (mode & 0xff), (byte) ((mode >> 8) & 0xff)});
        }
        return ze;
    }

    /** 包里没写权限时的默认值：脚本给可执行，其余按普通文件。 */
    private static int defaultMode(String name) {
        String n = name == null ? "" : name.toLowerCase();
        int slash = n.lastIndexOf('/');
        String base = slash >= 0 ? n.substring(slash + 1) : n;
        if (base.endsWith(".sh") || base.endsWith(".bash") || base.endsWith(".bin")
                || base.indexOf('.') < 0) {
            return 0755;
        }
        return 0644;
    }

    /** 中转树里的目录统一 755，否则 cp -a 会把 700 带到目标目录。 */
    private static void fixDirs(File dir) {
        if (dir == null) return;
        File[] fs = dir.listFiles();
        if (fs != null) {
            for (int i = 0; i < fs.length; i++) {
                if (fs[i].isDirectory()) fixDirs(fs[i]);
            }
        }
        applyMode(dir, 0755);
    }

    private static void applyMode(File f, int mode) {
        if (f == null || mode <= 0) return;
        try {
            android.system.Os.chmod(f.getAbsolutePath(), mode & 07777);
        } catch (Throwable t) { }
    }

    private static void walkZip(File zip, ArrayList<Entry> out, Map<String, File> targets) throws IOException {
        Map<String, Integer> modes = targets != null ? zipModes(zip) : null;
        ZipFile zf = new ZipFile(zip);
        java.util.Enumeration<? extends ZipEntry> en = zf.entries();
        while (en.hasMoreElements()) {
            ZipEntry ze = en.nextElement();
            String name = norm(ze.getName());
            if (name.length() == 0) continue;
            boolean dir = ze.isDirectory() || name.endsWith("/");
            if (out != null) {
                Entry e = new Entry();
                e.name = dir && name.endsWith("/") ? name.substring(0, name.length() - 1) : name;
                e.dir = dir;
                e.size = ze.getSize();
                out.add(e);
            }
            if (targets != null) {
                String key = dir && name.endsWith("/") ? name.substring(0, name.length() - 1) : name;
                File t = targets.get(key);
                if (t != null && dir) {
                    t.mkdirs();
                } else if (t != null) {
                    InputStream is = zf.getInputStream(ze);
                    FileOutputStream fos = new FileOutputStream(t);
                    copyTick(is, fos, 512L * 1024 * 1024, name);
                    fos.close();
                    is.close();
                    // 权限按压缩包里记的来，不再是清一色 600
                    int md = entryMode(ze);
                    if (md <= 0 && modes != null) {
                        Integer v = modes.get(name);
                        if (v != null) md = v;
                    }
                    // 压缩包是 Windows/手机工具打的，往往没有 unix 权限位。
                    // 以前 md=0 直接跳过，文件就停在 app 默认的 600，解压完还得手动改。
                    applyMode(t, md > 0 ? md : defaultMode(name));
                }
            }
        }
        zf.close();
    }

    private static void walkTar(InputStream in, ArrayList<Entry> out, Map<String, File> targets) throws IOException {
        byte[] h = new byte[512];
        String longName = null;
        while (true) {
            int r = readFully(in, h);
            if (r < 512) break;
            boolean empty = true;
            for (int i = 0; i < 512; i++) {
                if (h[i] != 0) {
                    empty = false;
                    break;
                }
            }
            if (empty) break;

            String name = cstr(h, 0, 100);
            String sizeS = cstr(h, 124, 12).trim();
            char type = (char) (h[156] & 0xff);
            String prefix = cstr(h, 345, 155);
            long size = 0;
            try {
                size = Long.parseLong(sizeS, 8);
            } catch (Throwable t) {
                size = 0;
            }
            if (type == 'L') {
                byte[] nb = new byte[(int) Math.min(size, 4096)];
                readFully(in, nb);
                longName = cstr(nb, 0, nb.length).trim();
                skip(in, (512 - (size % 512)) % 512);
                continue;
            }
            String full = norm(longName != null ? longName : (prefix.length() > 0 ? prefix + "/" + name : name));
            longName = null;
            boolean dir = type == '5' || full.endsWith("/");
            String clean = dir && full.endsWith("/") ? full.substring(0, full.length() - 1) : full;

            if (out != null && clean.length() > 0) {
                Entry e = new Entry();
                e.name = clean;
                e.dir = dir;
                e.size = size;
                out.add(e);
            }

            File t = (targets != null && clean.length() > 0) ? targets.get(clean) : null;
            if (t != null && dir) {
                t.mkdirs();
                skip(in, size);
            } else if (t != null) {
                FileOutputStream fos = new FileOutputStream(t);
                copy(in, fos, size);
                fos.close();
                int tm = tarMode(h);
                applyMode(t, tm > 0 ? tm : defaultMode(clean));
            } else {
                skip(in, size);
            }
            skip(in, (512 - (size % 512)) % 512);
        }
    }

    private static int tarMode(byte[] h) {
        try {
            return Integer.parseInt(cstr(h, 100, 8).trim(), 8) & 07777;
        } catch (Throwable t) {
            return 0;
        }
    }

    private static void copy(InputStream in, OutputStream out, long limit) throws IOException {
        byte[] buf = new byte[32768];
        long left = limit;
        while (left > 0) {
            int n = in.read(buf, 0, (int) Math.min(buf.length, left));
            if (n <= 0) break;
            out.write(buf, 0, n);
            left -= n;
        }
    }

    private static byte[] readLimited(File f, int max) {
        try {
            FileInputStream fis = new FileInputStream(f);
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            int total = 0;
            while ((n = fis.read(buf)) > 0 && total < max) {
                int w = Math.min(n, max - total);
                bos.write(buf, 0, w);
                total += w;
            }
            fis.close();
            return bos.toByteArray();
        } catch (Throwable t) {
            return null;
        }
    }

    private static String cstr(byte[] b, int off, int len) {
        int end = off;
        while (end < off + len && end < b.length && b[end] != 0) end++;
        return new String(b, off, end - off);
    }

    private static int readFully(InputStream in, byte[] b) throws IOException {
        int total = 0;
        while (total < b.length) {
            int n = in.read(b, total, b.length - total);
            if (n <= 0) break;
            total += n;
        }
        return total;
    }

    private static void skip(InputStream in, long n) throws IOException {
        long left = n;
        byte[] buf = new byte[8192];
        while (left > 0) {
            int got = in.read(buf, 0, (int) Math.min(buf.length, left));
            if (got <= 0) break;
            left -= got;
        }
    }

    private static void deleteTree(File f) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) {
            File[] cs = f.listFiles();
            if (cs != null) {
                for (int i = 0; i < cs.length; i++) deleteTree(cs[i]);
            }
        }
        f.delete();
    }
}
