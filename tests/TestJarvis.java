package local.jarvis.app;
import com.google.zxing.*;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;
import java.awt.image.BufferedImage;
import java.io.*;
import java.util.*;
import javax.imageio.ImageIO;
public class TestJarvis {
    static String scan(String name) throws Exception {
        BufferedImage image = ImageIO.read(new File(name));
        int w = image.getWidth(), h = image.getHeight();
        int[] pixels = image.getRGB(0, 0, w, h, null, 0, w);
        byte[] raw = new byte[w * h];
        for (int i = 0; i < pixels.length; i++) raw[i] = (byte) (pixels[i] & 255);
        return new QRCodeReader()
            .decode(new BinaryBitmap(
                new HybridBinarizer(new PlanarYUVLuminanceSource(raw, w, h, 0, 0, w, h, false))))
            .getText();
    }

    public static void main(String[] args) throws Exception {
        if (args.length > 0 && args[0].equals("qr")) {
            String[] p = Link.pair(scan("qr-fixture.png"));
            if ((args.length == 1 && !p[4].equals("1234567890ABCDEFFFFF")) || !p[1].equals("10.23.45.67")
                || !p[2].equals("10.23.45.255") || !p[3].equals("02:00:00:00:00:01"))
                throw new AssertionError();
            try {
                Link.pair(scan("qr-cover.png"));
                throw new AssertionError();
            } catch (ReaderException | IllegalArgumentException expected) {
            }
            System.out.println("QR code fixture, MAC, IP, broadcast and masked preview OK");
            return;
        }
        String secret = "test-device", msg = "test-request";
        try {
            Link.checkClock(secret, msg, Link.bytes(Link.tag(secret, "CLOCK " + msg)));
            throw new AssertionError("missing clock warning");
        } catch (Link.ClockError e) {
            if (!Link.explain(e).contains("45")) throw new AssertionError("wrong clock margin");
        }
        Link.checkClock(secret, msg, Link.bytes(Link.tag(secret, "CLOCK another")));
        if (!Link.explain(new java.net.PortUnreachableException()).contains("45173") ||
            !Link.explain(new java.net.SocketTimeoutException()).contains("Тайм-аут") ||
            !Link.explain(new java.security.GeneralSecurityException()).contains("подпись"))
            throw new AssertionError("connection hints");
        Set<String> map = new LinkedHashSet<>(Arrays.asList(Commands.KEYS));
        String[] source = {"выруби комп", "выключи компьютер этот", "как дела", "как у тебя дела",
            "ну выруби там компьютер пожалуйста", "скажи сколько сейчас времени", "вруби комп",
            "включи компьютер", "выключи компьютер", "не включай компьютер", "не выключай комп",
            "подтверждаю", "не подтверждаю", "отмена", "который час", "давай запусти мой компьютер",
            "ты как", "тихий режим", "выключи свет", "я пришёл", "я спать", "как твои дела",
            "ты знаешь в чём дело", "выключи телевизор", "ночной режим", "сколько времени", "выключи комп",
            "включи комп", "ты здесь", "как поживаешь", "включи пожалуйста мой компьютер", "вырубай комп",
            "выруби этот комп", "как ты", "хватит", "отключи компьютер", "что там по времени",
            "повтори пожалуйста", "выруби комп там", "выключи этот компьютер", "не надо включать компьютер",
            "привет как дела", "отмени выключение", "время скажи", "я дома"};
        int[] target = {9, 8, 5, 5, 8, 3, 1, 0, 8, -1, -1, -1, -1, -1, 4, 0, 5, 2, -1, 6, 7, 5, 10, -1, 11,
            3, 9, 1, -1, 5, 0, 9, 9, 5, -1, 8, 3, -1, 9, 8, -1, 5, -1, 3, 6};
        if (source.length != target.length || Commands.KEYS.length != Commands.ACTIONS.length)
            throw new AssertionError();
        for (int i = 0; i < source.length; i++) check(map, source[i], target[i]);
        for (String phrase : Arrays.asList("открой стим и выключи компьютер", "не запускай стим",
                 "[unk] включи компьютер", "включи [unk] компьютер", "стоп выключи компьютер",
                 "отключи телевизор", "не надо", "выруби", "компьютер", "выруби комп или включи компьютер",
                 "джопис", "", "подтверждаю отмена"))
            check(map, phrase, -1);
        for (int i = 0; i < Commands.KEYS.length; i++) check(map, Commands.KEYS[i], i);
        check(map, "запусти стим", 13);
        check(map, "открой файлы", 14);
        check(map, "какое у меня железо", 15);
        check(map, "открой телеграмм", 17);
        map.add("выруби комп");
        if (!"выруби комп".equals(Commands.match("выруби комп", map)))
            throw new AssertionError();
        if (!Commands.acceptWake("джарвис", .99, .67, true) || Commands.acceptWake("джо пис", 1, .58, true)
            || Commands.acceptWake("джарвис", .52, .68, true))
            throw new AssertionError();
        System.out.println("Commands OK. Built-ins " + Commands.KEYS.length
            + ", alternate, cancellation, ambiguity and custom checks passed");
    }

    static void check(Set<String> map, String input, int action) {
        String result = Commands.match(input, map), expected = action < 0 ? null : Commands.KEYS[action];
        if (!Objects.equals(expected, result))
            throw new AssertionError(input + " -> " + result + ", expected " + expected);
    }
}
