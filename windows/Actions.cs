using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Globalization;
using System.IO;
using System.Runtime.InteropServices;
using System.Text;
using System.Text.RegularExpressions;

// Only semantic verbs cross the LAN. Never accept a URL, executable, command line or absolute path.
sealed class PcAction {
    public readonly string Kind, Arg;
    PcAction(string kind, string argument) {
        Kind = kind;
        Arg = argument;
    }
    public static PcAction Parse(string wire) {
        if (String.IsNullOrEmpty(wire) || wire.Length > 900)
            return null;
        string[] p = wire.Split(':');
        if (p.Length < 2 || p.Length > 3 || p[0] != "DO")
            return null;
        string arg = "";
        if (p.Length == 3) {
            if (!Regex.IsMatch(p[2], @"\A[A-Za-z0-9_-]{1,860}\z"))
                return null;
            try {
                string encoded = p[2].Replace('-', '+').Replace('_', '/');
                byte[] bytes = Convert.FromBase64String(encoded.PadRight((encoded.Length + 3) / 4 * 4, '='));
                if (Convert.ToBase64String(bytes).TrimEnd('=') != encoded)
                    return null;
                arg = new UTF8Encoding(false, true).GetString(bytes);
            } catch (FormatException) {
                return null;
            } catch (DecoderFallbackException) {
                return null;
            }
            if (arg.Trim() != arg || Regex.IsMatch(arg, @"[\p{Cc}\p{Cf}]"))
                return null;
        }
        switch (p[1]) {
        case "drive":
            if (!Regex.IsMatch(arg, @"\A[A-Z]\z"))
                return null;
            break;
        case "folder":
            if (!Regex.IsMatch(arg, @"\A[\p{L}\p{M}0-9][\p{L}\p{M} 0-9_.()'-]{0,79}\z") ||
                arg.EndsWith(".") ||
                Regex.IsMatch(arg, @"\A(?:CON|PRN|AUX|NUL|COM[0-9]|LPT[0-9])(?:\.|\z)",
                              RegexOptions.IgnoreCase))
                return null;
            break;
        case "youtube_search":
        case "youtube_play":
            if (arg.Length < 1 || arg.Length > 160)
                return null;
            break;
        case "youtube_seek":
            int sec;
            if (!Regex.IsMatch(arg, @"\A-?[1-9][0-9]{0,3}\z") ||
                !Int32.TryParse(arg, NumberStyles.AllowLeadingSign, CultureInfo.InvariantCulture, out sec) ||
                Math.Abs(sec) > 3600)
                return null;
            break;
        case "files":
        case "browser":
        case "back":
        case "desktop":
        case "downloads":
        case "documents":
        case "pictures":
        case "show_desktop":
        case "youtube":
        case "youtube_pause":
        case "youtube_resume":
        case "youtube_next":
        case "youtube_fullscreen":
        case "youtube_exit_fullscreen":
        case "media_toggle":
        case "media_next":
        case "media_prev":
        case "volume_up":
        case "volume_down":
        case "volume_mute":
            if (p.Length != 2)
                return null;
            break;
        default:
            return null;
        }
        return new PcAction(p[1], arg);
    }
    public string YoutubeUrl() {
        if (Kind == "youtube")
            return "https://www.youtube.com/";
        if (Kind == "youtube_search" || Kind == "youtube_play")
            return "https://www.youtube.com/results?search_query=" + Uri.EscapeDataString(Arg);
        return null;
    }
}

