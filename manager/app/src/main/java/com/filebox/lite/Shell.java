package com.filebox.lite;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;

/** Root 与普通 shell 的统一执行层，所有文件读写最终都走这里。 */
public class Shell {

    public static class Res {
        public final int code;
        public final String out;
        public final byte[] raw;
        public Res(int code, String out, byte[] raw) {
            this.code = code;
            this.out = out == null ? "" : out;
            this.raw = raw;
        }
        public boolean ok() { return code == 0; }
    }

    private static int sRoot = -1; // -1 未知, 0 无, 1 有

    public static String q(String p) {
        if (p == null) return "''";
        return "'" + p.replace("'", "'\\''") + "'";
    }

    public static String baseName(String p) {
        if (p == null || p.length() == 0) return "";
        while (p.length() > 1 && p.endsWith("/")) p = p.substring(0, p.length() - 1);
        int i = p.lastIndexOf('/');
        return i < 0 ? p : p.substring(i + 1);
    }

    public static String parent(String p) {
        if (p == null || p.length() == 0) return "/";
        while (p.length() > 1 && p.endsWith("/")) p = p.substring(0, p.length() - 1);
        int i = p.lastIndexOf('/');
        if (i <= 0) return "/";
        return p.substring(0, i);
    }

    public static String join(String dir, String name) {
        if (dir.endsWith("/")) return dir + name;
        return dir + "/" + name;
    }

    public static boolean hasRoot() {
        if (sRoot >= 0) return sRoot == 1;
        sRoot = 0;
        Res r = raw("id");
        if (r != null && r.out.contains("uid=0")) sRoot = 1;
        if (sRoot == 0) {
            Res r2 = sh("id");
            if (r2 != null && r2.out.contains("uid=0")) sRoot = 1;
        }
        return sRoot == 1;
    }

    public static void resetRoot() { sRoot = -1; }

    /** Root 是否已经探测过（还没问完 su 时为 false）。 */
    public static boolean rootKnown() { return sRoot >= 0; }

    /** 优先 root，其次普通 shell。 */
    public static Res exec(String cmd) {
        if (hasRoot()) {
            Res r = raw(cmd);
            if (r != null) return r;
        }
        Res r = sh(cmd);
        return r == null ? new Res(1, "", null) : r;
    }

    /** 通过 su 执行，交互式 su 传脚本 + exit。 */
    public static synchronized Res raw(String cmd) {
        Res r = null;
        try {
            Process p = new ProcessBuilder("su").redirectErrorStream(true).start();
            OutputStream os = p.getOutputStream();
            os.write((cmd + "\nexit\n").getBytes("UTF-8"));
            os.flush();
            os.close();
            r = drain(p);
        } catch (Throwable t) {
            r = null;
        }
        if (r == null || (r.out.length() == 0 && r.code != 0)) {
            Res r2 = rawDashC(cmd);
            if (r2 != null) return r2;
        }
        return r;
    }

    private static Res rawDashC(String cmd) {
        try {
            Process p = new ProcessBuilder("su", "-c", cmd).redirectErrorStream(true).start();
            return drain(p);
        } catch (Throwable t) {
            return null;
        }
    }

    public static Res sh(String cmd) {
        try {
            Process p = new ProcessBuilder("sh", "-c", cmd).redirectErrorStream(true).start();
            return drain(p);
        } catch (Throwable t) {
            return new Res(1, "", null);
        }
    }

