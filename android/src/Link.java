package local.jarvis.app;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
class Link {
    static byte[] magic(String address) {
        if (!address.matches(
                "(?i)(?:[0-9a-f]{12}|[0-9a-f]{2}(?::[0-9a-f]{2}){5}|[0-9a-f]{2}(?:-[0-9a-f]{2}){5})"))
            throw new IllegalArgumentException();
        String s = address.replace(":", "").replace("-", "");
        if (s.equals("000000000000") || (Integer.parseInt(s.substring(0, 2), 16) & 1) != 0)
            throw new IllegalArgumentException();
        byte[] m = new byte[102];
        Arrays.fill(m, 0, 6, (byte) 255);
        for (int i = 0; i < 96; i++) {
            int k = 2 * (i % 6);
            m[6 + i] = (byte) Integer.parseInt(s.substring(k, k + 2), 16);
        }
        return m;
    }

    static InetAddress local(String ip) throws Exception {
        if (!ip.matches("[0-9]{1,3}(\\.[0-9]{1,3}){3}"))
            throw new Exception();
        InetAddress a = InetAddress.getByName(ip);
        if (!a.isSiteLocalAddress() || !a.getHostAddress().equals(ip))
            throw new Exception();
        return a;
    }

    static void wake(String address, String broadcast) throws Exception {
        byte[] b = magic(address);
        try (DatagramSocket s = new DatagramSocket()) {
            s.setBroadcast(true);
            for (int i = 0; i < 3; i++) {
                s.send(new DatagramPacket(b, b.length, local(broadcast), 9));
                Thread.sleep(70);
            }
        }
    }

    static byte[] bytes(String s) {
        return s.getBytes(StandardCharsets.US_ASCII);
    }

    static String tag(String key, String msg) throws Exception {
        Mac m = Mac.getInstance("HmacSHA256");
        m.init(new SecretKeySpec(bytes(key), "HmacSHA256"));
        return Base64.getEncoder().encodeToString(m.doFinal(bytes(msg)));
    }

    static String[] pair(String data) throws Exception {
        if (data == null || data.length() > 120)
            throw new IllegalArgumentException();
        String[] p = data.split("[|]", -1);
        if (p.length != 5 || !p[0].equals("JRR1") || !p[4].matches("[A-F0-9]{20}"))
            throw new IllegalArgumentException();
        local(p[1]);
        local(p[2]);
        magic(p[3]);
        return p;
    }

    static boolean contact(String ip, String key, boolean off) throws Exception {
        return "OK".equals(request(ip, key, off ? "OFF" : "PING"));
    }

    static String request(String ip, String key, String verb) throws Exception {
        if (!key.matches("[A-F0-9]{20}") || !verb.matches("PING|LIST|OFF|OPEN:[a-z0-9]{1,16}"))
            throw new IllegalArgumentException();
        try (DatagramSocket s = new DatagramSocket()) {
            s.connect(local(ip), 45173);
            s.setSoTimeout(2400);
            String payload = verb + " " + System.currentTimeMillis() / 1000 + " " + UUID.randomUUID();
            String msg = payload + " " + tag(key, payload);
            byte[] req = bytes(msg);
            s.send(new DatagramPacket(req, req.length));
            DatagramPacket reply = new DatagramPacket(new byte[4096], 4096);
            s.receive(reply);
            byte[] body = Arrays.copyOf(reply.getData(), reply.getLength());
            return parseReply(verb, key, payload, msg, body);
        }
    }

    static String parseReply(String verb, String key, String payload, String msg, byte[] body)
        throws Exception {
        if (verb.equals("LIST")) {
            String raw = new String(body, StandardCharsets.US_ASCII);
            int space = raw.indexOf(' ');
            if (space != 44)
                throw new GeneralSecurityException();
            String encoded = raw.substring(space + 1);
            if (!MessageDigest.isEqual(
                    bytes(tag(key, "DATA " + msg + " " + encoded)), bytes(raw.substring(0, space))))
                throw new GeneralSecurityException();
            return new String(Base64.getDecoder().decode(encoded), StandardCharsets.UTF_8);
        }
        if (MessageDigest.isEqual(bytes(tag(key, "OK " + payload)), body))
            return "OK";
        if (MessageDigest.isEqual(bytes(tag(key, "UNAVAILABLE " + msg)), body))
            return "UNAVAILABLE";
        throw new GeneralSecurityException();
    }
}
