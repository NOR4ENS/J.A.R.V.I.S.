package local.jarvis.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import org.json.JSONObject;

// The phone initiates every exchange. Only an explicit choice of initial
// direction authorizes this particular pairing for subsequent background sync.
final class ProfileSync {
    static final int AUTO = 0, PULL = 1, PUSH = 2;
    private static final AtomicBoolean busy = new AtomicBoolean();
    static volatile String last = "";
    private static volatile long next;
    private static int generation;

    // A destructive choice is valid only for the two copies the user reviewed.
    static final class Deletion extends Exception {
        final int mode;
        final String binding, stamp, revision;
        Deletion(int mode, String binding, String stamp, String revision) {
            super(mode == PULL ? "На ПК профиль удалён. Удалить профиль и ключ на телефоне?"
                               : "На телефоне профиль удалён. Удалить профиль и ключ на ПК?");
            this.mode = mode;
            this.binding = binding;
            this.stamp = stamp;
            this.revision = revision;
        }
    }

    static void stop(Context c) {
        synchronized (CloudPrefs.class) {
            generation++;
            new CloudPrefs(c).disconnect();
            last = "";
        }
    }
    static void start(Context context, int mode, Consumer<String> result) {
        start(context, mode, null, result == null ? null : (message, deletion) -> result.accept(message));
    }
    static void start(Context context, int mode, Deletion confirmed, BiConsumer<String, Deletion> result) {
        Context app = context.getApplicationContext();
        CloudPrefs vault = new CloudPrefs(app);
        if (mode == AUTO && (!vault.syncing() || (result == null && SystemClock.elapsedRealtime() < next))) return;
        if (!busy.compareAndSet(false, true)) {
            if (result != null) new Handler(Looper.getMainLooper()).post(() ->
                result.accept("Обмен уже идёт. Повторите через несколько секунд.", null));
            return;
        }
        final int ticket;
        synchronized (CloudPrefs.class) { ticket = generation; }
        new Thread(() -> {
            String message;
            Deletion request = null;
            try {
                message = exchange(app.getSharedPreferences("jarvis", 0), vault, mode, ticket, confirmed);
            } catch (Deletion e) {
                request = e;
                message = "Для удаления профиля нужно подтверждение.";
            } catch (Brain.Failure e) {
                message = e.getMessage();
            } catch (java.net.SocketTimeoutException e) {
                message = "Нет ответа от синхронизации. Проверьте связь и обновите Jarvis PC до версии 0.5 или новее.";
            } catch (java.io.IOException e) {
                message = Link.explain(e);
            } catch (Exception e) {
                message = "Не удалось проверить или сохранить профиль. Проверьте привязку и хранилище ключей.";
            } finally {
                next = SystemClock.elapsedRealtime() + 6500;
                busy.set(false);
            }
            final String feedback = message;
            synchronized (CloudPrefs.class) {
                if (ticket != generation) return;
                last = feedback;
            }
            final Deletion deletion = request;
            if (result != null) new Handler(Looper.getMainLooper()).post(() -> result.accept(feedback, deletion));
        }, "JarvisSync").start();
    }
    private static JSONObject send(String ip, String secret, JSONObject request) throws Exception {
        JSONObject response = new JSONObject(Link.secure(ip, secret, request.toString()));
        switch (response.getString("state")) {
            case "DENIED": throw new Brain.Failure("На ПК откройте «Интеллект», выберите этот телефон для синхронизации и сохраните.");
            case "CONFLICT": throw conflict();
            case "STORAGE": throw new Brain.Failure("ПК не смог записать настройки. Проверьте доступ к папке приложения.");
            case "INVALID": throw new Brain.Failure("ПК не принял профиль. Проверьте формат API и версию приложения.");
            case "SAME": case "SAVED": case "PROFILE": break;
            default: throw new Brain.Failure("Неизвестный ответ синхронизации.");
        }
        if (!response.getString("revision").matches("0|[0-9a-f]{32}")) throw new java.security.GeneralSecurityException();
        return response;
    }
    private static Brain.Failure conflict() {
        return new Brain.Failure("Оба устройства изменили настройки. Выберите, чью версию оставить — с ПК или с телефона.");
    }
    private static String exchange(SharedPreferences prefs, CloudPrefs vault, int mode, int ticket,
        Deletion confirmed) throws Exception {
        String ip = prefs.getString("ip", ""), secret = CloudPrefs.device(prefs);
        if (secret.length() != 64) throw new Brain.Failure("Сначала подключите ПК по QR-коду.");
        String binding = Link.tag(secret, "JARVIS/1/consent");
        String stamp, base;
        boolean dirty;
        synchronized (CloudPrefs.class) {
            if (ticket != generation || (mode == AUTO && !binding.equals(vault.binding())))
                throw new Brain.Failure("Подтвердите синхронизацию с этим ПК.");
            stamp = vault.stamp();
            base = vault.revision();
            dirty = vault.pending();
        }
        JSONObject remote = send(ip, secret, new JSONObject().put("op", "get")
            .put("revision", mode == AUTO ? base : "").put("saved", mode == AUTO && !dirty));
        String revision = remote.getString("revision");
        boolean push = mode == PUSH || (mode == AUTO && dirty && revision.equals(base));
        // Keep the pending edit's ID even when the user resolves a conflict by
        // pushing. A later automatic poll can then recognize a lost reply.
        String id = mode == PUSH && !dirty ? UUID.randomUUID().toString().replace("-", "") : stamp;
        JSONObject update = null;
        boolean imported = false;
        synchronized (CloudPrefs.class) {
            if (generation != ticket || !stamp.equals(vault.stamp()) || !secret.equals(CloudPrefs.device(prefs))) throw conflict();
            boolean paired = binding.equals(vault.binding());
            if (confirmed != null && (!paired || confirmed.mode != mode || !confirmed.binding.equals(binding)
                || !confirmed.stamp.equals(stamp) || !confirmed.revision.equals(revision))) throw conflict();
            if (push) {
                JSONObject profile = vault.exportProfile();
                if (profile == null && mode == PUSH) {
                    if (!paired) throw new Brain.Failure("Сначала сохраните профиль на телефоне.");
                    if (confirmed == null) throw new Deletion(mode, binding, stamp, revision);
                }
                update = new JSONObject().put("op", "put").put("revision", revision).put("change", id)
                    .put("profile", profile == null ? JSONObject.NULL : profile);
            } else if (dirty && mode == AUTO) {
                if (!stamp.equals(revision)) throw conflict();
                vault.acknowledge(binding, revision); // previous reply lost
            } else if ("PROFILE".equals(remote.getString("state"))) {
                if (!remote.has("profile") || (!remote.isNull("profile") && remote.optJSONObject("profile") == null))
                    throw new java.security.GeneralSecurityException();
                JSONObject profile = remote.optJSONObject("profile");
                if (profile == null && mode == PULL) {
                    if (!paired) throw new Brain.Failure("На ПК ещё нет профиля. Сохраните его там или отправьте с телефона.");
                    if (confirmed == null) throw new Deletion(mode, binding, stamp, revision);
                }
                vault.importProfile(profile, binding, revision);
                imported = true;
                Ear.changed = true;
            }
        }
        if (imported) {
            // Send a receipt only after commit. A normal clean poll retries a lost
            // receipt. Older servers understand this as an ordinary read.
            try {
                send(ip, secret, new JSONObject().put("op", "get").put("revision", revision).put("saved", true));
            } catch (Exception ignored) { }
        }
        if (update != null) {
            JSONObject reply = send(ip, secret, update);
            synchronized (CloudPrefs.class) {
                if (generation != ticket || !stamp.equals(vault.stamp()) || !id.equals(reply.getString("revision"))
                    || !secret.equals(CloudPrefs.device(prefs))) throw conflict();
                vault.acknowledge(binding, id);
            }
        }
        return (imported ? "Синхронизировано · Сохранено на телефоне · " : "Синхронизировано · ")
            + new java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.ROOT)
            .format(new java.util.Date());
    }
}
