package com.filebox.lite;

import android.os.Handler;
import android.os.Looper;

import java.io.InputStream;
import java.io.OutputStream;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 常驻 shell（su 或 sh），支持 cd 保持、实时输出与退出码回传。 */
public class TerminalShell {

    public interface Listener {
        void onText(String s);
        void onDone(int id, int code);
        void onDead();
    }

    private static final Pattern MARK = Pattern.compile("__FB_END_(\\d+)_(\\d+)__");
    private static final String MARK_HEAD = "__FB_END_";

    private Process proc;
    private OutputStream os;
    private Thread reader;
    private volatile boolean running = false;
    private int seq = 0;
    private final StringBuilder pending = new StringBuilder();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private Listener listener;
    public String mode = "sh";

    public TerminalShell(String mode) {
        this.mode = mode == null ? "sh" : mode;
    }

    public void setListener(Listener l) {
        this.listener = l;
    }

    public boolean start() {
        try {
            proc = new ProcessBuilder(mode).redirectErrorStream(true).start();
            os = proc.getOutputStream();
            running = true;
            reader = new Thread(new Runnable() {
                public void run() {
                    byte[] buf = new byte[4096];
                    try {
                        InputStream is = proc.getInputStream();
                        int n;
                        while ((n = is.read(buf)) > 0) {
                            handle(new String(buf, 0, n, "UTF-8"));
                        }
                    } catch (Throwable t) {
                        // ignore
                    }
                    running = false;
                    ui.post(new Runnable() {
                        public void run() {
                            if (listener != null) listener.onDead();
                        }
                    });
                }
            });
            reader.setDaemon(true);
            reader.start();
            return true;
        } catch (Throwable t) {
            running = false;
            return false;
        }
    }

    public boolean isRunning() {
        return running;
    }

    public synchronized int send(String cmd) {
        if (!running || os == null) return -1;
        seq++;
        int id = seq;
        try {
            os.write((cmd + "\n").getBytes("UTF-8"));
            os.write(("echo __FB_END_" + id + "_$?__\n").getBytes("UTF-8"));
            os.flush();
        } catch (Throwable t) {
            running = false;
            return -1;
        }
        return id;
    }

    private void handle(String chunk) {
        synchronized (pending) {
            pending.append(chunk);
            while (true) {
                Matcher m = MARK.matcher(pending);
                if (!m.find()) break;
                String before = pending.substring(0, m.start());
                final int id = Integer.parseInt(m.group(1));
                final int code = Integer.parseInt(m.group(2));
                pending.delete(0, m.end());
                flush(before);
                ui.post(new Runnable() {
                    public void run() {
                        if (listener != null) listener.onDone(id, code);
                    }
                });
            }
            // 只保留可能是「半个结束标记」的尾巴，其余立刻推给界面，保证实时输出
            int keep = 0;
            int maxK = Math.min(pending.length(), 24);
            for (int k = maxK; k > 0; k--) {
                String tail = pending.substring(pending.length() - k);
                if (MARK_HEAD.startsWith(tail) || tail.matches("__FB_END_\\d*_?\\d*_?_?")) {
                    keep = k;
                    break;
                }
            }
            if (pending.length() > keep) {
                String out = pending.substring(0, pending.length() - keep);
                pending.delete(0, pending.length() - keep);
                flush(out);
            }
        }
    }

    private void flush(final String s) {
        if (s == null || s.length() == 0) return;
        ui.post(new Runnable() {
            public void run() {
                if (listener != null) listener.onText(s);
            }
        });
    }

    public void close() {
        running = false;
        try {
            if (os != null) {
                os.write("exit\n".getBytes("UTF-8"));
                os.flush();
            }
        } catch (Throwable t) {
            // ignore
        }
        try {
            if (proc != null) proc.destroy();
        } catch (Throwable t) {
            // ignore
        }
        os = null;
        proc = null;
    }
}
