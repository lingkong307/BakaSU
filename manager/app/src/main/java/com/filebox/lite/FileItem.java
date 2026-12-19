package com.filebox.lite;

public class FileItem {
    public String name;
    public String path;
    public boolean dir;
    public boolean link;
    public String linkTarget;
    public long size;
    public String perm = "";
    public String time = "";
    public String owner = "";

    public String sub() {
        StringBuilder sb = new StringBuilder();
        if (dir) {
            sb.append("文件夹");
        } else {
            sb.append(sizeText(size));
        }
        if (link) sb.append("  ↗链接");
        if (perm != null && perm.length() > 0) sb.append("  ").append(perm);
        if (time != null && time.length() > 0) sb.append("  ").append(time);
        return sb.toString();
    }

    /** 列表里用的一行小字：去掉权限串，位置全留给大小和时间。 */
    public String brief() {
        StringBuilder sb = new StringBuilder();
        if (dir) sb.append("文件夹");
        else sb.append(sizeText(size));
        if (link) sb.append(" · 链接");
        if (time != null && time.length() > 0) sb.append(" · ").append(time);
        return sb.toString();
    }

    public static String sizeText(long s) {
        if (s < 1024) return s + " B";
        double v = s / 1024.0;
        if (v < 1024) return String.format("%.1f KB", v);
        v = v / 1024.0;
        if (v < 1024) return String.format("%.1f MB", v);
        v = v / 1024.0;
        return String.format("%.2f GB", v);
    }
}
