using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.IO;
using System.Runtime.InteropServices;
using System.Runtime.InteropServices.ComTypes;
using System.Security.Cryptography;
using System.Text;
using System.Text.RegularExpressions;
using System.Windows.Forms;

// Local, opt-in discovery. A phone receives display names and opaque IDs only.
// Never resolve or execute a shortcut. Only its plain EXE target is eligible.
sealed class ProgramDiscovery {
    readonly string[] roots, menus;
    readonly Func<IEnumerable<string>> windows;
    public ProgramDiscovery() : this(new[] {
        Environment.GetFolderPath(Environment.SpecialFolder.ProgramFiles),
        Environment.GetFolderPath(Environment.SpecialFolder.ProgramFilesX86),
        Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "Programs")
    }, new[] {
        Environment.GetFolderPath(Environment.SpecialFolder.Programs),
        Environment.GetFolderPath(Environment.SpecialFolder.CommonPrograms)
    }, ProgramWindows.VisibleImages) { }
    internal ProgramDiscovery(string[] roots, string[] menus, Func<IEnumerable<string>> windows) {
        this.roots = roots;
        this.menus = menus;
        this.windows = windows;
    }

    static readonly Regex service = new Regex(
        @"(?:unins|install|setup|repair|updat|upgrade|unwise|helper|crash|service|maintenance|diagnostic|удал|установ|обновл)" +
        @"|^(?:cmd|conhost|powershell(?:_ise)?|pwsh|wscript|cscript|mshta|msiexec|reg(?:edit|svr32)?|rundll32|runas|schtasks|shutdown|taskkill|taskmgr|mmc|control|explorer|jarvispc|windowsterminal|wt|wsl|bash|sh|zsh|fish|git-bash|git-cmd|node(?:js)?|npm|npx|python[\d.w]*|pyw?|perl|rubyw?|php|javaw?|javacpl|jshell|dotnet|msbuild|csc|vbc|autohotkey.*|autoit.*|cmdkey|curl|wget|ssh|telnet|ftp|private_browsing|unlocker)$",
        RegexOptions.IgnoreCase | RegexOptions.CultureInvariant);
    static readonly Regex unsafeFolder = new Regex(
        @"\\(?:WindowsApps|ModifiableWindowsApps|Common Files|WindowsPowerShell|PowerShell|Windows Kits|Windows Defender|Windows NT|Windows Security|Microsoft Update Health Tools|Installer|Uninstall|Temp|Cache)\\",
        RegexOptions.IgnoreCase | RegexOptions.CultureInvariant);

    internal static string Id(string path) {
        using (var hash = SHA256.Create()) {
            byte[] bytes = hash.ComputeHash(Encoding.UTF8.GetBytes(Path.GetFullPath(path).ToUpperInvariant()));
            return "a" + BitConverter.ToString(bytes, 0, 8).Replace("-", "").Substring(0, 15).ToLowerInvariant();
        }
    }
    static bool Fixed(string path) {
        return !String.IsNullOrEmpty(path) && Regex.IsMatch(path, @"\A[A-Za-z]:\\") &&
            path.IndexOf(':', 2) == -1 && new DriveInfo(path.Substring(0, 3)).DriveType == DriveType.Fixed;
    }
    static bool Plain(string path) {
        return (File.GetAttributes(path) & FileAttributes.ReparsePoint) == 0;
    }
    internal bool Allowed(string path) {
        try {
            if (!Fixed(path) || !path.EndsWith(".exe", StringComparison.OrdinalIgnoreCase) ||
                path != Path.GetFullPath(path) || Regex.IsMatch(path, @"~\d|[. ]\\") ||
                service.IsMatch(Path.GetFileNameWithoutExtension(path)) ||
                String.Equals(path, Application.ExecutablePath, StringComparison.OrdinalIgnoreCase)) return false;
            string root = Array.Find(roots, folder => !String.IsNullOrEmpty(folder) &&
                path.StartsWith(folder + "\\", StringComparison.OrdinalIgnoreCase));
            if (root == null || unsafeFolder.IsMatch(path.Substring(root.Length)) || !File.Exists(path))
                return false;
            for (string part = path; part != null; part = Path.GetDirectoryName(part))
                if (!Plain(part)) return false;
            return true;
        } catch (Exception) { return false; }
    }

    [ComImport, Guid("00021401-0000-0000-C000-000000000046")]
    class ShellLink { }
    [ComImport, Guid("000214F9-0000-0000-C000-000000000046"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    interface IShellLinkW {
        [PreserveSig] int GetPath([Out, MarshalAs(UnmanagedType.LPWStr)] StringBuilder path,
                                  int length, IntPtr findData, uint flags);
    }
    static string Target(string file) {
        // MS-SHLLINK LinkFlags: skip arguments, advertised MSI shortcuts and RunAs.
        const uint HasArguments = 0x20, HasDarwinId = 0x1000, RunAsUser = 0x2000, RawPath = 4;
        using (var input = new BinaryReader(File.OpenRead(file))) {
            if (input.BaseStream.Length < 76 || input.BaseStream.Length > 1024 * 1024 ||
                input.ReadUInt32() != 76) return null;
            input.BaseStream.Position = 20;
            if ((input.ReadUInt32() & (HasArguments | HasDarwinId | RunAsUser)) != 0) return null;
            var link = new ShellLink();
            try {
                ((IPersistFile)link).Load(file, 0);
                var path = new StringBuilder(1024);
                return ((IShellLinkW)link).GetPath(path, path.Capacity, IntPtr.Zero, RawPath) == 0
                    ? path.ToString() : null;
            } finally { Marshal.FinalReleaseComObject(link); }
        }
    }

    // Some Start menu shortcuts point to a launcher which exits as soon as
    // the editor opens. Keep launching that target, but identify its window
    // by the same product's original image in the same installation.
    internal string WindowImage(string path) {
        const string suffix = "-launcher.exe";
        if (!path.EndsWith(suffix, StringComparison.OrdinalIgnoreCase)) return path;
        string image = path.Substring(0, path.Length - suffix.Length) + ".exe";
        if (!Allowed(image)) return path;
        var launcher = FileVersionInfo.GetVersionInfo(path);
        var app = FileVersionInfo.GetVersionInfo(image);
        return String.Equals(launcher.OriginalFilename, Path.GetFileName(image), StringComparison.OrdinalIgnoreCase) &&
            !String.IsNullOrWhiteSpace(app.ProductName) && launcher.ProductName == app.ProductName &&
            !String.IsNullOrWhiteSpace(app.CompanyName) && launcher.CompanyName == app.CompanyName &&
            !String.IsNullOrWhiteSpace(app.ProductVersion) && launcher.ProductVersion == app.ProductVersion
            ? image : path;
    }

    void Add(Dictionary<string, Programs.Entry> found, string path, string label) {
        if (String.IsNullOrEmpty(path) || found.ContainsKey(path) || !Allowed(path)) return;
        if (String.IsNullOrWhiteSpace(label)) {
            label = FileVersionInfo.GetVersionInfo(path).ProductName;
            if (String.IsNullOrWhiteSpace(label)) label = Path.GetFileNameWithoutExtension(path);
        }
        label = Regex.Replace(label, @"[^\p{L}\p{N} ._+()&-]", " ");
        label = Regex.Replace(label, @"\s+", " ").Trim();
        if (!Regex.IsMatch(label, @"[\p{L}\p{N}]") || service.IsMatch(label)) return;
        string image = WindowImage(path);
        if (!found.ContainsKey(image))
            found[image] = new Programs.Entry(Id(image), label.Substring(0, Math.Min(label.Length, 48)).TrimEnd(),
                                              path, false, image);
    }

    internal List<Programs.Entry> Scan() {
        var found = new Dictionary<string, Programs.Entry>(StringComparer.OrdinalIgnoreCase);
        var folders = new Queue<string>();
        foreach (string dir in menus)
            if (Fixed(dir)) folders.Enqueue(dir);
        // Skip junctions, inaccessible folders and broken links independently.
        int budget = 4096;
        while (folders.Count != 0 && budget > 0) {
            string dir = folders.Dequeue();
            try {
                if (!Plain(dir)) continue;
                foreach (string path in Directory.EnumerateFileSystemEntries(dir)) {
                    if (--budget < 0) break;
                    try {
                        if (!Plain(path)) continue;
                        if (Directory.Exists(path)) folders.Enqueue(path);
                        else if (path.EndsWith(".lnk", StringComparison.OrdinalIgnoreCase))
                            Add(found, Target(path), Path.GetFileNameWithoutExtension(path));
                    } catch (Exception) { }
                }
            } catch (Exception) { }
        }
        try {
            foreach (string image in windows()) {
                try { Add(found, image, null); } catch (Exception) { }
            }
        } catch (Exception) { }
        var entries = new List<Programs.Entry>(found.Values);
        entries.Sort((x,y) => {
            int byName = StringComparer.OrdinalIgnoreCase.Compare(x.Name, y.Name);
            return byName != 0 ? byName : StringComparer.Ordinal.Compare(x.Id, y.Id);
        });
        return entries;
    }
}