sealed class DesktopActions {
    readonly Programs apps;
    readonly List<string> history = new List<string>();
    string current;
    [DllImport("user32.dll")]
    static extern void keybd_event(byte vk, byte scan, uint flags, UIntPtr extra);
    [DllImport("shell32.dll")]
    static extern int SHGetKnownFolderPath(ref Guid id, uint flags, IntPtr token, out IntPtr path);
    static readonly Dictionary<string, byte> Media =
        new Dictionary<string, byte> { { "media_toggle", 0xb3 }, { "media_next", 0xb0 },
                                       { "media_prev", 0xb1 },   { "volume_up", 0xaf },
                                       { "volume_down", 0xae },  { "volume_mute", 0xad } };
    public DesktopActions(Programs programs) {
        apps = programs;
    }
    static string Downloads() {
        Guid id = new Guid("374DE290-123F-4565-9164-39C4925E467B");
        IntPtr path;
        if (SHGetKnownFolderPath(ref id, 0, IntPtr.Zero, out path) != 0)
            return Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.UserProfile),
                                "Downloads");
        try {
            return Marshal.PtrToStringUni(path);
        } finally {
            Marshal.FreeCoTaskMem(path);
        }
    }
    public static string Resolve(PcAction action, string previous) {
        switch (action.Kind) {
        case "drive":
            return action.Arg + @":\";
        case "desktop":
            return Environment.GetFolderPath(Environment.SpecialFolder.DesktopDirectory);
        case "documents":
            return Environment.GetFolderPath(Environment.SpecialFolder.MyDocuments);
        case "pictures":
            return Environment.GetFolderPath(Environment.SpecialFolder.MyPictures);
        case "downloads":
            return Downloads();
        case "folder":
            if (String.IsNullOrEmpty(previous))
                previous = Environment.GetFolderPath(Environment.SpecialFolder.UserProfile);
            string child = Path.GetFullPath(Path.Combine(previous, action.Arg));
            if (!String.Equals(Path.GetDirectoryName(child).TrimEnd('\\'), previous.TrimEnd('\\'),
                               StringComparison.OrdinalIgnoreCase))
                return null;
            return child;
        default:
            return null;
        }
    }
    public static bool AllowedFolder(string path) {
        try {
            if (String.IsNullOrEmpty(path) || !Regex.IsMatch(path, @"\A[A-Za-z]:\\") ||
                !Directory.Exists(path))
                return false;
            DriveType type = new DriveInfo(path.Substring(0, 1)).DriveType;
            if (type != DriveType.Fixed && type != DriveType.Removable && type != DriveType.Ram)
                return false;
            for (DirectoryInfo folder = new DirectoryInfo(path); folder != null; folder = folder.Parent)
                if ((folder.Attributes & FileAttributes.ReparsePoint) != 0)
                    return false;
            return true;
        } catch {
            return false;
        }
    }
    static bool OpenFolder(string dir) {
        // Use Explorer explicitly. A folder may have a different file association on this computer.
        if (!AllowedFolder(dir))
            return false;
        var start = new ProcessStartInfo(
            Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.Windows), "explorer.exe"),
            dir.Length == 3 ? dir : "\"" + dir.TrimEnd('\\') + "\"") { UseShellExecute = false };
        using (var process = Process.Start(start)) return process != null;
    }
    public string Run(PcAction action) {
        try {
            if (action == null)
                return "UNAVAILABLE";
            string verb = action.Kind;
            if (verb == "browser" || verb == "files") {
                if (!apps.Launch(verb))
                    return "UNAVAILABLE";
                if (verb == "files") {
                    history.Clear();
                    current = Environment.GetFolderPath(Environment.SpecialFolder.UserProfile);
                }
                return "OK";
            }
            if (verb.StartsWith("youtube", StringComparison.Ordinal)) {
                if (!apps.Enabled("browser"))
                    return "UNAVAILABLE";
                return apps.Browser.Youtube(action);
            }
            if (verb == "show_desktop") {
                Type type = Type.GetTypeFromProgID("Shell.Application");
                dynamic shell = Activator.CreateInstance(type);
                try {
                    shell.MinimizeAll();
                } finally {
                    Marshal.FinalReleaseComObject(shell);
                }
                return "OK";
            }
            byte key;
            if (Media.TryGetValue(verb, out key)) {
                keybd_event(key, 0, 1, UIntPtr.Zero);
                keybd_event(key, 0, 3, UIntPtr.Zero);
                return "OK";
            }
            if (!apps.Enabled("files"))
                return "UNAVAILABLE";
            if (verb == "back") {
                if (history.Count == 0)
                    return "MISSING";
                string previous = history[history.Count - 1];
                if (!OpenFolder(previous))
                    return "MISSING";
                current = previous;
                history.RemoveAt(history.Count - 1);
                return "OK";
            }
            string path = Resolve(action, current);
            if (!OpenFolder(path))
                return "MISSING";
            if (current != null && !String.Equals(current, path, StringComparison.OrdinalIgnoreCase)) {
                history.Add(current);
                if (history.Count > 32)
                    history.RemoveAt(0);
            }
            current = path;
            return "OK";
        } catch {
            return "UNAVAILABLE";
        }
    }
}
