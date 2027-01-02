using System;
using System.IO;
using System.Runtime.InteropServices;
using System.Security.Principal;
using System.Windows.Forms;
using Microsoft.Win32;

static class SignIn {
    const string RunKey = @"Software\Microsoft\Windows\CurrentVersion\Run";
    const string Arguments = "--startup";
    const int CreateOnly = 2, InteractiveToken = 3, LogonTrigger = 9, ExecAction = 0;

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

    // null queries the existing entry without writing anything.
    static bool Schedule(string name, bool? enable) {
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
        if (task != null) {
            if (!MatchesTask(task, name, sid)) {
                if (enable == true)
                    throw new InvalidOperationException("Имя задания автозапуска уже занято другой программой.");
                return false;
            }
            if (enable == false) {
                root.DeleteTask(taskName, 0);
                return false;
            }
            if (enable == true && !task.Enabled)
                task.Enabled = true;
            return task.Enabled;
        }
        if (enable != true)
            return false;

        dynamic def = service.NewTask(0);
        def.RegistrationInfo.Source = name;
        def.RegistrationInfo.Description = "Запускает J.A.R.V.I.S. в трее при входе в Windows.";
        def.Principal.UserId = sid.Value;
        def.Principal.LogonType = InteractiveToken;
        def.Principal.RunLevel = 0; // Least privilege.
        def.Settings.Hidden = false;
        def.Settings.ExecutionTimeLimit = "PT0S";
        def.Settings.DisallowStartIfOnBatteries = false;
        def.Settings.StopIfGoingOnBatteries = false;
        dynamic trigger = def.Triggers.Create(LogonTrigger);
        trigger.UserId = sid.Value;
        trigger.Delay = "PT0S";
        dynamic action = def.Actions.Create(ExecAction);
        action.Path = Application.ExecutablePath;
        action.Arguments = Arguments;
        root.RegisterTaskDefinition(taskName, def, CreateOnly, sid.Value, null, InteractiveToken, null);
        return true;
    }

    static bool TrySchedule(string name, bool? enable) {
        try {
            return Schedule(name, enable);
        } catch (UnauthorizedAccessException) {
        } catch (COMException) {
        } catch (IOException) {
        }
        return false;
    }

    public static bool Enabled(string name) {
        using (var key = Registry.CurrentUser.OpenSubKey(RunKey))
            return MatchesRun(key, name) || TrySchedule(name, null);
    }

    public static bool Set(string name, bool enable) {
        bool oldRun;
        using (var key = Registry.CurrentUser.OpenSubKey(RunKey))
            oldRun = MatchesRun(key, name);

        // Obtain write access before migrating so a read-only Run key cannot leave two starts.
        using (var old = oldRun ? Registry.CurrentUser.OpenSubKey(RunKey, true) : null) {
            if (!enable) {
                if (oldRun)
                    TrySchedule(name, false);
                else
                    Schedule(name, false);
                if (MatchesRun(old, name))
                    old.DeleteValue(name, false);
                return false;
            }
            if (TrySchedule(name, true)) {
                if (MatchesRun(old, name))
                    old.DeleteValue(name, false);
                return true;
            }
        }

        // Standard per-user fallback if local policy disallows scheduling.
        using (var key = Registry.CurrentUser.CreateSubKey(RunKey)) {
            if (MatchesRun(key, name))
                return false;
            if (key.GetValue(name) != null)
                throw new InvalidOperationException("Имя записи автозапуска уже занято другой программой.");
            key.SetValue(name, Command, RegistryValueKind.String);
        }
        return false;
    }
}
