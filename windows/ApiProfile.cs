using System;
using System.Collections;
using System.Collections.Generic;
using System.IO;
using System.Net;
using System.Text;
using System.Text.RegularExpressions;
using System.Web.Script.Serialization;

// The public fields are the versioned wire format shared with Android.
sealed class ApiProfile {
    public string format = "chat", url = "", model = "", auth = "auto", key = "", effort = "default";
    public bool exact, enabled;
    public static readonly string[] Formats = {"chat", "responses", "anthropic", "gemini"};
    public static readonly string[] Auth = {"auto", "bearer", "x-api-key", "api-key", "x-goog-api-key", "none"};
    public static readonly string[] Efforts = {"auto", "low", "medium", "high", "xhigh", "default"};
    public ApiProfile Copy() { return (ApiProfile)MemberwiseClone(); }
    public string Method() {
        return auth != "auto" ? auth : format == "anthropic" ? "x-api-key"
            : format == "gemini" ? "x-goog-api-key" : "bearer";
    }
    public string Endpoint(bool catalog) {
        if (Array.IndexOf(Formats, format) < 0 || Array.IndexOf(Auth, auth) < 0 || Array.IndexOf(Efforts, effort) < 0)
            throw new InvalidDataException("Проверьте формат, авторизацию и уровень мышления.");
        Uri uri;
        if (String.IsNullOrEmpty(url) || url.Length > 2048 ||
            url.Contains("\"") || !Regex.IsMatch(url, @"\Ahttps://[a-zA-Z0-9.\-\[\]:]+(?:/[!-$&-;=@-Z_a-z~]*)?(?:\?api-version=[a-zA-Z0-9._-]{1,64})?\z", RegexOptions.IgnoreCase)
            || !Uri.TryCreate(url, UriKind.Absolute, out uri) || uri.Scheme != "https" || uri.Port <= 0 ||
            !String.IsNullOrEmpty(uri.UserInfo) || !String.IsNullOrEmpty(uri.Fragment) ||
            Regex.IsMatch(url.Substring(8), @":(?=/|\?|$)|/\.\.?(?:/|\?|$)") || url.Substring(8).Contains("//"))
            throw new InvalidDataException("Введите прямой HTTPS-адрес API без ключа, пробелов и перенаправлений.");
        string origin = uri.GetLeftPart(UriPartial.Authority);
        string path = uri.AbsolutePath;
        if (!exact) {
            path = path.TrimEnd('/');
            if (path == "") path = format == "gemini" ? "/v1beta" : "/v1";
        }
        if (!catalog && (String.IsNullOrWhiteSpace(model) || model.Length > 256 ||
            Regex.IsMatch(model, @"[\p{Cc}\p{Cf}]")))
            throw new InvalidDataException("Выберите модель из списка или впишите ID.");
        const string endings = @"/(chat/completions|responses|messages|models/[^/]+:generateContent)\z";
        string root = Regex.Replace(path, endings, "");
        if (format == "gemini") {
            if (path.EndsWith("/models", StringComparison.Ordinal)) root = path.Substring(0, path.Length - 7);
            else if (path != root && !path.EndsWith(":generateContent", StringComparison.Ordinal))
                throw new InvalidDataException("Адрес не соответствует Gemini.");
            if (!catalog && !Regex.IsMatch(model, @"\A[A-Za-z0-9_-][A-Za-z0-9._-]{0,199}\z"))
                throw new InvalidDataException("Проверьте ID модели Gemini.");
            string generated = root + "/models/" + model + ":generateContent";
            if (exact && (catalog ? !path.EndsWith(":generateContent", StringComparison.Ordinal) : path != generated))
                throw new InvalidDataException("Имя модели должно совпадать с точным URL Gemini.");
            path = generated;
        } else if (!exact) {
            if (path.EndsWith("/models", StringComparison.Ordinal)) {
                path = path.Substring(0, path.Length - 7);
                root = path;
            }
            string op = format == "chat" ? "/chat/completions" : format == "responses" ? "/responses" : "/messages";
            if (path != root && !path.EndsWith(op, StringComparison.Ordinal))
                throw new InvalidDataException("Путь запроса не совпадает с форматом API.");
            path = root + op;
        } else if (catalog && root == path) {
            throw new InvalidDataException("Для нестандартного метода введите ID вручную или задайте базовый URL.");
        }
        return origin + (catalog ? root + "/models" : path) + uri.Query;
    }
    // Only a catalog choice can rewrite the method in an exact Gemini URL.
    public string ForModel(string id) {
        if (!exact || format != "gemini" || !Regex.IsMatch(id, @"\A[A-Za-z0-9_-][A-Za-z0-9._-]{0,199}\z"))
            return url;
        return Regex.Replace(url, @"/models/[A-Za-z0-9_.-]+:generateContent(?=\?|\z)",
            "/models/" + id + ":generateContent");
    }
    public void Validate(bool catalog, bool testing) {
        Endpoint(catalog);
        if (key == null || (Method() == "none" && key != "") ||
            ((testing || enabled || key.Length != 0) && Method() != "none" && !Regex.IsMatch(key, @"\A[!-~]{1,1024}\z")))
            throw new InvalidDataException("Укажите API-ключ без пробелов и префикса или выберите «Без ключа».");
    }
}

