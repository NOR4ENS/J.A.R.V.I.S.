using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.IO;
using System.Runtime.InteropServices;
using System.Text;
using Microsoft.Win32.SafeHandles;

// A close request is the window's ordinary X button. The application can ask
// to save or decline it. Never kill a process or close the foreground window.
static class ProgramWindows {
    const uint WM_CLOSE = 0x0010, GW_OWNER = 4, PROCESS_QUERY_LIMITED_INFORMATION = 0x1000;
    const int DWMWA_CLOAKED = 14;
    delegate bool WindowCallback(IntPtr window, IntPtr parameter);
    [DllImport("user32.dll")]
    static extern bool EnumWindows(WindowCallback callback, IntPtr parameter);
    [DllImport("user32.dll")]
    static extern IntPtr GetWindow(IntPtr window, uint command);
    [DllImport("user32.dll")]
    static extern bool IsWindowVisible(IntPtr window);
    [DllImport("user32.dll")]
    static extern bool IsWindowEnabled(IntPtr window);
    [DllImport("user32.dll")]
    static extern uint GetWindowThreadProcessId(IntPtr window, out int pid);
    [DllImport("dwmapi.dll")]
    static extern int DwmGetWindowAttribute(IntPtr window, int attribute, out int value, int size);
    [DllImport("user32.dll", CharSet = CharSet.Unicode)]
    static extern bool PostMessage(IntPtr window, uint message, IntPtr wParam, IntPtr lParam);
    [DllImport("kernel32.dll")]
    static extern SafeProcessHandle OpenProcess(uint access, bool inherit, int pid);
    [DllImport("kernel32.dll", CharSet = CharSet.Unicode)]
    static extern bool QueryFullProcessImageName(SafeProcessHandle process, uint flags, StringBuilder file,
                                                 ref int length);

    static bool MainWindow(IntPtr window) {
        return IsWindowVisible(window) && GetWindow(window, GW_OWNER) == IntPtr.Zero;
    }
    static string Image(int pid) {
        using (var process = OpenProcess(PROCESS_QUERY_LIMITED_INFORMATION, false, pid)) {
            int length = 32768;
            var path = new StringBuilder(length);
            return !process.IsInvalid && QueryFullProcessImageName(process, 0, path, ref length)
                ? path.ToString() : null;
        }
    }
    // Only collect executable paths, never window titles, document names or arguments.
    internal static IEnumerable<string> VisibleImages() {
        var owners = new HashSet<int>();
        EnumWindows((window, unused) => {
            int pid, cloaked;
            if (MainWindow(window) && IsWindowEnabled(window) &&
                DwmGetWindowAttribute(window, DWMWA_CLOAKED, out cloaked, sizeof(int)) == 0 && cloaked == 0 &&
                GetWindowThreadProcessId(window, out pid) != 0)
                owners.Add(pid);
            return owners.Count < 256;
        }, IntPtr.Zero);
        foreach (int pid in owners) {
            string path = Image(pid);
            if (path != null) yield return path;
        }
    }
    internal static string RequestClose(string file) {
        try {
            var candidates = new HashSet<int>();
            foreach (var process in Process.GetProcessesByName(Path.GetFileNameWithoutExtension(file)))
                using (process) candidates.Add(process.Id);
            if (candidates.Count == 0) return "NOTRUNNING";
            var windows = new List<IntPtr>();
            if (!EnumWindows((window, unused) => {
                int pid;
                if (GetWindowThreadProcessId(window, out pid) != 0 && candidates.Contains(pid) &&
                    MainWindow(window))
                    windows.Add(window);
                return true;
            }, IntPtr.Zero)) return "UNAVAILABLE";
            // One Electron process may own several independent editor windows.
            IntPtr target = IntPtr.Zero;
            int owner = 0;
            foreach (var window in windows) {
                int pid;
                if (GetWindowThreadProcessId(window, out pid) == 0 || !candidates.Contains(pid))
                    return "UNAVAILABLE";
                string path = Image(pid);
                if (path == null) return "UNAVAILABLE";
                if (!String.Equals(file, path, StringComparison.OrdinalIgnoreCase)) continue;
                if (target != IntPtr.Zero) return "AMBIGUOUS";
                target = window;
                owner = pid;
            }
            if (target == IntPtr.Zero) return "NOTRUNNING";
            int current, cloaked;
            if (!MainWindow(target) || !IsWindowEnabled(target) ||
                DwmGetWindowAttribute(target, DWMWA_CLOAKED, out cloaked, sizeof(int)) != 0 || cloaked != 0 ||
                GetWindowThreadProcessId(target, out current) == 0 || current != owner ||
                !String.Equals(file, Image(current), StringComparison.OrdinalIgnoreCase))
                return "UNAVAILABLE";
            return PostMessage(target, WM_CLOSE, IntPtr.Zero, IntPtr.Zero) ? "OK" : "UNAVAILABLE";
        } catch (Exception) {
            return "UNAVAILABLE";
        }
    }
}
