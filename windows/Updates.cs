using System;
using System.Diagnostics;
using System.Globalization;
using System.IO;
using System.Net;
using System.Net.Http;
using System.Text;
using System.Text.RegularExpressions;
using System.Threading.Tasks;
using System.Windows.Forms;

static class UpdateFeed {
    public const string Site = "https://nor4ens.github.io/J.A.R.V.I.S./";
    public static readonly Version Installed = new Version(typeof(JarvisPC).Assembly.GetName().Version.ToString(3));

    public static Version Parse(string text) {
        // Only a version is accepted. Never open a URL supplied by a response.
        if (!Regex.IsMatch(text, @"\A(?:0|[1-9][0-9]{0,3})(?:\.(?:0|[1-9][0-9]{0,3})){2}\n?\z"))
            throw new InvalidDataException("Некорректный номер версии.");
        return new Version(text.TrimEnd('\n'));
    }

    public static async Task<Version> Fetch() {
        using (var handler = new HttpClientHandler { AllowAutoRedirect = false, UseCookies = false, UseDefaultCredentials = false })
        using (var client = new HttpClient(handler) { Timeout = TimeSpan.FromSeconds(8), MaxResponseContentBufferSize = 32 }) {
            client.DefaultRequestHeaders.CacheControl = new System.Net.Http.Headers.CacheControlHeaderValue { NoCache = true };
            using (var response = await client.GetAsync(Site + "version.txt").ConfigureAwait(false)) {
                if (response.StatusCode != HttpStatusCode.OK) throw new HttpRequestException();
                var bytes = await response.Content.ReadAsByteArrayAsync().ConfigureAwait(false);
                return Parse(Encoding.ASCII.GetString(bytes));
            }
        }
    }
}

// Only the local preference, last attempt and last valid result are persisted.
sealed class UpdateSettings {
    public bool Automatic = true;
    public DateTime LastAttempt;
    public Version Latest;
    public bool Available { get { return Latest != null && Latest > UpdateFeed.Installed; } }

    public bool Due(DateTime now) {
        return Automatic && (now < LastAttempt || now - LastAttempt >= TimeSpan.FromDays(1));
    }
    public static UpdateSettings Load(string path) {
        var settings = new UpdateSettings();
        try {
            var lines = File.ReadAllLines(path);
            settings.Automatic = lines.Length > 0 && lines[0] == "on";
            long ticks;
            if (lines.Length == 3 && long.TryParse(lines[1], NumberStyles.None, CultureInfo.InvariantCulture, out ticks)
                    && ticks <= DateTime.MaxValue.Ticks) {
                settings.LastAttempt = new DateTime(ticks, DateTimeKind.Utc);
                if (lines[2] != "") settings.Latest = UpdateFeed.Parse(lines[2]);
            }
        } catch (FileNotFoundException) {
            // First launch.
        } catch (InvalidDataException) {
            // Ignore a corrupt cached version without changing the preference.
        } catch (IOException) { settings.Automatic = false; }
        catch (UnauthorizedAccessException) { settings.Automatic = false; }
        return settings;
    }
    public bool Save(string path) {
        try {
            string tmp = path + ".new";
            File.WriteAllLines(tmp, new[] { Automatic ? "on" : "off",
                LastAttempt.Ticks.ToString(CultureInfo.InvariantCulture), Latest == null ? "" : Latest.ToString() });
            if (File.Exists(path)) File.Replace(tmp, path, null);
            else File.Move(tmp, path);
            return true;
        } catch (IOException) { return false; }
        catch (UnauthorizedAccessException) { return false; }
    }
}

partial class JarvisPC {
    readonly Func<Task<Version>> fetchUpdate;
    readonly Action<Version> notifyUpdate;
    readonly Timer updateTimer = new Timer { Interval = 15 * 60 * 1000 };
    readonly string updatePath = Path.Combine(folderPath, "updates.txt");
    readonly CheckBox autoUpdates = new CheckBox { Text = "Проверять автоматически раз в сутки" };
    readonly Button checkUpdates = new JarvisButton(), downloadUpdate = new JarvisButton(), updateBadge = new JarvisButton();
    UpdateSettings updates;
    Label updateStatus;
    bool checking, manualCheck;

