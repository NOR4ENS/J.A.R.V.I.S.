using System;
using System.IO;
using System.Runtime.InteropServices;
using System.Security.Principal;
using System.Windows.Forms;
using Microsoft.Win32;

static class SignIn {
    const string RunKey = @"Software\Microsoft\Windows\CurrentVersion\Run";
    const string Arguments = "--startup";
    const int InteractiveToken = 3, LogonTrigger = 9, ExecAction = 0;

    static string Command {
        get { return "\"" + Application.ExecutablePath + "\" " + Arguments; }
    }

    static bool MatchesRun(RegistryKey key, string name) {
        return key != null && String.Equals(key.GetValue(name, null, RegistryValueOptions.DoNotExpandEnvironmentNames)
                                                as string, Command, StringComparison.OrdinalIgnoreCase);
    }

    static bool SameUser(string user, SecurityIdentifier sid) {
        // The scheduler can return a local account name even when we supplied a SID.
        if (String.IsNullOrEmpty(user))
            return false;
        if (String.Equals(user, sid.Value, StringComparison.OrdinalIgnoreCase))
            return true;
        try {
            return sid.Equals(new NTAccount(user).Translate(typeof(SecurityIdentifier)));
        } catch (IdentityNotMappedException) {
            return false;
        }
    }

    static bool MatchesTask(dynamic task, string name, SecurityIdentifier sid) {
        dynamic def = task.Definition;
        if (def.RegistrationInfo.Source != name || def.Actions.Count != 1 || def.Triggers.Count != 1 ||
            def.Principal.LogonType != InteractiveToken || def.Principal.RunLevel != 0 ||
            !SameUser((string)def.Principal.UserId, sid))
            return false;
        dynamic action = def.Actions[1], trigger = def.Triggers[1];
        return action.Type == ExecAction && trigger.Type == LogonTrigger &&
               SameUser((string)trigger.UserId, sid) &&
               String.Equals((string)action.Path, Application.ExecutablePath, StringComparison.OrdinalIgnoreCase) &&
               action.Arguments == Arguments;
    }

    // Only migrate our own legacy 0.4.1 task for this account and executable.
    static bool Legacy(string name, bool remove) {
        SecurityIdentifier sid;
        using (var identity = WindowsIdentity.GetCurrent())
            sid = identity.User;
        string taskName = name + " - " + sid.Value;
        dynamic service = Activator.CreateInstance(Type.GetTypeFromProgID("Schedule.Service", true));
        service.Connect();
        dynamic root = service.GetFolder(@"\");
        dynamic task = null;
        try {
            task = root.GetTask(taskName);
        } catch (FileNotFoundException) {
            // No task has been registered for this user.
        }
        if (task == null || !MatchesTask(task, name, sid))
            return false;
        bool enabled = task.Enabled;
        if (remove)
            root.DeleteTask(taskName, 0);
        return enabled;
    }

    public static bool DisabledByWindows(string name) {
        // Read only. Never override a choice made in Task Manager.
        using (var key = Registry.CurrentUser.OpenSubKey(
                   @"Software\Microsoft\Windows\CurrentVersion\Explorer\StartupApproved\Run")) {
            byte[] flags = key == null ? null : key.GetValue(name) as byte[];
            return flags != null && flags.Length > 0 && (flags[0] == 3 || flags[0] == 7);
        }
    }

    public static bool Enabled(string name) {
        using (var key = Registry.CurrentUser.OpenSubKey(RunKey))
            return MatchesRun(key, name);
    }

    public static bool Migrate(string name) {
        try {
            if (Legacy(name, false))
                Set(name, true);
        } catch (COMException) {
            // Task Scheduler is optional for new installations.
        } catch (UnauthorizedAccessException) {
        }
        return Enabled(name);
    }

    public static void Set(string name, bool enable) {
        using (var key = Registry.CurrentUser.CreateSubKey(RunKey)) {
            bool ours = MatchesRun(key, name);
            if (enable && !ours) {
                if (key.GetValue(name) != null)
                    throw new InvalidOperationException("Автозапуск уже настроен для другой копии. Отключите его там.");
                if (Command.Length > 260)
                    throw new InvalidOperationException("Переместите EXE в папку с более коротким путём.");
                key.SetValue(name, Command, RegistryValueKind.String);
            }
            try {
                // A missing scheduler must not prevent ordinary Run registration.
                bool exists = false;
                try {
                    exists = Legacy(name, false);
                } catch (COMException) {
                } catch (UnauthorizedAccessException) {
                }
                if (exists)
                    Legacy(name, true);
                if (!enable && ours)
                    key.DeleteValue(name, false);
            } catch {
                if (enable && !ours && MatchesRun(key, name))
                    key.DeleteValue(name, false);
                throw;
            }
        }
    }
}
