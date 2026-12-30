package com.pockethub.batchfreezer;

import java.io.BufferedReader;
import java.io.DataOutputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class RootHelper {
    private static final String MARKER = "__BF_CMD_DONE__";
    private static final Object SHELL_LOCK = new Object();
    private static Process persistentProc = null;
    private static DataOutputStream persistentOut = null;
    private static BufferedReader persistentIn = null;

    private RootHelper() {}

    private static boolean ensureShellLocked() {
        if (persistentProc != null && persistentOut != null && persistentIn != null) {
            try {
                persistentProc.exitValue();
                closeShellLocked();
            } catch (IllegalThreadStateException alive) {
                return true;
            }
        }
        try {
            persistentProc = Runtime.getRuntime().exec("su");
            persistentOut = new DataOutputStream(persistentProc.getOutputStream());
            persistentIn = new BufferedReader(new InputStreamReader(persistentProc.getInputStream()));
            return true;
        } catch (Throwable ignored) {
            closeShellLocked();
            return false;
        }
    }

    private static void closeShellLocked() {
        try { if (persistentIn != null) persistentIn.close(); } catch (Throwable ignored) {}
        try { if (persistentOut != null) persistentOut.close(); } catch (Throwable ignored) {}
        try { if (persistentProc != null) persistentProc.destroy(); } catch (Throwable ignored) {}
        persistentIn = null;
        persistentOut = null;
        persistentProc = null;
    }

    public static String exec(String command) {
        synchronized (SHELL_LOCK) {
            if (!ensureShellLocked()) return "";
            StringBuilder out = new StringBuilder();
            try {
                persistentOut.writeBytes(command + "\n");
                persistentOut.writeBytes("echo " + MARKER + "\n");
                persistentOut.flush();
                String line;
                while ((line = persistentIn.readLine()) != null) {
                    if (MARKER.equals(line.trim())) break;
                    out.append(line).append("\n");
                }
            } catch (Throwable ignored) {
                closeShellLocked();
                return execOneShot(command);
            }
            return out.toString().trim();
        }
    }

    private static String execOneShot(String command) {
        StringBuilder out = new StringBuilder();
        Process proc = null;
        DataOutputStream os = null;
        BufferedReader br = null;
        try {
            proc = Runtime.getRuntime().exec("su");
            os = new DataOutputStream(proc.getOutputStream());
            os.writeBytes(command + "\nexit\n");
            os.flush();
            br = new BufferedReader(new InputStreamReader(proc.getInputStream()));
            String line;
            while ((line = br.readLine()) != null) {
                out.append(line).append("\n");
            }
            proc.waitFor();
        } catch (Throwable ignored) {
        } finally {
            try { if (br != null) br.close(); } catch (Throwable ignored) {}
            try { if (os != null) os.close(); } catch (Throwable ignored) {}
            try { if (proc != null) proc.destroy(); } catch (Throwable ignored) {}
        }
        return out.toString().trim();
    }

    public static boolean hasRoot() {
        String id = exec("id");
        return id != null && id.contains("uid=0");
    }

    public static boolean execBatch(List<String> commands) {
        if (commands == null || commands.isEmpty()) return true;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < commands.size(); i++) {
            sb.append(commands.get(i)).append("; ");
        }
        exec(sb.toString());
        return true;
    }

    public static Set<String> getDisabledPackages() {
        Set<String> set = new HashSet<String>();
        String res = exec("pm list packages -d --user 0");
        if (res.length() == 0) {
            res = exec("pm list packages -d");
        }
        String[] lines = res.split("\n");
        for (int i = 0; i < lines.length; i++) {
            String l = lines[i].trim();
            if (l.startsWith("package:")) {
                String pkg = l.substring("package:".length()).trim();
                if (pkg.length() > 0) set.add(pkg);
            }
        }
        return set;
    }

    public static boolean freezePackages(List<String> pkgs) {
        List<String> cmds = new ArrayList<String>();
        for (int i = 0; i < pkgs.size(); i++) {
            String pkg = sanitizePkg(pkgs.get(i));
            if (pkg.length() > 0) {
                cmds.add("pm disable-user --user 0 " + pkg);
            }
        }
        return execBatch(cmds);
    }

    public static boolean unfreezePackages(List<String> pkgs) {
        List<String> cmds = new ArrayList<String>();
        for (int i = 0; i < pkgs.size(); i++) {
            String pkg = sanitizePkg(pkgs.get(i));
            if (pkg.length() > 0) {
                cmds.add("pm enable " + pkg);
            }
        }
        return execBatch(cmds);
    }

    public static boolean enableAndLaunchFast(String pkg, String componentShort) {
        String safePkg = sanitizePkg(pkg);
        if (safePkg.length() == 0) return false;
        String safeComp = sanitizeComponent(componentShort);
        if (safeComp.length() > 0) {
            // 单条常驻 Root 指令合并执行「解冻 + 直拉 Activity」，省去重启 su 和二次扫描包管理器的全部延迟
            exec("pm enable " + safePkg + " >/dev/null 2>&1; am start --user 0 -n " + safeComp + " >/dev/null 2>&1");
        } else {
            exec("pm enable " + safePkg + " >/dev/null 2>&1; monkey -p " + safePkg + " -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1");
        }
        return true;
    }

    public static boolean enableOnly(String pkg) {
        String safePkg = sanitizePkg(pkg);
        if (safePkg.length() == 0) return false;
        exec("pm enable " + safePkg + " >/dev/null 2>&1");
        return true;
    }

    private static String sanitizePkg(String pkg) {
        if (pkg == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < pkg.length(); i++) {
            char c = pkg.charAt(i);
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9') || c == '.' || c == '_') {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    private static String sanitizeComponent(String comp) {
        if (comp == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < comp.length(); i++) {
            char c = comp.charAt(i);
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9') || c == '.' || c == '_' || c == '/' || c == '$') {
                sb.append(c);
            }
        }
        String res = sb.toString();
        return res.contains("/") ? res : "";
    }
}