    void BuildUpdates(Panel rail) {
        updates = UpdateSettings.Load(updatePath);
        var card = Tile(pages[2], 0, 270, 684, 180);
        Caption(card, "Обновления   ·   Jarvis PC " + UpdateFeed.Installed, 22, 12, 620, 31, 19, Ink);
        updateStatus = Caption(card, "", 22, 47, 638, 30, 14, Muted);
        Btn(card, checkUpdates, "Проверить обновления", 22, 86, 272, 44, false).Click += (s, e) => CheckUpdates(true);
        Btn(card, downloadUpdate, "Скачать с сайта", 306, 86, 356, 44, true).Click += (s, e) => {
            try { Process.Start(new ProcessStartInfo(UpdateFeed.Site) { UseShellExecute = true }); }
            catch { UpdateMessage("Откройте в браузере " + UpdateFeed.Site, Red); }
        };
        Btn(rail, updateBadge, "", 16, 368, 164, 44, true).Click += (s, e) => ShowUpdates(false);
        autoUpdates.Checked = updates.Automatic;
        Add(card, autoUpdates, 22, 137, 638, 32);
        autoUpdates.CheckedChanged += (s, e) => {
            updates.Automatic = autoUpdates.Checked;
            SaveUpdates();
            if (updates.Automatic) CheckUpdates(false);
        };
        RenderUpdate(false);
    }

    void SaveUpdates() {
        if (!updates.Save(updatePath))
            UpdateMessage("Не удалось записать updates.txt. Изменения действуют до выхода.", Red);
    }

    void UpdateMessage(string message, System.Drawing.Color color) {
        updateStatus.Text = message;
        updateStatus.ForeColor = color;
    }

    void RenderUpdate(bool fresh) {
        downloadUpdate.Visible = updateBadge.Visible = updates.Available;
        if (updates.Available) {
            updateBadge.Text = "Обновить до " + updates.Latest;
            UpdateMessage("Доступна версия " + updates.Latest + ". Скачайте её и установите вручную.", Accent);
        } else if (fresh) UpdateMessage("Установлена актуальная версия.", Accent);
        else UpdateMessage("Проверка на сайте проекта. Установка вручную.", Muted);
    }

    public void ShowUpdates(bool checkNow) {
        if (!CanHide || closed) return;
        ShowPanel();
        SelectPage(2);
        if (checkNow) CheckUpdates(true);
    }

    void StartUpdateChecks() {
        if (closed || quitting) return;
        updateTimer.Tick += (s, e) => CheckUpdates(false);
        updateTimer.Start();
        CheckUpdates(false);
    }

    async void CheckUpdates(bool manual) {
        if (closed || quitting) return;
        if (checking) {
            manualCheck |= manual;
            return;
        }
        DateTime now = DateTime.UtcNow;
        if (!manual && !updates.Due(now)) return;
        checking = true;
        manualCheck = manual;
        checkUpdates.Enabled = false;
        UpdateMessage("Проверяю обновления…", Muted);
        // Save before connecting so repeated offline launches also respect the limit.
        updates.LastAttempt = now;
        SaveUpdates();
        try {
            Version latest = await fetchUpdate();
            if (closed || quitting || (!manualCheck && !updates.Automatic)) return;
            bool changed = latest != updates.Latest;
            updates.Latest = latest;
            RenderUpdate(true);
            SaveUpdates();
            if (!manualCheck && changed && updates.Available && left == 0)
                notifyUpdate(latest);
        } catch (Exception) {
            if (!closed && !quitting && (manualCheck || updates.Automatic))
                UpdateMessage("Не удалось проверить обновления. Проверьте интернет и повторите попытку.", Red);
        } finally {
            checking = false;
            if (!closed && !quitting) {
                if (!manualCheck && !updates.Automatic) RenderUpdate(false);
                checkUpdates.Enabled = true;
            }
        }
    }
}
