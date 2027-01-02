package local.jarvis.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.os.SystemClock;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import org.json.JSONObject;

/** Optional local PC voice. Only synthesized PCM, never microphone audio, crosses this channel. */
final class LiveSpeech {
    static final String USE_PC = "brain/pcSpeech";
    private static final int RATE = 24000;
    static boolean play(Context context, SharedPreferences prefs, String text, BooleanSupplier stopped)
        throws InterruptedException {
        CloudPrefs vault = new CloudPrefs(context);
        if (!vault.syncing()) return false;
        AudioTrack output = null;
        int bytes = 0;
        try {
            String secret = CloudPrefs.device(prefs), ip = prefs.getString("ip", "");
            if (secret.length() != 64 || !MessageDigest.isEqual(Link.bytes(vault.binding()),
                Link.bytes(Link.tag(secret, "JARVIS/1/consent")))) return false;
            String id = UUID.randomUUID().toString().replace("-", "");
            long limit = SystemClock.elapsedRealtime() + 48000;
            long total = SystemClock.elapsedRealtime() + 210000;
            boolean start = true;
            int retries = 0;
            while (!stopped.getAsBoolean() && vault.syncing() && SystemClock.elapsedRealtime() < limit
                && SystemClock.elapsedRealtime() < total) {
                JSONObject request = new JSONObject().put("op", start ? "voice" : "audio")
                    .put("change", id).put("offset", bytes);
                if (start) request.put("text", Brain.cleanSpeech(text, Brain.MAX_SAY));
                JSONObject reply;
                try {
                    reply = new JSONObject(Link.secure(ip, secret, request.toString()));
                    retries = 0;
                } catch (java.net.SocketTimeoutException e) {
                    if (++retries > (start ? 0 : 2)) break;
                    continue;
                }
                if (stopped.getAsBoolean()) return true;
                start = false;
                String state = reply.getString("state");
                if ("WAIT".equals(state)) {
                    Thread.sleep(230);
                    continue;
                }
                if ("END".equals(state)) {
                    long until = SystemClock.elapsedRealtime() + 5500;
                    while (output != null && output.getPlaybackHeadPosition() < bytes / 2
                        && !stopped.getAsBoolean() && SystemClock.elapsedRealtime() < until)
                        Thread.sleep(25);
                    return bytes > 0;
                }
                if (!"AUDIO".equals(state)) break;
                byte[] chunk = Base64.getDecoder().decode(reply.getString("audio"));
                if (chunk.length < 2 || chunk.length > 6144 || chunk.length % 2 != 0 || bytes >= 6000000) break;
                if (output == null) {
                    int min = AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
                    output = new AudioTrack.Builder()
                        .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                        .setAudioFormat(new AudioFormat.Builder().setSampleRate(RATE)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                        .setTransferMode(AudioTrack.MODE_STREAM).setBufferSizeInBytes(Math.max(min, 24000)).build();
                    output.setVolume(prefs.getBoolean("soft", false) ? .17f : 1f);
                    output.play();
                }
                int written = output.write(chunk, 0, chunk.length, AudioTrack.WRITE_BLOCKING);
                if (written != chunk.length) break;
                bytes += written;
                limit = SystemClock.elapsedRealtime() + 48000;
            }
        } catch (InterruptedException e) { throw e; }
        catch (Exception unavailable) { /* The local offline voice is the fallback. */ }
        finally {
            if (output != null) {
                try { output.pause(); output.flush(); } catch (RuntimeException ignored) { }
                output.release();
            }
        }
        return false;
    }
}