static class ProviderApi {
    static JavaScriptSerializer Json() {
        return new JavaScriptSerializer { MaxJsonLength = 2097152, RecursionLimit = 32 };
    }
    static object Get(object item, string key) {
        var map = item as IDictionary<string, object>;
        object result;
        return map != null && map.TryGetValue(key, out result) ? result : null;
    }
    static object First(object items) {
        var list = items as IList;
        return list == null || list.Count == 0 ? null : list[0];
    }
    internal static string Http(int code, string reason = "") {
        string hint;
        switch (code) {
        case 400: case 422: hint = "Проверьте модель, формат и уровень мышления."; break;
        case 401: hint = "Ключ не принят. Проверьте ключ и авторизацию."; break;
        case 402: hint = "Проверьте баланс."; break;
        case 403: hint = "Нет доступа к модели. Проверьте права ключа."; break;
        case 404: case 405: hint = "Путь API или модель не найдены. Для каталога можно ввести ID вручную."; break;
        case 408: case 504: hint = "Ответ модели не пришёл вовремя. Повторите позже."; break;
        case 429: hint = "Проверьте квоту и частоту запросов."; break;
        default: hint = code >= 300 && code < 400 ? "Перенаправление запрещено. Укажите конечный адрес."
                : "Сбой на стороне провайдера. Повторите позже."; break;
        }
        // Never include a provider's raw response. It may echo credentials or user text.
        switch (reason) {
        case "invalid_api_key": hint = "Провайдер отклонил API-ключ."; break;
        case "insufficient_quota": hint = "Исчерпана квота. Проверьте тариф и баланс."; break;
        case "model_not_found": hint = "Модель не найдена или недоступна для этого ключа."; break;
        case "unsupported_parameter": hint = "Неподдерживаемый параметр. Выберите уровень «Как у провайдера»."; break;
        }
        return "HTTP " + code + " · " + hint;
    }
    static string Reason(HttpWebResponse response) {
        try {
            using (var stream = response.GetResponseStream()) {
                byte[] bytes = new byte[16384];
                int size = 0, n;
                while (size < bytes.Length && (n = stream.Read(bytes, size, bytes.Length - size)) > 0) size += n;
                object error = Get(Decode(Encoding.UTF8.GetString(bytes, 0, size)), "error");
                return (Get(error, "code") ?? Get(error, "type")) as string;
            }
        } catch { return null; }
    }
    static object Send(ApiProfile p, bool catalog, string query) {
        p.Validate(catalog, true);
        string destination = p.Endpoint(catalog);
        if (query.Length > 0) destination += (destination.Contains("?") ? "&" : "?") + query;
        var request = (HttpWebRequest)WebRequest.Create(destination);
        request.AllowAutoRedirect = false;
        request.UseDefaultCredentials = false;
        request.Timeout = catalog ? 15000 : 60000;
        request.ReadWriteTimeout = request.Timeout;
        request.Method = catalog ? "GET" : "POST";
        request.Accept = "application/json";
        request.UserAgent = "JARVIS/" + UpdateFeed.Installed;
        request.CachePolicy = new System.Net.Cache.RequestCachePolicy(System.Net.Cache.RequestCacheLevel.NoCacheNoStore);
        string method = p.Method();
        if (method == "bearer") request.Headers["Authorization"] = "Bearer " + p.key;
        else if (method != "none") request.Headers[method] = p.key;
        if (p.format == "anthropic") request.Headers["anthropic-version"] = "2023-06-01";
        try {
            if (!catalog) {
                byte[] payload = Encoding.UTF8.GetBytes(Probe(p));
                request.ContentType = "application/json; charset=utf-8";
                request.ContentLength = payload.Length;
                using (var stream = request.GetRequestStream()) stream.Write(payload, 0, payload.Length);
            }
            using (var response = (HttpWebResponse)request.GetResponse()) {
                int status = (int)response.StatusCode;
                if (status < 200 || status >= 300) throw new InvalidDataException(Http(status));
                using (var stream = response.GetResponseStream())
                using (var data = new MemoryStream()) {
                    byte[] buffer = new byte[8192];
                    int read;
                    while ((read = stream.Read(buffer, 0, buffer.Length)) > 0) {
                        if (data.Length + read > (catalog ? 2097152 : 131072))
                            throw new InvalidDataException("Слишком большой ответ провайдера.");
                        data.Write(buffer, 0, read);
                    }
                    return Decode(Encoding.UTF8.GetString(data.ToArray()));
                }
            }
        } catch (WebException e) {
            using (var response = e.Response as HttpWebResponse) {
                if (response != null) throw new InvalidDataException(Http((int)response.StatusCode, Reason(response)));
            }
            string error;
            switch (e.Status) {
            case WebExceptionStatus.NameResolutionFailure: error = "DNS · Не найден сервер. Проверьте адрес API."; break;
            case WebExceptionStatus.SecureChannelFailure: case WebExceptionStatus.TrustFailure:
                error = "TLS · Проверьте сертификат сервера и дату Windows."; break;
            case WebExceptionStatus.Timeout: error = "Тайм-аут · Нет ответа от провайдера."; break;
            case WebExceptionStatus.ConnectFailure: error = "Не удалось подключиться. Проверьте порт и сеть."; break;
            default: error = "Ошибка соединения · " + e.Status; break;
            }
            throw new InvalidDataException(error);
        }
    }
    internal static object Decode(string raw) {
        try { return Json().DeserializeObject(raw); }
        catch { throw new InvalidDataException("Ответ не в формате JSON. Проверьте адрес и формат API."); }
    }
    internal static void Collect(ApiProfile p, object data, SortedSet<string> ids) {
        var list = (Get(data, "data") ?? Get(data, "models")) as IList;
        if (list == null) throw new InvalidDataException("У сервера нет каталога /models. Введите ID вручную.");
        foreach (object entry in list) {
            string id = (Get(entry, "id") ?? Get(entry, "name") ?? entry) as string;
            if (String.IsNullOrEmpty(id)) continue;
            var methods = Get(entry, "supportedGenerationMethods") as IList;
            if (methods != null && !methods.Contains("generateContent")) continue;
            if (p.format == "gemini") {
                id = Regex.Replace(id, "^models/", "");
                if (!Regex.IsMatch(id, @"\A[A-Za-z0-9_-][A-Za-z0-9._-]{0,199}\z")) continue;
            }
            if (Regex.IsMatch(id, @"\A[!-~]{1,256}\z")) ids.Add(id);
            if (ids.Count >= 3000) break;
        }
    }
    public static string[] Models(ApiProfile p) {
        var ids = new SortedSet<string>(StringComparer.Ordinal);
        string query = "";
        for (int page = 0; page < 10; page++) {
            object data = Send(p, true, query);
            Collect(p, data, ids);
            bool gemini = p.format == "gemini";
            if (ids.Count >= 3000 || (!gemini && !(p.format == "anthropic" && true.Equals(Get(data, "has_more"))))) break;
            string cursor = Get(data, gemini ? "nextPageToken" : "last_id") as string;
            if (String.IsNullOrEmpty(cursor) || cursor.Length > 2048) break;
            string next = (gemini ? "pageToken=" : "after_id=") + Uri.EscapeDataString(cursor);
            if (next == query) break;
            query = next;
        }
        if (ids.Count == 0) throw new InvalidDataException("Нет доступных моделей. Введите ID вручную.");
        return new List<string>(ids).ToArray();
    }
    internal static string Probe(ApiProfile p) {
        const string prompt = "Ответь ровно одним JSON без Markdown: {\"say\":\"На связи\",\"actions\":[]}";
        string effort = p.effort == "auto" ? "low" : p.effort;
        if (p.format == "gemini") return Json().Serialize(new {
            contents = new[] { new { role = "user", parts = new[] { new { text = prompt } } } }
        });
        var body = new Dictionary<string,object> { { "model", p.model } };
        if (p.format == "responses") {
            body["input"] = prompt;
            body["store"] = false;
            if (effort != "default") body["reasoning"] = new { effort = effort };
        } else {
            body["messages"] = new[] { new { role = "user", content = prompt } };
            if (p.format == "anthropic") body["max_tokens"] = 256;
            else if (effort != "default") body["reasoning_effort"] = effort;
        }
        return Json().Serialize(body);
    }
    // Accept compatible servers that omit finish metadata, as Android does.
    static void Finished(object item, string name, string expected) {
        var fields = item as IDictionary<string, object>;
        if (fields != null && fields.ContainsKey(name) && !expected.Equals(fields[name]))
            throw new InvalidDataException("Модель не завершила ответ. Выберите другую модель или проверьте лимиты.");
    }
    static string Parts(object content, string type) {
        var text = new StringBuilder();
        if (content is IList)
            foreach (object part in (IList)content) {
                if ("refusal".Equals(Get(part, "type")))
                    throw new InvalidDataException("Модель отклонила запрос.");
                if (!true.Equals(Get(part, "thought")) && (type == null || type.Equals(Get(part, "type"))))
                    text.Append(Get(part, "text") as string);
            }
        return text.ToString();
    }
    internal static void Check(ApiProfile p, object data) {
        string text;
        if (p.format == "chat") {
            object choice = First(Get(data, "choices")), message = Get(choice, "message");
            Finished(choice, "finish_reason", "stop");
            if (!String.IsNullOrEmpty(Get(message, "refusal") as string))
                throw new InvalidDataException("Модель отклонила запрос.");
            object content = Get(message, "content");
            text = content as string ?? Parts(content, "text");
        } else if (p.format == "anthropic") {
            Finished(data, "stop_reason", "end_turn");
            text = Parts(Get(data, "content"), "text");
        } else if (p.format == "gemini") {
            if (Get(Get(data, "promptFeedback"), "blockReason") != null)
                throw new InvalidDataException("Модель отклонила запрос.");
            object candidate = First(Get(data, "candidates"));
            Finished(candidate, "finishReason", "STOP");
            text = Parts(Get(Get(candidate, "content"), "parts"), null);
        } else {
            Finished(data, "status", "completed");
            text = Get(data, "output_text") as string;
            var output = Get(data, "output") as IList;
            if (String.IsNullOrWhiteSpace(text) && output != null)
                foreach (object item in output)
                    if ("message".Equals(Get(item, "type"))) {
                        Finished(item, "status", "completed");
                        text += Parts(Get(item, "content"), "output_text");
                    }
        }
        if (Get(data, "error") != null || String.IsNullOrWhiteSpace(text))
            throw new InvalidDataException("Нет текста ответа. Проверьте формат API и модель.");
        text = Regex.Replace(text.Trim(), @"^\x60{3}(json)?|\x60{3}$", "").Trim();
        var answer = Decode(text);
        if (String.IsNullOrWhiteSpace(Get(answer, "say") as string) || !(Get(answer, "actions") is IList))
            throw new InvalidDataException("Модель отвечает, но не вернула ожидаемые поля say и actions.");
    }
    public static void Test(ApiProfile p) { Check(p, Send(p, false, "")); }
}
