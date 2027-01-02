package local.jarvis.app;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Arrays;
import java.util.Locale;

/** One validated destination shared by the settings test and the voice service. */
final class Provider {
    static final String CHAT = "chat", RESPONSES = "responses", ANTHROPIC = "anthropic", GEMINI = "gemini";
    static final String AUTO = "auto", BEARER = "bearer", X_API_KEY = "x-api-key", API_KEY = "api-key",
                        GOOGLE_KEY = "x-goog-api-key", NONE = "none";
    static final String[] FORMATS = {CHAT, RESPONSES, ANTHROPIC, GEMINI};
    static final String[] AUTH = {AUTO, BEARER, X_API_KEY, API_KEY, GOOGLE_KEY, NONE};
    final String format, url, model, authSetting, auth, endpoint, scope, credentialScope, modelsUrl;
    final boolean exact;

    private Provider(String format, String url, String model, String auth, boolean exact, String endpoint) {
        this.format = format;
        this.url = url;
        this.model = model;
        this.authSetting = auth;
        this.auth = AUTO.equals(auth) ? automaticAuth(format) : auth;
        this.exact = exact;
        this.endpoint = endpoint;
        // Keep the v0.4.x AAD for existing encrypted records. Reuse only within
        // the same provider, method, authorization and path, including API version.
        String path = endpoint.split("[?]", 2)[0];
        String suffix = endpoint.substring(path.length());
        String base = path.replaceFirst("/(chat/completions|responses|messages|models/[^/]+:generateContent)$", "");
        this.modelsUrl = path.equals(base) ? "" : base + "/models" + suffix;
        this.credentialScope = format + "\n" + this.auth + "\n"
            + (GEMINI.equals(format) ? base + suffix : endpoint) + "\n" + exact;
        this.scope = format + "\n" + this.auth + "\n" + url + "\n" + model + "\n" + exact;
    }

    // Only for recognizing credentials created by 0.4.1 and earlier, never a new user's configuration.
    static Provider defaults() {
        try {
            return create(RESPONSES, Brain.ENDPOINT, Brain.MODEL, BEARER);
        } catch (Brain.Failure e) {
            throw new IllegalStateException(e);
        }
    }

    static Provider create(String format, String url, String model, String auth) throws Brain.Failure {
        return create(format, url, model, auth, false);
    }

    static Provider forList(String format, String address, String auth, boolean exact) throws Brain.Failure {
        String id = "catalog";
        if (GEMINI.equals(format) && exact && address != null) {
            java.util.regex.Matcher m = java.util.regex.Pattern.compile(
                "/models/([A-Za-z0-9_.-]+):generateContent(?:[?].*)?$").matcher(address.trim());
            if (m.find()) id = m.group(1);
        }
        return create(format, address, id, auth, exact);
    }

    static String automaticAuth(String format) {
        return ANTHROPIC.equals(format) ? X_API_KEY : GEMINI.equals(format) ? GOOGLE_KEY : BEARER;
    }

    static boolean supportsEffort(String format) {
        return CHAT.equals(format) || RESPONSES.equals(format);
    }

    static Provider create(String format, String address, String id, String auth, boolean exact)
        throws Brain.Failure {
        if (!Arrays.asList(FORMATS).contains(format) || !Arrays.asList(AUTH).contains(auth))
            throw new Brain.Failure("Выберите формат API и способ авторизации.");
        String url = address == null ? "" : address.trim();
        String model = id == null ? "" : id.trim();
        if (url.isEmpty())
            throw new Brain.Failure("Введите адрес API.");
        if (url.length() > 2048 || !url.matches("[!-~]+") || url.contains("\\"))
            throw new Brain.Failure("Проверьте адрес API. В нём не должно быть пробелов.");
        URI uri;
        try {
            uri = new URI(url).parseServerAuthority();
        } catch (URISyntaxException bad) {
            throw new Brain.Failure("Проверьте адрес API. Пример — https://example.org/v1");
        }
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null
            || uri.getRawUserInfo() != null || uri.getRawFragment() != null
            || uri.getPort() == 0 || uri.getPort() > 65535 || uri.getRawAuthority().endsWith(":"))
            throw new Brain.Failure("Нужен адрес https:// без логина, пароля и фрагмента.");
        String query = uri.getRawQuery();
        if (query != null && !query.matches("api-version=[a-zA-Z0-9._-]{1,64}"))
            throw new Brain.Failure("Уберите параметры из адреса. Ключ вводится в отдельном поле.");
        String path = uri.getRawPath();
        if (path.contains("//") || path.contains("%") || !uri.normalize().getRawPath().equals(path)
            || path.matches(".*(?:^|/)\\.\\.?(/.*)?"))
            throw new Brain.Failure("Укажите прямой путь API без переходов между папками и кодирования.");
        if (model.isEmpty() || model.length() > 256 || model.matches("(?s).*?[\\p{Cc}\\p{Cf}].*"))
            throw new Brain.Failure("Введите идентификатор модели из кабинета провайдера.");
        String origin = "https://" + uri.getHost().toLowerCase(Locale.ROOT)
            + (uri.getPort() < 0 || uri.getPort() == 443 ? "" : ":" + uri.getPort());
        String suffix = query == null ? "" : "?" + query;
        String normalized = origin + path + suffix;
        if (!exact) {
            path = path.replaceFirst("/+$", "");
            if (path.isEmpty())
                path = GEMINI.equals(format) ? "/v1beta" : "/v1";
        }
        if (GEMINI.equals(format)) {
            if (!exact && path.matches(".*/(chat/completions|responses|messages)"))
                throw new Brain.Failure("Формат API не соответствует адресу запроса.");
            model = model.replaceFirst("^models/", "");
            if (!model.matches("[A-Za-z0-9_-][A-Za-z0-9._-]{0,199}"))
                throw new Brain.Failure("Укажите имя модели Gemini без URL и параметров.");
            // In the Gemini API the model is part of the request path, not the JSON body.
            if (exact && !path.endsWith("/models/" + model + ":generateContent"))
                throw new Brain.Failure("Имя модели Gemini должно совпадать с моделью в точном URL.");
            if (path.matches(".*/models/[^/]+:generateContent"))
                path = path.substring(0, path.lastIndexOf("/models/"));
            else if (path.endsWith("/models"))
                path = path.substring(0, path.length() - 7);
            path += "/models/" + model + ":generateContent";
            if (exact || normalized.contains(":generateContent"))
                normalized = origin + path + suffix;
        } else {
            String operation = CHAT.equals(format) ? "/chat/completions"
                : RESPONSES.equals(format) ? "/responses" : "/messages";
            if (!exact && path.endsWith("/models")) path = path.substring(0, path.length() - 7);
            if (!exact && !path.endsWith(operation)) {
                if (path.matches(".*/(chat/completions|responses|messages|[^/]+:generateContent)"))
                    throw new Brain.Failure("Формат API не соответствует адресу запроса.");
                path += operation;
            }
        }
        return new Provider(format, normalized, model, auth, exact, origin + path + suffix);
    }
}
