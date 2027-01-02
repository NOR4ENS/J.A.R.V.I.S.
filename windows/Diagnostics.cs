using System;
using System.Drawing;
using System.Management;
using System.Net;
using System.Net.NetworkInformation;
using System.Threading.Tasks;
using System.Windows.Forms;

partial class JarvisPC {
    readonly Button diagnosis = new JarvisButton();
    DateTime lastContact;

    static int NetworkCategory(int index) {
        using (var search = new ManagementObjectSearcher(@"root\StandardCimv2",
            "SELECT NetworkCategory FROM MSFT_NetConnectionProfile WHERE InterfaceIndex = " + index)) {
            search.Options.Timeout = TimeSpan.FromSeconds(4);
            using (var list = search.Get())
                foreach (ManagementObject profile in list)
                    using (profile) return Convert.ToInt32(profile["NetworkCategory"]);
        }
        return -1;
    }
    internal static bool ListsPort(string ports, int target) {
        if (String.IsNullOrEmpty(ports) || ports == "*") return true;
        foreach (string item in ports.Split(',')) {
            int low, high;
            string[] range = item.Trim().Split('-');
            if (!Int32.TryParse(range[0], out low)) continue;
            if (range.Length == 1 && low == target) return true;
            if (range.Length == 2 && Int32.TryParse(range[1], out high) && low <= target && target <= high)
                return true;
        }
        return false;
    }
    // Read-only hints. Group policy, address ranges, VPNs and third-party firewalls
    // can all change delivery. Only a signed packet from the phone confirms reachability.
    static string Firewall(int category, string executable) {
        if (category < 0 || category > 2) return "Профиль сети не определён. Проверьте брандмауэр Windows.";
        int profile = category == 0 ? 4 : category == 1 ? 2 : 1;
        string label = category == 0 ? "Общедоступная сеть" : category == 1 ? "Частная сеть" : "Сеть домена";
        try {
            dynamic policy = Activator.CreateInstance(Type.GetTypeFromProgID("HNetCfg.FwPolicy2", true));
            if (!policy.FirewallEnabled[profile]) return label + " · Брандмауэр Windows отключён.";
            bool allow = false;
            foreach (dynamic rule in policy.Rules) {
                if (!String.Equals((string)rule.ApplicationName, executable, StringComparison.OrdinalIgnoreCase)
                    || !rule.Enabled || rule.Direction != 1 || ((int)rule.Profiles & profile) == 0) continue;
                int protocol = rule.Protocol;
                if (protocol != 256 && (protocol != 17 || !ListsPort((string)rule.LocalPorts, 45173))) continue;
                if (rule.Action == 0) return label + " · Найдено правило блокировки UDP для этой копии.";
                if (rule.Action == 1) allow = true;
            }
            if (category == 0)
                return label + (allow ? " · Для EXE найдено разрешение UDP. " : ". ")
                    + "Используйте частный профиль только в доверенной домашней сети.";
            return label + (allow ? " · Для этого EXE найдено разрешение UDP. У правил могут быть дополнительные условия."
                : " · Отдельное разрешение UDP для этого EXE не найдено. Проверьте правила входящих подключений.");
        } catch { return label + " · Не удалось прочитать правила брандмауэра Windows."; }
    }
    internal static string InspectNetwork(IPAddress selected, string executable) {
        if (selected == null) return "Нет выбранного адреса. Подключите ПК к домашней сети и откройте список IPv4.";
        try {
            foreach (var nic in NetworkInterface.GetAllNetworkInterfaces()) {
                if (nic.OperationalStatus != OperationalStatus.Up) continue;
                var props = nic.GetIPProperties();
                foreach (var addr in props.UnicastAddresses) {
                    if (!addr.Address.Equals(selected)) continue;
                    string data = nic.Name + "  ·  " + selected + "  ·  маска " + addr.IPv4Mask;
                    int category = -1;
                    try { category = NetworkCategory(props.GetIPv4Properties().Index); } catch { }
                    return data + "\n\n" + Firewall(category, executable);
                }
            }
            return "У адаптера больше нет адреса " + selected + ". Остановите приём и выберите новый IPv4.";
        } catch { return "Не удалось прочитать параметры адаптера. Проверьте подключение в настройках Windows."; }
    }
    void DiagnoseNetwork() {
        IPAddress ip;
        IPAddress.TryParse(ips.SelectedItem as string, out ip);
        string exe = Application.ExecutablePath;
        bool listening = bound != null && bound.Equals(ip) && socket != null;
        using (var panel = new Form { Text = "Диагностика связи", BackColor = BG, ForeColor = Ink, ClientSize = new Size(604, 452),
                FormBorderStyle = FormBorderStyle.FixedDialog, MaximizeBox = false, MinimizeBox = false,
                StartPosition = FormStartPosition.CenterParent }) {
            Caption(panel, listening ? "UDP 45173  ·  Приём включён" : "UDP 45173  ·  Приём выключен",
                23, 14, 560, 40, 21, listening ? Accent : Red);
            Caption(panel, "Доверенных телефонов  ·  " + phones.Devices.Length +
                (lastContact == default(DateTime) ? "     /     В этом сеансе ещё нет связи" :
                "     /     Последний запрос  ·  " + lastContact.ToString("HH:mm:ss")), 23, 58, 557, 34, 15, Ink);
            var tile = Tile(panel, 22, 104, 560, 152);
            var data = Caption(tile, "Проверяю адаптер и брандмауэр Windows…", 19, 9, 522, 134, 15, Ink);
            data.AutoEllipsis = true;
            Caption(panel, !listening ? "Выберите адрес домашней сети и нажмите «Разрешить связь». Если порт занят, закройте другую копию Jarvis PC."
                : "На Android нажмите «ПК → Проверить связь». Сверьте IP. При тайм-ауте проверьте Wi-Fi, VPN и изоляцию клиентов на роутере. Разница во времени между устройствами не должна превышать 45 секунд.",
                23, 268, 555, 100, 15, Muted);
            var close = Btn(panel, new JarvisButton(), "Готово", 324, 387, 258, 44, true);
            close.DialogResult = DialogResult.OK;
            panel.CancelButton = close;
            panel.Shown += async (s,e) => {
                string details = await Task.Run(() => InspectNetwork(ip, exe));
                if (!panel.IsDisposed && panel.Visible) data.Text = details;
            };
            panel.ShowDialog(this);
        }
    }
}
