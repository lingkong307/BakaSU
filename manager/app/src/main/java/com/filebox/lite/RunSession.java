package com.filebox.lite;

import java.io.InputStream;
import java.io.OutputStream;

/**
 * 交互会话：把一个脚本/命令当作独立进程跑，stdin 保持在管道上可以随时喂输入。
 * 因为不走常驻 shell 的标记协议，脚本读到的就是用户真正输入的内容。
 */
public class RunSession {

    public interface Listener {
        void onOut(String s);

        void onExit(int code);
    }

    private Process proc;
    private OutputStream os;
    private volatile boolean alive = false;
    private Listener listener;
    public final String label;

    /** 上次没解码完的字节，防止中文被切断。 */
    private byte[] pending = new byte[0];

    public RunSession(String label) {
        this.label = label;
    }

    public void setListener(Listener l) {
        this.listener = l;
    }

    public boolean start(String cmd, boolean root) {
        try {
            String[] args = root ? new String[]{"su", "-c", cmd} : new String[]{"sh", "-c", cmd};
            proc = new ProcessBuilder(args).redirectErrorStream(true).start();
            os = proc.getOutputStream();
            alive = true;
            Thread t = new Thread(new Runnable() {
                public void run() {
                    pump();
                }
            });
            t.setDaemon(true);
            t.start();
            return true;
        } catch (Throwable e) {
            alive = false;
            return false;
        }
    }

    private void pump() {
        try {
            InputStream is = proc.getInputStream();
            byte[] buf = new byte[2048];
            int n;
            while ((n = is.read(buf)) > 0) {
                String s = decode(buf, n);
                if (s.length() > 0 && listener != null) listener.onOut(s);
            }
        } catch (Throwable t) {
            // ignore
        }
        int code = -1;
        try {
            code = proc.waitFor();
        } catch (Throwable t) {
            // ignore
        }
        alive = false;
        if (listener != null) listener.onExit(code);
    }

    /** 合并上次残留，只解出完整的 UTF-8 序列。 */
    private String decode(byte[] buf, int n) {
        byte[] all;
        if (pending.length > 0) {
            all = new byte[pending.length + n];
            System.arraycopy(pending, 0, all, 0, pending.length);
            System.arraycopy(buf, 0, all, pending.length, n);
        } else {
            all = new byte[n];
            System.arraycopy(buf, 0, all, 0, n);
        }
        int cut = all.length;
        int back = 0;
        int i = all.length - 1;
        while (i >= 0 && back < 4) {
            int c = all[i] & 0xFF;
            if ((c & 0x80) == 0) break;
            if ((c & 0xC0) == 0xC0) {
                int need = ((c & 0xE0) == 0xC0) ? 2 : (((c & 0xF0) == 0xE0) ? 3 : 4);
                if (all.length - i < need) cut = i;
                break;
            }
            i--;
            back++;
        }
        if (cut < 0) cut = 0;
        byte[] rest;
        if (cut < all.length) {
            rest = new byte[all.length - cut];
            System.arraycopy(all, cut, rest, 0, rest.length);
        } else {
            rest = new byte[0];
        }
        pending = rest;
        if (cut == 0) return "";
        try {
            byte[] head = new byte[cut];
            System.arraycopy(all, 0, head, 0, cut);
            return new String(head, "UTF-8");
        } catch (Throwable t) {
            return "";
        }
    }

    public boolean alive() {
        return alive;
    }

    public boolean send(String line) {
        if (!alive || os == null) return false;
        try {
            os.write((line + "\n").getBytes("UTF-8"));
            os.flush();
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 发一个空行（回车确认）。 */
    public boolean sendEmpty() {
        return send("");
    }

    public void close() {
        alive = false;
        try {
            if (os != null) os.close();
        } catch (Throwable t) {
            // ignore
        }
        try {
            if (proc != null) proc.destroy();
        } catch (Throwable t) {
            // ignore
        }
    }
}