    private static Res drain(Process p) {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        int code = 1;
        try {
            InputStream is = p.getInputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = is.read(buf)) > 0) bos.write(buf, 0, n);
            code = p.waitFor();
        } catch (Throwable t) {
            // ignore
        } finally {
            p.destroy();
        }
        byte[] rawBytes = bos.toByteArray();
        String s;
        try {
            s = new String(rawBytes, "UTF-8");
        } catch (Throwable t) {
            s = new String(rawBytes);
        }
        return new Res(code, s, rawBytes);
    }

    /** 列目录，兼容 toybox（日期时刻 2 列）与 busybox/GNU（月 日 时 3 列）的 ls -la 输出。 */
    public static ArrayList<FileItem> list(String path) {
        ArrayList<FileItem> out = new ArrayList<FileItem>();
        if (path == null || path.length() == 0) path = "/";
        // /sdcard、/storage/self/primary 这类是软链接：ls 不带斜杠只输出链接本身，
        // 加斜杠才会列目录内容（否则整栏只剩一行 “/sdcard -> …”）
        String dirArg = path.endsWith("/") ? path : path + "/";
        Res r = exec("ls -la " + q(dirArg) + " 2>/dev/null");
        if (r == null || r.out.trim().length() == 0) {
            r = exec("ls -la " + q(dirArg));
        }
        if (r == null || r.out.trim().length() == 0) {
            r = exec("ls -la " + q(path) + " 2>/dev/null");
        }
        if (r == null) return out;
        String[] lines = r.out.split("\n");
        for (int i = 0; i < lines.length; i++) {
            String raw = lines[i];
            String line = raw.trim();
            if (line.length() < 12) continue;
            char c0 = line.charAt(0);
            if (c0 != 'd' && c0 != '-' && c0 != 'l' && c0 != 'c' && c0 != 'b' && c0 != 'p' && c0 != 's') continue;

            String[] tk = line.split("\\s+", 9);
            if (tk.length < 8) continue;

            // 判断日期列占几格：toybox 是 "2026-12-03 10:20"（2格），busybox/GNU 是 "Dec 3 10:20"（3格）
            int nameField;
            if (tk[5].matches("\\d{4}-\\d{2}-\\d{2}")) {
                nameField = 7;
            } else if (tk[5].matches("[A-Za-z]{3,}")) {
                nameField = 8;
            } else {
                nameField = 7;
            }
            if (tk.length <= nameField) continue;

            String timeS = tk[5] + " " + tk[6] + (nameField == 8 ? " " + tk[7] : "");

            // 按空格计数定位文件名起点，保留文件名中的连续空格
            int pos = 0;
            int cnt = 0;
            while (cnt < nameField && pos < line.length()) {
                while (pos < line.length() && line.charAt(pos) == ' ') pos++;
                if (pos >= line.length()) break;
                while (pos < line.length() && line.charAt(pos) != ' ') pos++;
                cnt++;
            }
            while (pos < line.length() && line.charAt(pos) == ' ') pos++;
            if (pos >= line.length()) continue;
            String name = line.substring(pos);
            if (name.equals(".") || name.equals("..")) continue;

            FileItem it = new FileItem();
            it.perm = tk[0];
            it.owner = tk[2];
            it.time = timeS;
            it.dir = c0 == 'd';
            it.link = c0 == 'l';
            if (it.link) {
                int idx = name.indexOf(" -> ");
                if (idx > 0) {
                    it.linkTarget = name.substring(idx + 4);
                    name = name.substring(0, idx);
                    // stat 不跟随软链接（会报 symbolic link），用 [ -d ] 才能判出链接指向的是目录
                    Res tr = exec("[ -d " + q(join(path, name)) + " ] && echo DIR");
                    if (tr != null && tr.out.contains("DIR")) it.dir = true;
                }
            }
            try {
                it.size = Long.parseLong(tk[4]);
            } catch (Throwable t) {
                it.size = 0;
            }
            it.name = name;
            it.path = join(path, name);
            out.add(it);
        }

        // 兜底：只回了一个链接且就是目录自己（说明加斜杠也没跟进去），换真实路径再列
        if (out.size() == 1 && out.get(0).link) {
            Res rr = exec("readlink -f " + q(path) + " 2>/dev/null");
            if (rr != null && rr.ok() && rr.out.trim().length() > 0) {
                String real = rr.out.trim();
                if (!real.equals(path) && !real.equals(path + "/") && !real.equals("/")) {
                    ArrayList<FileItem> out2 = list(real);
                    if (out2.size() > 1 || (out2.size() == 1 && out2.get(0).link == false)) return out2;
                }
            }
        }
        return out;
    }

    public static boolean exists(String path) {
        Res r = exec("ls -d " + q(path) + " 2>/dev/null");
        return r != null && r.code == 0 && r.out.trim().length() > 0;
    }

    public static boolean isDir(String path) {
        Res r = exec("[ -d " + q(path) + " ] && echo DIR");
        return r != null && r.out.contains("DIR");
    }

    public static String stat(String path) {
        Res r = exec("stat " + q(path) + " 2>/dev/null");
        if (r == null || r.out.trim().length() == 0) {
            r = exec("ls -lad " + q(path) + " 2>/dev/null");
        }
        return r == null ? "" : r.out.trim();
    }

    /** 目录/文件占用的磁盘字节数（du -sk，块大小按 1K 算）。失败返回 0。 */
    public static long duBytes(String path) {
        Res r = exec("du -sk " + q(path) + " 2>/dev/null");
        if (r == null) return 0;
        String out = r.out.trim();
        if (out.length() == 0) return 0;
        String first = out.split("\\s+")[0];
        try {
            return Long.parseLong(first) * 1024L;
        } catch (Throwable t) {
            return 0;
        }
    }

    /** 一棵树里各有多少文件和目录：返回 {文件数, 目录数}。 */
    public static int[] countTree(String path) {
        int[] out = new int[]{0, 0};
        Res r = exec("echo $(find " + q(path) + " -type f 2>/dev/null | wc -l) "
                + "$(find " + q(path) + " -type d 2>/dev/null | wc -l)");
        if (r == null) return out;
        String[] p = r.out.trim().split("\\s+");
        try {
            if (p.length > 0) out[0] = Integer.parseInt(p[0].trim());
            if (p.length > 1) out[1] = Integer.parseInt(p[1].trim());
        } catch (Throwable t) { }
        return out;
    }

    public static String mode(String path) {
        Res r = exec("stat -c %a " + q(path) + " 2>/dev/null");
        if (r == null) return "";
        return r.out.trim();
    }

    /** 读取文本，超限截断。 */
    public static String readText(String path, int maxBytes) {
        byte[] data = readBytes(path, maxBytes);
        if (data == null) return null;
        try {
            return new String(data, "UTF-8");
        } catch (Throwable t) {
            return new String(data);
        }
    }

    public static byte[] readBytes(String path, int maxBytes) {
        Res r = exec("cat " + q(path) + " 2>/dev/null | head -c " + maxBytes);
        if (r != null && r.raw != null && r.raw.length > 0) return r.raw;
        File f = new File(path);
        if (f.canRead()) {
            try {
                FileInputStream fis = new FileInputStream(f);
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                int total = 0;
                while ((n = fis.read(buf)) > 0 && total < maxBytes) {
                    bos.write(buf, 0, n);
                    total += n;
                }
                fis.close();
                return bos.toByteArray();
            } catch (Throwable t) {
                return null;
            }
        }
        return r == null ? null : r.raw;
    }

    /** 用临时文件中转写入，兼容 root 专属路径。 */
    public static boolean writeText(File cacheDir, String path, String content) {
        File tmp = new File(cacheDir, "fb_edit.tmp");
        try {
            FileOutputStream fos = new FileOutputStream(tmp);
            fos.write(content.getBytes("UTF-8"));
            fos.close();
        } catch (Throwable t) {
            return false;
        }
        String m = mode(path);
        Res r = exec("cat " + q(tmp.getAbsolutePath()) + " > " + q(path));
        boolean ok = r != null && r.code == 0;
        if (!ok) {
            Res r2 = exec("cp -f " + q(tmp.getAbsolutePath()) + " " + q(path));
            ok = r2 != null && r2.code == 0;
        }
        if (ok && m.length() > 0) exec("chmod " + m + " " + q(path));
        tmp.delete();
        return ok;
    }

    public static boolean mkdir(String path) {
        Res r = exec("mkdir -p " + q(path));
        return r != null && r.code == 0;
    }

    public static boolean touch(String path) {
        Res r = exec("touch " + q(path));
        return r != null && r.code == 0;
    }

    public static boolean del(String path) {
        Res r = exec("rm -rf " + q(path));
        return r != null && r.code == 0;
    }

    public static boolean rename(String from, String to) {
        Res r = exec("mv -f " + q(from) + " " + q(to));
        return r != null && r.code == 0;
    }

    public static boolean copy(String from, String to) {
        Res r = exec("cp -af " + q(from) + " " + q(to));
        return r != null && r.code == 0;
    }

    public static boolean move(String from, String to) {
        return rename(from, to);
    }

    /** 目标已存在时自动加 (n)。 */
    public static String uniqueTarget(String dir, String name) {
        String p = join(dir, name);
        if (!exists(p)) return p;
        String base = name;
        String ext = "";
        int dot = name.lastIndexOf('.');
        if (dot > 0) {
            base = name.substring(0, dot);
            ext = name.substring(dot);
        }
        for (int i = 1; i < 999; i++) {
            String cand = join(dir, base + " (" + i + ")" + ext);
            if (!exists(cand)) return cand;
        }
        return join(dir, base + "_" + System.currentTimeMillis() + ext);
    }

    public static String chmod(String path, String mode) {
        Res r = exec("chmod " + mode + " " + q(path));
        return r == null ? "" : r.out.trim();
    }

    /** 系统分区挂载为可读写。 */
    public static String remountRw() {
        StringBuilder sb = new StringBuilder();
        String[] cmds = new String[] {
                "mount -o rw,remount /",
                "mount -o rw,remount /system",
                "mount -o rw,remount /vendor",
                "mount -o rw,remount /product",
                "mount -o rw,remount /data"
        };
        for (int i = 0; i < cmds.length; i++) {
            Res r = exec(cmds[i] + " 2>&1");
            sb.append(cmds[i]).append(" -> ").append(r.code == 0 ? "OK" : "FAIL").append("\n");
        }
        return sb.toString();
    }
}
