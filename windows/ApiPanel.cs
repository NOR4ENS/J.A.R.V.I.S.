using System;
using System.Collections.Generic;
using System.Drawing;
using System.IO;
using System.Windows.Forms;
using System.Threading.Tasks;

partial class JarvisPC {
    readonly ProfileSync profiles;
    readonly TextBox apiAddress = new TextBox(), apiKey = new TextBox { UseSystemPasswordChar = true };
    readonly ComboBox selectFormat = Choice(), selectAuth = Choice(), selectLevel = Choice(), sharePhone = Choice(),
                      apiModel = new ComboBox { DropDownStyle = ComboBoxStyle.DropDown };
    readonly CheckBox precise = new CheckBox { Text = "Точный URL" },
                      aiOn = new CheckBox { Text = "Включить ИИ на телефоне" };
    readonly Button revealApi = new JarvisButton(), apiTest = new JarvisButton(), getModels = new JarvisButton(),
                    apiSave = new JarvisButton(), apiClear = new JarvisButton(), reload = new JarvisButton();
    readonly HashSet<string> verified = new HashSet<string>();
    Label syncReceipt;
    void RefreshReceipt() {
        syncReceipt.Text = edited ? "Изменения ещё не сохранены"
            : profiles.Phone == "" ? "Обмен выключен"
            : profiles.Confirmed ? "Сохранено на телефоне" : "Жду подтверждения телефона";
        syncReceipt.ForeColor = !edited && profiles.Confirmed ? Accent : Muted;
    }
    string SyncInstructions() {
        string action = profiles.Profile == null ? "Отправить настройки телефона" : "Использовать настройки ПК";
        return "На Android 0.5.1 или новее откройте «Настройки → Синхронизация API → " + action + "» для первого обмена.";
    }
    bool filling, edited, contacting;
    string loadedRevision;
    DateTime maskAt;
    int draft;
    static ComboBox Choice() { return new ComboBox { DropDownStyle = ComboBoxStyle.DropDownList }; }
    void MaskApi() {
        apiKey.UseSystemPasswordChar = true;
        revealApi.Text = "Показать ключ";
    }
    void PhoneChoices() {
        bool prev = filling;
        filling = true;
        var wanted = sharePhone.SelectedItem as TrustedPhones.Phone;
        sharePhone.Items.Clear();
        sharePhone.Items.Add("Не передавать");
        sharePhone.SelectedIndex = 0;
        foreach (var item in phones.Devices) {
            sharePhone.Items.Add(item);
            if (edited ? wanted == item : item.Id == profiles.Phone) sharePhone.SelectedItem = item;
        }
        filling = prev;
    }
    void LoadProfile() {
        filling = true;
        draft++;
        var p = profiles.Profile ?? new ApiProfile();
        loadedRevision = profiles.Revision;
        apiModel.Items.Clear();
        verified.Clear();
        selectFormat.SelectedIndex = Array.IndexOf(ApiProfile.Formats, p.format);
        selectAuth.SelectedIndex = Array.IndexOf(ApiProfile.Auth, p.auth);
        selectLevel.SelectedIndex = Array.IndexOf(ApiProfile.Efforts, p.effort);
        apiAddress.Text = p.url;
        apiModel.Text = p.model;
        apiKey.Text = p.key;
        precise.Checked = p.exact;
        aiOn.Checked = p.enabled;
        MaskApi();
        edited = false;
        PhoneChoices();
        filling = false;
        RefreshApi();
    }
    void RefreshApi() {
        RefreshReceipt();
        apiKey.Enabled = revealApi.Enabled = selectAuth.SelectedIndex != 5;
        selectLevel.Enabled = selectFormat.SelectedIndex < 2;
        apiTest.Enabled = getModels.Enabled = !contacting;
        apiTest.Text = verified.Contains(apiModel.Text.Trim()) ? "✓  Проверена" : "Проверить";
        reload.Text = loadedRevision != profiles.Revision ? "Загрузить с ПК" : "Отменить правки";
        reload.Enabled = edited || loadedRevision != profiles.Revision;
        apiClear.Enabled = profiles.Profile != null && profiles.Profile.key.Length > 0;
    }
    void ProfileChanged() {
        if (!edited) LoadProfile();
        else RefreshApi();
        if (left == 0 && tab == 1)
            status.Text = edited ? "Телефон изменил профиль. Ваш черновик сохранён в окне. Нажмите «Загрузить с ПК» для обновления."
                                 : "Настройки обновлены с телефона. Ключ сохранён в защищённом хранилище Windows.";
    }
    ApiProfile ReadForm() {
        string model = apiModel.Text.Trim();
        if (selectFormat.SelectedIndex == 3 && model.StartsWith("models/", StringComparison.Ordinal))
            model = model.Substring(7);
        return new ApiProfile {
            format = ApiProfile.Formats[selectFormat.SelectedIndex],
            auth = ApiProfile.Auth[selectAuth.SelectedIndex],
            url = apiAddress.Text.Trim(), model = model, enabled = aiOn.Checked, exact = precise.Checked,
            key = selectAuth.SelectedIndex == 5 ? "" : apiKey.Text.Trim(),
            effort = ApiProfile.Efforts[selectLevel.SelectedIndex]
        };
    }
    void SelectCatalogModel(string id) {
        var p = ReadForm();
        string next = p.ForModel(id);
        if (next != p.url) {
            filling = true;
            apiAddress.Text = next;
            filling = false;
        }
        apiModel.Text = id;
        apiModel.SelectionStart = id.Length;
        RefreshApi();
    }
    void PickModel(string[] ids) {
        int forDraft = draft;
        using (var picker = new Form { Text = "Модели провайдера", ClientSize = new Size(570, 477),
                FormBorderStyle = FormBorderStyle.FixedDialog, MinimizeBox = false, MaximizeBox = false,
                BackColor = BG, ForeColor = Ink, Font = Face(14, false), StartPosition = FormStartPosition.CenterParent }) {
            Caption(picker, "Поиск по ID модели", 20, 9, 510, 32, 18, Ink);
            var query = new TextBox();
            Field(picker, query, 20, 49, 530);
            var tested = Add(picker, new CheckBox { Text = "Только проверенные в этом окне", Enabled = verified.Count > 0 },
                20, 87, 305, 33);
            var count = Caption(picker, "", 333, 87, 217, 33, 14, Muted);
            count.TextAlign = ContentAlignment.MiddleRight;
            var rows = Add(picker, new ListBox { BackColor = Card, ForeColor = Ink, Font = Face(16,false),
                BorderStyle = BorderStyle.None, IntegralHeight = false, HorizontalScrollbar = true }, 20, 124, 530, 265);
            var cancelPick = Btn(picker, new JarvisButton(), "Закрыть", 20, 411, 210, 45, false);
            cancelPick.DialogResult = DialogResult.Cancel;
            var use = Btn(picker, new JarvisButton(), "Выбрать модель", 247, 411, 303, 45, true);
            picker.CancelButton = cancelPick;
            picker.AcceptButton = use;
            var matches = new List<string>();
            Action update = () => {
                string term = query.Text.Trim();
                rows.BeginUpdate();
                rows.Items.Clear();
                matches.Clear();
                foreach (string id in ids) {
                    bool ok = verified.Contains(id);
                    if ((!ok && tested.Checked) || id.IndexOf(term, StringComparison.OrdinalIgnoreCase) < 0) continue;
                    matches.Add(id);
                    rows.Items.Add((ok ? "✓   " : "     ") + id);
                }
                use.Enabled = matches.Count > 0;
                count.Text = use.Enabled ? "Найдено  ·  " + matches.Count : "Ничего не найдено";
                if (use.Enabled) rows.SelectedIndex = Math.Max(0, matches.IndexOf(apiModel.Text));
                rows.EndUpdate();
            };
            query.TextChanged += (s,e) => update();
            tested.CheckedChanged += (s,e) => update();
            rows.DoubleClick += (s,e) => use.PerformClick();
            use.Click += (s,e) => {
                if (rows.SelectedIndex < 0) return;
                if (forDraft == draft) {
                    SelectCatalogModel(matches[rows.SelectedIndex]);
                    status.Text = "Модель выбрана. «Проверить» отправит один запрос без истории. Для применения нажмите «Сохранить».";
                } else status.Text = "Профиль изменился. Загрузите модели заново.";
                picker.Close();
            };
            picker.Shown += (s,e) => query.Focus();
            update();
            picker.ShowDialog(this);
        }
    }
    void SaveProfile(bool clear) {
        try {
            // A modal confirmation pumps messages, including edits from the phone.
            string expected = loadedRevision;
            var p = clear ? profiles.Profile : ReadForm();
            var phone = sharePhone.SelectedItem as TrustedPhones.Phone;
            string share = clear ? profiles.Phone : phone == null ? "" : phone.Id;
            if (clear) {
                if (p == null || MessageBox.Show(this, "Отключить ИИ и удалить ключ? Изменение получит и синхронизируемый телефон.",
                    "Удалить ключ", MessageBoxButtons.YesNo, MessageBoxIcon.Question, MessageBoxDefaultButton.Button2) != DialogResult.Yes) return;
                p.key = "";
                p.enabled = false;
            } else if (!p.enabled && p.url == "" && p.model == "" && p.key == "") {
                if (profiles.Profile != null && MessageBox.Show(this, "Удалить весь профиль, включая ключ? Изменение затронет синхронизируемый телефон.",
                    "Пустой профиль", MessageBoxButtons.YesNo, MessageBoxIcon.Question, MessageBoxDefaultButton.Button2) != DialogResult.Yes) return;
                p = null;
            } else p.Validate(false, false);
            if (share != "" && profiles.Phone != share && MessageBox.Show(this,
                "Разрешить «" + phone + "» получать и изменять профиль, включая API-ключ и провайдера? На телефоне выберите исходные настройки.",
                "Синхронизация API", MessageBoxButtons.YesNo, MessageBoxIcon.Question,
                MessageBoxDefaultButton.Button2) != DialogResult.Yes) return;
            profiles.Save(p, share, expected);
            LoadProfile();
            status.Text = share == "" ? "Сохранено только на ПК. Для обмена выберите телефон в списке и снова нажмите «Сохранить»."
                : profiles.Confirmed ? "Профиль сохранён на обоих устройствах."
                : "Сохранено на ПК. " + SyncInstructions();
        } catch (InvalidDataException e) { status.Text = e.Message; }
        catch { status.Text = "Ошибка сохранения. Проверьте хранилище Windows и доступ к папке JarvisPublic."; }
    }
    async void QueryApi(bool catalog) {
        if (contacting) return;
        var p = ReadForm();
        int request = draft;
        try {
            p.Validate(catalog, true);
            MaskApi();
            contacting = true;
            RefreshApi();
            status.Text = catalog ? "Запрашиваю список моделей…" : "Проверяю ответ модели…";
            var sw = System.Diagnostics.Stopwatch.StartNew();
            if (catalog) {
                string[] ids = await Task.Run(() => ProviderApi.Models(p));
                if (closed || draft != request || tab != 1) return;
                filling = true;
                apiModel.BeginUpdate();
                apiModel.Items.Clear();
                apiModel.Items.AddRange(ids);
                apiModel.Text = p.model;
                apiModel.EndUpdate();
                filling = false;
                status.Text = "В каталоге " + ids.Length + ". Проверка выбранной модели выполняется отдельно.";
                PickModel(ids);
            } else {
                verified.Remove(p.model);
                await Task.Run(() => ProviderApi.Test(p));
                if (closed || draft != request || tab != 1) return;
                verified.Add(p.model);
                status.Text = "Модель проверена  ·  " + sw.ElapsedMilliseconds + " мс. Для применения нажмите «Сохранить».";
            }
        } catch (InvalidDataException e) {
            if (!closed && tab == 1 && request == draft)
                status.Text = (catalog ? "GET /models · " : "") + e.Message;
        } catch {
            if (!closed && tab == 1 && request == draft) status.Text = "Не удалось завершить запрос. Проверьте сеть и формат ответа.";
        } finally {
            contacting = false;
            if (!closed) RefreshApi();
        }
    }
    void BuildApiPage() {
        var body = Tile(pages[1], 0, 0, 684, 450);
        Caption(body, "Адрес API  ·  HTTPS", 20, 10, 405, 24, 13, Muted);
        Add(body, precise, 410, 9, 155, 24);
        Field(body, apiAddress, 20, 38, 644);
        Caption(body, "Формат", 20, 76, 219, 23, 13, Muted);
        Caption(body, "Авторизация", 266, 76, 170, 23, 13, Muted);
        Caption(body, "Уровень мышления", 465, 76, 195, 23, 13, Muted);
        Field(body, selectFormat, 20, 101, 230);
        Field(body, selectAuth, 266, 101, 183);
        Field(body, selectLevel, 465, 101, 199);
        selectFormat.Items.AddRange(new[] { "Chat Completions", "Responses", "Anthropic Messages", "Gemini" });
        selectAuth.Items.AddRange(new[] { "Автоматически", "Bearer", "x-api-key", "api-key", "x-goog-api-key", "Без ключа" });
        selectLevel.Items.AddRange(new[] { "Автоматически", "low", "medium", "high", "xhigh", "Как у провайдера" });
        Caption(body, "API-ключ", 20, 139, 410, 22, 13, Muted);
        Field(body, apiKey, 20, 165, 464);
        apiKey.MaxLength = 1024;
        apiAddress.MaxLength = 2048;
        apiModel.MaxLength = 256;
        Btn(body, revealApi, "Показать ключ", 496, 163, 168, 36, false);
        revealApi.Click += (s,e) => {
            if (!apiKey.UseSystemPasswordChar) MaskApi();
            else {
                apiKey.UseSystemPasswordChar = false;
                revealApi.Text = "Скрыть ключ";
                maskAt = DateTime.UtcNow.AddSeconds(30);
            }
        };
        Caption(body, "Модель  ·  выберите из списка или введите ID", 20, 204, 620, 24, 13, Muted);
        Field(body, apiModel, 20, 231, 352);
        apiModel.DropDownWidth = 490;
        apiModel.SelectionChangeCommitted += (s,e) => {
            if (apiModel.SelectedItem != null) SelectCatalogModel((string)apiModel.SelectedItem);
        };
        apiModel.AutoCompleteMode = AutoCompleteMode.SuggestAppend;
        apiModel.AutoCompleteSource = AutoCompleteSource.ListItems;
        Btn(body, getModels, "Загрузить модели", 384, 229, 153, 36, false);
        Btn(body, apiTest, "Проверить", 546, 229, 118, 36, false);
        getModels.Click += (s,e) => QueryApi(true);
        apiTest.Click += (s,e) => QueryApi(false);
        Caption(body, "Синхронизация с телефоном", 20, 274, 355, 24, 13, Muted);
        syncReceipt = Caption(body, "", 370, 274, 294, 24, 13, Muted);
        syncReceipt.TextAlign = ContentAlignment.MiddleRight;
        Field(body, sharePhone, 20, 301, 350);
        Add(body, aiOn, 390, 301, 267, 31);
        Caption(body, "Проверка и вопросы могут быть платными. Провайдер получает текст и контекст.", 20, 343, 647, 30, 14, Muted);
        Btn(body, apiClear, "Удалить ключ", 20, 387, 151, 43, false).ForeColor = Red;
        Btn(body, reload, "Отменить правки", 183, 387, 178, 43, false);
        Btn(body, apiSave, "Сохранить", 384, 387, 280, 43, true);
        apiSave.Click += (s,e) => SaveProfile(false);
        apiClear.Click += (s,e) => SaveProfile(true);
        reload.Click += (s,e) => { LoadProfile(); status.Text = "Открыты последние сохранённые настройки."; };
        EventHandler change = (s,e) => {
            if (filling) return;
            draft++;
            edited = true;
            bool moved = s == selectFormat || s == selectAuth || s == precise || s == apiAddress;
            if (moved || s == apiKey) {
                filling = true;
                if (moved) {
                    MaskApi();
                    apiKey.Clear();
                }
                string id = apiModel.Text;
                apiModel.Items.Clear();
                apiModel.Text = id;
                filling = false;
            }
            if (s != apiModel && s != aiOn && s != sharePhone) verified.Clear();
            RefreshApi();
            if (tab == 1) status.Text = "Есть несохранённые изменения. Проверка не меняет сохранённый профиль.";
        };
        apiAddress.TextChanged += change;
        apiModel.TextChanged += change;
        apiKey.TextChanged += change;
        aiOn.CheckedChanged += change;
        precise.CheckedChanged += change;
        foreach (var c in new[] { selectAuth, selectLevel, selectFormat, sharePhone }) c.SelectedIndexChanged += change;
        LoadProfile();
    }
}
