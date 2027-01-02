package local.jarvis.app;

import android.app.Dialog;
import android.os.Bundle;
import android.os.Looper;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.*;
import static org.junit.Assert.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import org.robolectric.shadows.ShadowDialog;

/** Exercises live Android widgets on local test preferences only. Never starts a service or sends a request. */
@RunWith(RobolectricTestRunner.class)
@Config(manifest=Config.NONE, sdk=35, qualifiers="ru-rRU-w360dp-h740dp-port-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class FlowTest {
    ActivityController<Main> ctl;
    Main a;
    View root;
    Updates updates;
    android.content.SharedPreferences updatePrefs;
    final AtomicInteger requests = new AtomicInteger();
    volatile String release = "0.5.1";
    volatile CountDownLatch hold;
    Updates mockUpdates() {
        return new Updates(updatePrefs, "0.5.1", () -> {
            requests.incrementAndGet();
            CountDownLatch latch = hold;
            if (latch != null && !latch.await(5, TimeUnit.SECONDS)) throw new java.io.IOException();
            if (release == null) throw new java.io.IOException();
            return release;
        });
    }
    void awaitCheck() throws InterruptedException {
        for (int i = 0; updates.checking() && i < 100; i++) {
            Thread.sleep(10);
            idle(50);
        }
        assertFalse("Check stalled", updates.checking());
        idle(180);
    }
    static void idle(int ms) {
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(ms, TimeUnit.MILLISECONDS);
    }
    @Before public void open() throws Exception {
        String q = System.getProperty("qualifiers");
        if (q != null) RuntimeEnvironment.setQualifiers(q);
        String scale = System.getProperty("font");
        if (scale != null) RuntimeEnvironment.setFontScale(Float.parseFloat(scale));
        updatePrefs = RuntimeEnvironment.getApplication().getSharedPreferences("updates", 0);
        updates = mockUpdates();
        start(null);
        awaitCheck();
    }
    void start(Bundle saved) {
        ctl = Robolectric.buildActivity(Main.class);
        a = ctl.get();
        a.updates = updates;
        a.setTheme(android.R.style.Theme_Material_NoActionBar);
        if (saved == null) ctl.setup();
        else ctl.setup(saved);
        root = a.findViewById(android.R.id.content);
        idle(250);
    }
    void recreate() {
        Bundle state = new Bundle();
        ctl.pause().saveInstanceState(state).stop().destroy();
        start(state);
    }
    @After public void close() {
        Dialog d = ShadowDialog.getLatestDialog();
        if (d != null && d.isShowing()) d.dismiss();
        Ear.running = false;
        Ear.status = "Микрофон выключен";
        Ear.last = "";
        Ear.changed = false;
        ctl.close();
        idle(100);
    }
    static <T> List<T> visible(View v, Class<T> type) {
        List<T> all = new ArrayList<>();
        if (v.getVisibility() != View.VISIBLE) return all;
        if (type.isInstance(v)) all.add(type.cast(v));
        if (v instanceof ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++) all.addAll(visible(group.getChildAt(i),type));
        return all;
    }
    static String norm(CharSequence s) {
        return s == null ? "" : s.toString().toLowerCase(Locale.ROOT).replace("«","").replace("»","").trim();
    }
    static View find(View v, String name) {
        for (View item : visible(v, View.class)) {
            if (norm(name).equals(norm(item.getContentDescription())) ||
                (item instanceof TextView text && !(item instanceof EditText) && norm(name).equals(norm(text.getText()))))
                return item;
        }
        return null;
    }
    static String labels(View v) {
        List<String> result = new ArrayList<>();
        for (TextView t: visible(v, TextView.class)) if (!(t instanceof EditText)) result.add(t.getText().toString());
        return result.toString();
    }
    static void click(View root, String name) {
        for (View item : visible(root, View.class)) {
            if (norm(name).equals(norm(item.getContentDescription())) ||
                (item instanceof TextView text && !(item instanceof EditText) && norm(name).equals(norm(text.getText())))) {
                View target = item;
                while (!target.isClickable() && target.getParent() instanceof View parent) target = parent;
                if (target.isEnabled() && target.isClickable()) {
                    // CompoundButton toggles even when performClick() reports no registered click listener.
                    boolean toggled = target instanceof CompoundButton b && b.isChecked();
                    boolean handled = target.performClick();
                    assertTrue("Widget did not react to "+name, handled ||
                        (target instanceof CompoundButton b && toggled != b.isChecked()));
                    idle(260);
                    return;
                }
            }
        }
        fail("No enabled action for ["+name+"] in "+labels(root));
    }
    void tap(String name) { click(root, name); }
    static View dialog() {
        Dialog d = ShadowDialog.getLatestDialog();
        assertTrue("Expected an open dialog", d != null && d.isShowing());
        return d.getWindow().getDecorView();
    }
    static void closed() { assertFalse("Dialog still visible", ShadowDialog.getLatestDialog().isShowing()); }
    static <T> T first(View v, Class<T> type) {
        var items = visible(v,type);
        assertFalse("No "+type.getSimpleName()+" in "+labels(v),items.isEmpty());
        return items.get(0);
    }
    void search(String query) {
        first(root, EditText.class).setText(query);
        idle(250);
    }
    void assertAllCommands() {
        for (String key: Commands.KEYS) assertNotNull("Missing "+key+" in "+labels(root),find(root,key));
    }
    @Test public void updatesAreThrottledAndManualChecksWorkWhenDisabled() throws Exception {
        assertEquals(1, requests.get());
        assertTrue(updates.automatic());
        tap("Настройки");
        assertNotNull(find(root,"Установлена версия 0.5.1"));
        assertNotNull(find(root,"Установлена последняя версия."));
        assertNull(find(root,"Скачать с сайта"));
        long last = updatePrefs.getLong("attempt", 0);
        assertFalse(Updates.due(last + 86399999L, last));
        assertTrue(Updates.due(last + 86400000L, last));
        assertTrue(Updates.due(last - 1, last));
        recreate();
        assertEquals(1, requests.get());
        tap("Проверять при запуске");
        updatePrefs.edit().remove("attempt").apply();
        updates = mockUpdates();
        recreate();
        assertFalse(updates.automatic());
        assertFalse(updates.checking());
        assertEquals(1, requests.get());
        release = "0.10.0";
        tap("Проверить обновления");
        awaitCheck();
        assertEquals(2, requests.get());
        assertNotNull(find(root,"Доступна версия 0.10.0"));
        tap("Скачать с сайта");
        var intent = Shadows.shadowOf(a).getNextStartedActivity();
        assertEquals(android.content.Intent.ACTION_VIEW, intent.getAction());
        assertEquals("https://nor4ens.github.io/J.A.R.V.I.S./", intent.getDataString());
        assertFalse(updates.automatic());
    }
    @Test public void updateSurvivesRotationAndFailedRefresh() throws Exception {
        tap("Настройки");
        hold = new CountDownLatch(1);
        release = "0.5.2";
        tap("Проверить обновления");
        try {
            recreate();
            assertFalse(find(root,"Проверить обновления").isEnabled());
            assertNotNull(find(root,"Проверяю обновления…"));
            updates.check(true);
        } finally {
            hold.countDown();
        }
        awaitCheck();
        assertEquals(2, requests.get());
        assertNotNull(find(root,"Скачать с сайта"));
        tap("Главная");
        String banner = "Доступна версия 0.5.2 · Обновить";
        View button = find(root,banner);
        assertTrue(button.getGlobalVisibleRect(new android.graphics.Rect()));
        assertTrue(button.getHeight() >= a.dp(48));
        assertTrue(find(root,"Включить микрофон").getGlobalVisibleRect(new android.graphics.Rect()));
        tap(banner);
        assertEquals(Updates.SITE, Shadows.shadowOf(a).getNextStartedActivity().getDataString());
        release = null;
        tap("Настройки");
        tap("Проверить обновления");
        awaitCheck();
        updates = mockUpdates();
        recreate();
        assertTrue(labels(root).contains("Не удалось проверить обновления"));
        assertNotNull(find(root,"Скачать с сайта"));
        assertTrue(find(root,"Проверить обновления").isEnabled());
        assertEquals(3, requests.get());
        tap("Главная");
        assertNotNull(find(root,banner));
        release = "0.4.99";
        updatePrefs.edit().remove("attempt").apply();
        recreate();
        awaitCheck();
        assertEquals(4, requests.get());
        assertNull(find(root,banner));
        tap("Настройки");
        assertNull(find(root,"Скачать с сайта"));
        assertNotNull(find(root,"Установлена последняя версия."));
    }
    static class Feed extends javax.net.ssl.HttpsURLConnection {
        final String reply;
        final int status;
        boolean closed;
        Feed(int status, String reply) throws Exception {
            super(new java.net.URL("https://nor4ens.github.io/J.A.R.V.I.S./version.txt"));
            this.status = status;
            this.reply = reply;
        }
        public int getResponseCode() { return status; }
        public java.io.InputStream getInputStream() {
            return new java.io.ByteArrayInputStream(reply.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
        public void connect() { }
        public void disconnect() { closed = true; }
        public boolean usingProxy() { return false; }
        public String getCipherSuite() { return null; }
        public java.security.cert.Certificate[] getLocalCertificates() { return null; }
        public java.security.cert.Certificate[] getServerCertificates() { return null; }
    }
    @Test public void feedAcceptsOnlySmallNumericReleases() throws Exception {
        Feed valid = new Feed(200, "9999.9999.9999\n");
        assertEquals("9999.9999.9999", Updates.read(valid));
        assertTrue(valid.closed);
        assertFalse(valid.getInstanceFollowRedirects());
        assertFalse(valid.getUseCaches());
        assertFalse(valid.getDoOutput());
        assertTrue(valid.getConnectTimeout() > 0 && valid.getReadTimeout() > 0);
        assertNull(valid.getRequestProperty("Authorization"));
        assertEquals("0.0.0", Updates.read(new Feed(200, "0.0.0")));
        assertEquals(999999999999L, Updates.number("9999.9999.9999"));
        for (String bad : List.of("", "0.1.2\n\n", "0.1.2\r\n", "0.5.02", "1.0.0 ", "version=9.9.9",
                "١.٢.٣", "v1.0.1", "10000.0.0", "1.2", "0.5.2-beta", "1.2.3\nhttps://example.invalid",
                "5".repeat(33))) {
            Feed rejected = new Feed(200, bad);
            assertThrows(java.io.IOException.class, () -> Updates.read(rejected));
            assertTrue(rejected.closed);
        }
        for (int status : new int[]{204, 302, 404, 500})
            assertThrows(java.io.IOException.class, () -> Updates.read(new Feed(status, "0.5.2")));
    }
    @Test public void busySyncReportsBackOnMainThread() throws Exception {
        var field = ProfileSync.class.getDeclaredField("busy");
        field.setAccessible(true);
        var busy = (java.util.concurrent.atomic.AtomicBoolean) field.get(null);
        assertTrue(busy.compareAndSet(false, true));
        try {
            var callback = new java.util.concurrent.atomic.AtomicReference<Thread>();
            Thread worker = new Thread(() -> ProfileSync.start(a, ProfileSync.PULL,
                message -> callback.set(Thread.currentThread())));
            worker.start();
            worker.join(2000);
            assertFalse(worker.isAlive());
            idle(100);
            assertSame(Looper.getMainLooper().getThread(), callback.get());
        } finally {
            busy.set(false);
        }
    }
    @Test public void tabsQuietAndBack() {
        for (String name: List.of("Главная","Команды","ПК","Настройки")) assertNotNull(name,find(root,name));
        assertFalse(a.p.getBoolean("soft",false));
        tap("Тихий режим");
        assertTrue(a.p.getBoolean("soft",false));
        tap("ПК");
        tap("Настройки");
        tap("Команды");
        assertAllCommands();
        a.onBackPressed();
        idle(300);
        assertFalse(a.isFinishing());
        assertNotNull("Back should reach home",find(root,"Тихий режим"));
        tap("Тихий режим");
        assertFalse(a.p.getBoolean("soft",true));
    }
    @Test public void micNeedsPermissionAndUpdatesWhileVisible() {
        Shadows.shadowOf(a.getApplication()).denyPermissions("android.permission.RECORD_AUDIO");
        tap("Включить микрофон");
        var request = Shadows.shadowOf(a).getLastRequestedPermission();
        assertNotNull(request);
        assertEquals(1,request.requestCode);
        assertTrue(Arrays.asList(request.requestedPermissions).contains("android.permission.RECORD_AUDIO"));
        assertFalse(Ear.running);
        Ear.running = true;
        Ear.status = "Слушаю команду…";
        Ear.last = "ПК на связи";
        idle(600);
        assertNotNull(find(root,Ear.status));
        assertNotNull(find(root,Ear.last));
        assertNotNull(find(root,"Остановить микрофон"));
        Ear.running = false;
        Ear.status = "Микрофон выключен";
        idle(600);
        assertNotNull(find(root,"Включить микрофон"));
    }
    @Test public void profileSyncRequiresPairingAndExplicitDirection() {
        tap("Настройки");
        tap("Синхронизация API");
        View d = dialog();
        assertNotNull(find(d,"Автообмен выключен"));
        assertNull(find(d,"Синхронизировать сейчас"));
        click(d,"Использовать настройки ПК");
        assertNotNull(find(d,"Сначала подключите компьютер на вкладке «ПК»."));
        click(d,"Отправить настройки телефона");
        assertFalse(new CloudPrefs(a).syncing());
        click(d,"Закрыть");
    }
    @Test public void modelPickerFindsPartialIdAndHidesSecret() {
        tap("Настройки");
        tap("Интеллект");
        View d = dialog();
        var fields = visible(d,EditText.class);
        fields.get(0).setText("https://example.invalid/v1");
        fields.get(2).setText("fixture");
        click(d,"Показать ключ");
        assertNull(fields.get(2).getTransformationMethod());
        ctl.pause();
        assertNotNull(fields.get(2).getTransformationMethod());
        ctl.resume();
        a.editor.choose(Arrays.asList("vendor/alpha", "vendor/beta", "other/gamma"));
        idle(350);
        View catalog = dialog();
        EditText search = first(catalog,EditText.class);
        ListView list = first(catalog,ListView.class);
        assertEquals(3,list.getCount());
        search.setText("MISSING");
        assertEquals(0,list.getCount());
        search.setText("EtA");
        idle(300);
        assertEquals(1,list.getCount());
        assertTrue(list.performItemClick(list.getChildAt(0),0,0));
        idle(300);
        assertEquals("vendor/beta",fields.get(1).getText().toString());
        assertEquals("fixture",fields.get(2).getText().toString());
        click(d,"Закрыть");
    }
    @Test public void legacyPairCodeIsNotReused() {
        a.p.edit().putString("key","1234567890ABCDEF1234").apply();
        tap("ПК");
        a.screen.computer(null);
        assertNotNull(find(root,"Обновите привязку"));
        assertNotNull(find(root,"Подключить по QR-коду"));
        tap("Настроить связь с ПК");
        var fields = visible(dialog(), EditText.class);
        assertTrue(fields.get(3).getText().toString().isEmpty());
        click(dialog(),"Закрыть");
    }
    @Test public void scannerNeedsPermissionAndCanCancel() {
        Shadows.shadowOf(a.getApplication()).denyPermissions("android.permission.CAMERA");
        tap("ПК");
        tap("Подключить по QR-коду");
        var request = Shadows.shadowOf(a).getLastRequestedPermission();
        assertNotNull(request);
        assertEquals(12,request.requestCode);
        assertArrayEquals(new String[]{"android.permission.CAMERA"}, request.requestedPermissions);
        try (var scanner = Robolectric.buildActivity(Scan.class)) {
            scanner.get().setTheme(android.R.style.Theme_Material_NoActionBar);
            scanner.setup();
            idle(100);
            Scan activity = scanner.get();
            assertTrue((activity.getWindow().getAttributes().flags & WindowManager.LayoutParams.FLAG_SECURE) != 0);
            click(activity.findViewById(android.R.id.content),"Отмена");
            assertTrue(activity.isFinishing());
            assertEquals(android.app.Activity.RESULT_CANCELED,Shadows.shadowOf(activity).getResultCode());
        }
        assertFalse(a.linked());
    }
    @Test public void longReplyOpensAndStaysReadable() {
        String reply = "Начало ответа. " + "Это проверка текста в диалоге. ".repeat(36) + "Конец ответа.";
        Ear.last = reply;
        idle(600);
        TextView preview = (TextView)find(root,reply);
        assertNotNull(preview);
        assertTrue(preview.getLineCount() <= 3);
        assertTrue(preview.getGlobalVisibleRect(new android.graphics.Rect()));
        tap("Диалог");
        TextView full = (TextView)find(dialog(),reply);
        assertTrue(full.isTextSelectable());
        assertTrue(full.getLineCount() > 3);
        assertTrue(first(dialog(),ScrollView.class).canScrollVertically(1));
        click(dialog(),"Закрыть");
        Ear.last = "";
        idle(600);
        assertNull(find(root,"Диалог"));
    }
    @Test public void tapSwitchAndReportCheckedState() {
        Switch button = first(root,Switch.class);
        View card = (View) find(root,"Тихий режим").getParent();
        assertTrue(card.createAccessibilityNodeInfo().isCheckable());
        int[] position = new int[2], origin = new int[2];
        button.getLocationOnScreen(position);
        root.getLocationOnScreen(origin);
        long now = android.os.SystemClock.uptimeMillis();
        for (int type : new int[]{MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP}) {
            MotionEvent event = MotionEvent.obtain(now,now+type*60,type,
                position[0]-origin[0]+button.getWidth()/2f,position[1]-origin[1]+button.getHeight()/2f,0);
            root.dispatchTouchEvent(event);
            event.recycle();
        }
        idle(250);
        assertTrue(a.p.getBoolean("soft",false));
        assertTrue(card.createAccessibilityNodeInfo().isChecked());
        assertTrue(button.isChecked());
    }
    static byte[] qrFrame(String text, int width, int height) throws Exception {
        var matrix = new com.google.zxing.qrcode.QRCodeWriter().encode(text,
            com.google.zxing.BarcodeFormat.QR_CODE,width,height);
        byte[] data = new byte[width*height*3/2];
        for (int y=0;y<height;y++) for(int x=0;x<width;x++)
            data[y*width+x]=(byte)(matrix.get(x,y)?0:255);
        return data;
    }
    @Test public void scannerRejectsWrongThenDecodesLocalQr() throws Exception {
        android.hardware.Camera.CameraInfo info = new android.hardware.Camera.CameraInfo();
        info.facing = android.hardware.Camera.CameraInfo.CAMERA_FACING_BACK;
        info.orientation = 90;
        org.robolectric.shadows.ShadowCamera.addCameraInfo(0,info);
        try (var scanner = Robolectric.buildActivity(Scan.class)) {
            Scan activity = scanner.get();
            activity.setTheme(android.R.style.Theme_Material_NoActionBar);
            scanner.setup();
            idle(300);
            View page = activity.findViewById(android.R.id.content);
            SurfaceView preview = first(page,SurfaceView.class);
            activity.surfaceCreated(preview.getHolder());
            idle(250);
            var cameraField = Scan.class.getDeclaredField("camera");
            cameraField.setAccessible(true);
            var camera = (android.hardware.Camera)cameraField.get(activity);
            assertNotNull("Fake camera did not start: "+labels(page),camera);
            var size = camera.getParameters().getPreviewSize();
            var mock = Shadows.shadowOf(camera);
            assertTrue(mock.isPreviewing());
            assertTrue(preview.getHeight() > 0 && preview.getWidth() > 0);
            assertTrue(preview.getHeight() <= ((View)preview.getParent()).getHeight());
            assertTrue(preview.getWidth() <= ((View)preview.getParent()).getWidth());
            mock.invokePreviewCallback(qrFrame("unrelated QR code",size.width,size.height));
            for(int i=0; i<120 && !labels(page).contains("не подходит"); i++) {
                Thread.sleep(20);
                idle(40);
            }
            assertTrue(labels(page), labels(page).contains("не подходит"));
            assertFalse(activity.isFinishing());
            idle(300);
            String artificialCode = "JRR1|192.168.3.12|192.168.3.255|02:00:00:00:00:01|"+"A".repeat(20);
            mock.invokePreviewCallback(qrFrame(artificialCode,size.width,size.height));
            for(int i=0; i<120 && !activity.isFinishing(); i++) {
                Thread.sleep(20);
                idle(40);
            }
            assertTrue("Scanner did not accept valid QR",activity.isFinishing());
            var result = Shadows.shadowOf(activity);
            assertEquals(android.app.Activity.RESULT_OK,result.getResultCode());
            assertEquals(artificialCode,result.getResultIntent().getStringExtra("pair"));
            a.onActivityResult(13,result.getResultCode(),result.getResultIntent());
            idle(120);
            assertTrue(labels(dialog()).contains("192.168.3.12"));
            assertFalse(labels(dialog()).contains("A".repeat(20)));
            click(dialog(),"Отмена");
            closed();
            assertFalse(a.linked());
            assertFalse(a.p.contains("ip"));
        } finally {
            org.robolectric.shadows.ShadowCamera.clearCameraInfo();
        }
    }
    @Test public void searchAndRestore() {
        tap("Команды");
        assertAllCommands();
        search("КаЛьКуЛяТоР");
        assertNotNull(find(root,"открой калькулятор"));
        assertNull(find(root,"открой браузер"));
        recreate();
        assertEquals("КаЛьКуЛяТоР",first(root,EditText.class).getText().toString());
        assertNotNull(find(root,"открой калькулятор"));
        assertNull(find(root,"открой браузер"));
        search("несуществующаяфраза");
        for (String key: Commands.KEYS) assertNull(key,find(root,key));
        assertNotNull(find(root,"Добавить фразу"));
        search("");
        assertAllCommands();
    }
    @Test public void createEditDeleteScenario() {
        tap("Команды");
        tap("Добавить фразу");
        View d = dialog();
        EditText input = first(d, EditText.class);
        input.setText("отмена");
        click(d, "Сохранить");
        assertSame(d,dialog());
        assertFalse(a.p.contains("cmd/отмена"));
        input.setText("который час");
        click(d,"Сохранить");
        assertSame(d,dialog());
        assertFalse(a.p.contains("cmd/который час"));
        final String key = "доброе утро";
        input.setText("  Доброе   утро!");
        first(d, Spinner.class).setSelection(2);
        click(d,"Сначала включить тихий режим");
        click(d,"Сохранить");
        closed();
        assertEquals(2,a.p.getInt("cmd/"+key,-1));
        assertTrue(a.p.getBoolean("quiet/"+key,false));
        assertTrue(Ear.changed);
        assertNotNull(find(root,key));
        recreate();
        tap(key);
        d = dialog();
        assertFalse(first(d,EditText.class).isEnabled());
        assertEquals(2,first(d,Spinner.class).getSelectedItemPosition());
        first(d,Spinner.class).setSelection(5);
        click(d,"Сохранить");
        closed();
        assertEquals(5,a.p.getInt("cmd/"+key,-1));
        tap(key);
        click(dialog(),"Удалить фразу");
        closed();
        assertNull(find(root,key));
        assertFalse(a.p.contains("cmd/"+key));
        assertFalse(a.p.contains("quiet/"+key));
        assertAllCommands();
    }
    @Test public void changeThenRestoreDefault() {
        String key = "сколько времени";
        tap("Команды");
        search("сколько");
        tap(key);
        View d = dialog();
        Spinner action = first(d, Spinner.class);
        assertEquals(2,action.getSelectedItemPosition());
        action.setSelection(1);
        click(d,"Сохранить");
        closed();
        assertEquals(1, a.p.getInt("cmd/"+key,-1));
        tap(key);
        click(dialog(),"Вернуть исходное действие");
        closed();
        assertFalse(a.p.contains("cmd/"+key));
        assertEquals(Integer.valueOf(2),Ear.actions(a.p).get(key));
        assertNotNull(find(root,key));
    }
    @Test public void restoreNewScenarioAndShowItAfterSearch() {
        a.p.edit().putString("catalog","calc|Калькулятор;files|Проводник").apply();
        a.refresh();
        tap("Команды");
        search("утренняя проверка");
        tap("Добавить фразу");
        View d = dialog();
        EditText phrase = first(d,EditText.class);
        assertEquals("утренняя проверка",phrase.getText().toString());
        phrase.setText("запуск игры");
        first(d,Spinner.class).setSelection(9);
        idle(100);
        visible(d,Spinner.class).get(1).setSelection(2);
        click(d,"Перед действием назвать время");
        assertNull(find(d,"Убрать звук"));
        click(d,"Добавить свой звук");
        recreate();
        d = dialog();
        assertEquals("запуск игры",first(d,EditText.class).getText().toString());
        assertEquals(9,first(d,Spinner.class).getSelectedItemPosition());
        assertEquals("Проводник",visible(d,Spinner.class).get(1).getSelectedItem());
        assertTrue(((CheckBox)find(d,"Перед действием назвать время")).isChecked());
        assertFalse(a.p.contains("cmd/запуск игры"));
        a.onActivityResult(7,android.app.Activity.RESULT_CANCELED,null);
        click(d,"Сохранить");
        closed();
        assertEquals("files",a.p.getString("app/запуск игры",""));
        assertEquals("",first(root,EditText.class).getText().toString());
        assertTrue(find(root,"запуск игры").getGlobalVisibleRect(new android.graphics.Rect()));
        search("проводник");
        assertNotNull(find(root,"запуск игры"));
        tap("запуск игры");
        click(dialog(),"Закрыть");
        recreate();
        closed();
    }
    @Test public void missingProgramAndAudioBlockInvalidActions() {
        tap("Команды");
        tap("Добавить фразу");
        View d = dialog();
        first(d, EditText.class).setText("запуск");
        Spinner action = first(d, Spinner.class);
        action.setSelection(9);
        idle(120);
        assertEquals(2,visible(d,Spinner.class).size());
        click(d,"Сохранить");
        assertSame(d,dialog());
        assertFalse(a.p.contains("cmd/запуск"));
        action.setSelection(7);
        idle(120);
        assertEquals(1,visible(d,Spinner.class).size());
        click(d,"Сохранить");
        assertSame(d,dialog());
        assertFalse(a.p.contains("cmd/запуск"));
        click(d,"Закрыть");
        closed();
    }
    @Test public void voiceDialogAndPersistence() {
        tap("Настройки");
        tap("Голос и чувствительность");
        View d = dialog();
        click(d,"Продолжать диалог 10 секунд");
        click(d,"Строго распознавать «Джарвис»");
        first(d,Spinner.class).setSelection(2);
        click(d,"Сохранить");
        closed();
        assertFalse(a.p.getBoolean("followUp",true));
        assertFalse(a.p.getBoolean("strictWake",true));
        assertEquals(180,a.p.getInt("threshold",0));
        assertNotNull("Voice summary stale: "+labels(root),find(root,"Низкая чувствительность"));
        recreate();
        tap("Голос и чувствительность");
        assertEquals(2, first(dialog(),Spinner.class).getSelectedItemPosition());
        for (CheckBox box: visible(dialog(),CheckBox.class)) assertFalse(box.isChecked());
        click(dialog(),"Закрыть");
        closed();
    }
    @Test public void aiSettingsAreBlankAndValidateLocally() {
        tap("Настройки");
        tap("Интеллект");
        View d = dialog();
        assertTrue((ShadowDialog.getLatestDialog().getWindow().getAttributes().flags &
            WindowManager.LayoutParams.FLAG_SECURE) != 0);
        List<EditText> fields = visible(d, EditText.class);
        assertEquals(3, fields.size());
        for (EditText field: fields) assertEquals(0,field.length());
        assertFalse(fields.get(2).isSaveEnabled());
        assertFalse(first(d,CheckBox.class).isChecked());
        assertNull(find(d,"Точный URL метода"));
        click(d,"Дополнительно");
        assertNotNull(find(d,"Точный URL метода"));
        assertNotNull(find(d,"Уровень мышления"));
        click(d,"Обрабатывать свободные запросы");
        click(d,"Сохранить");
        assertNotNull(find(d,"Введите HTTPS-адрес провайдера."));
        fields.get(0).setText("https://example.invalid/v1");
        click(d,"Сохранить");
        assertNotNull(find(d,"Введите ID модели из кабинета провайдера."));
        fields.get(1).setText("test-model");
        click(d,"Сохранить");
        assertNotNull(find(d,"Введите API-ключ или выберите «Без ключа»."));
        fields.get(2).setText("test-only");
        fields.get(1).setText("model-changed");
        assertEquals("test-only", fields.get(2).getText().toString());
        click(d,"Показать ключ");
        assertNull(fields.get(2).getTransformationMethod());
        click(d,"Скрыть ключ");
        assertNotNull(fields.get(2).getTransformationMethod());
        fields.get(0).setText("https://other.invalid/v1");
        assertEquals(0,fields.get(2).length());
        Spinner format = first(d,Spinner.class);
        format.setSelection(3);
        idle(250);
        assertNull(find(d,"Уровень мышления"));
        assertTrue(labels(d).contains("/models/model-changed:generateContent"));
        visible(d,Spinner.class).get(1).setSelection(5);
        idle(250);
        assertEquals(2, visible(d, EditText.class).size());
        click(d,"Закрыть");
        closed();
        assertFalse(new CloudPrefs(a).enabled());
    }
    @Test public void manualWakeSetupAndForget() {
        tap("ПК");
        tap("Настроить связь с ПК");
        View d = dialog();
        List<EditText> fields = visible(d,EditText.class);
        assertEquals(4,fields.size());
        assertFalse(fields.get(3).isSaveEnabled());
        click(d,"Сохранить");
        assertSame(d,dialog());
        assertFalse(a.p.contains("mac"));
        fields.get(0).setText("02:00:00:00:00:01");
        fields.get(1).setText("192.168.12.255");
        click(d,"Сохранить");
        closed();
        assertEquals("192.168.12.255",a.p.getString("bc",""));
        assertFalse(a.linked());
        tap("Настроить связь с ПК");
        click(dialog(),"Забыть компьютер");
        click(dialog(),"Забыть");
        closed();
        assertFalse(a.p.contains("mac"));
        assertFalse(a.p.contains("bc"));
    }
    @Test public void aiSettingsSaveWithoutNetwork() throws Exception {
        tap("Настройки");
        tap("Интеллект");
        View d = dialog();
        var fields = visible(d,EditText.class);
        fields.get(0).setText("https://example.invalid/v1");
        fields.get(1).setText("test-model");
        visible(d,Spinner.class).get(1).setSelection(5);
        idle(200);
        click(d,"Обрабатывать свободные запросы");
        click(d,"Сохранить");
        for(int i=0; i<150 && ShadowDialog.getLatestDialog().isShowing(); i++) {
            Thread.sleep(20);
            idle(100);
        }
        closed();
        var profile = new CloudPrefs(a);
        assertTrue(profile.enabled());
        assertFalse(profile.has());
        assertEquals("test-model",profile.provider().model);
        assertEquals(Provider.NONE,profile.provider().auth);
        assertNotNull("AI summary stale: "+labels(root),find(root,"ИИ включён · API и модель"));
        tap("Главная");
        assertNotNull(find(root,"ИИ включён"));
        tap("Настройки");
        recreate();
        tap("Интеллект");
        d = dialog();
        fields = visible(d,EditText.class);
        assertEquals(2,fields.size());
        assertEquals("https://example.invalid/v1",fields.get(0).getText().toString());
        assertEquals("test-model",fields.get(1).getText().toString());
        assertTrue(first(d,CheckBox.class).isChecked());
        click(d,"Закрыть");
    }
    @Test public void chooseProgramAndBindPhrase() {
        a.p.edit().putString("catalog","calc|Калькулятор;files|Проводник").apply();
        a.refresh();
        tap("ПК");
        tap("Программы на ПК");
        click(dialog(),"Калькулятор");
        View d = dialog();
        List<Spinner> spinners = visible(d, Spinner.class);
        assertEquals(2,spinners.size());
        assertEquals(9,spinners.get(0).getSelectedItemPosition());
        assertEquals("Калькулятор",spinners.get(1).getSelectedItem());
        first(d,EditText.class).setText("посчитай");
        click(d,"Сохранить");
        closed();
        assertEquals(9,a.p.getInt("cmd/посчитай",-1));
        assertEquals("calc",a.p.getString("app/посчитай",""));
        tap("Команды");
        assertNotNull(find(root,"посчитай"));
    }
    @Test public void closeScenarioRequiresCompatibleProgramAndSurvivesRotation() {
        a.p.edit().putString("catalog","files|Проводник;browser|Браузер;u123456789abc|Antigravity").apply();
        a.refresh();
        tap("Команды");
        search("Antigravity");
        assertNotNull(find(root,"открой антигравити"));
        tap("закрой антигравити");
        View d = dialog();
        Spinner action = first(d,Spinner.class);
        assertEquals("Закрыть программу с подтверждением", action.getSelectedItem());
        assertEquals("Antigravity", visible(d,Spinner.class).get(1).getSelectedItem());
        action.setSelection(Commands.OPEN);
        click(d,"Сохранить");
        assertSame(d,dialog());
        assertFalse(a.p.contains("cmd/закрой антигравити"));
        click(d,"Закрыть");
        tap("Добавить фразу");
        d = dialog();
        first(d,Spinner.class).setSelection(Commands.CLOSE);
        idle(120);
        EditText phrase = first(d,EditText.class);
        phrase.setText("закрой редактор");
        Spinner apps = visible(d,Spinner.class).get(1);
        for (int i = 0; i < 3; i++) {
            apps.setSelection(i); // No selection, Explorer, browser.
            click(d,"Сохранить");
            assertSame(d,dialog());
            assertFalse(a.p.contains("cmd/закрой редактор"));
        }
        apps.setSelection(3);
        for (String verb : List.of("открой","откройте","открывай")) {
            phrase.setText(verb+" редактор");
            click(d,"Сохранить");
            assertSame(d,dialog());
            assertFalse(a.p.contains("cmd/"+verb+" редактор"));
        }
        phrase.setText("закрой редактор");
        recreate();
        d = dialog();
        assertEquals(Commands.CLOSE,first(d,Spinner.class).getSelectedItemPosition());
        assertEquals("Antigravity",visible(d,Spinner.class).get(1).getSelectedItem());
        click(d,"Сохранить");
        closed();
        assertEquals(Commands.CLOSE,a.p.getInt("cmd/закрой редактор",-1));
        assertEquals("u123456789abc",a.p.getString("app/закрой редактор",""));
        assertNotNull(find(root,"закрой редактор"));
    }

    // Keep the actual confirmation logic. Only replace I/O at the speech and transport boundaries.
    static class ProgramEar extends Ear {
        static final String KEY = "A".repeat(64);
        final List<String> events = new ArrayList<>();
        String list = "antigravity|Antigravity", reply = "OK", answer = "отмена";
        boolean speechAvailable = true;
        Runnable onAnswer = () -> {};
        ProgramEar(android.content.SharedPreferences prefs) {
            p = prefs;
            p.edit().putString("ip","192.168.1.20").apply();
        }
        @Override String programRequest(String ip, String key, String verb) throws Exception {
            assertEquals("192.168.1.20",ip);
            assertEquals(KEY,key);
            events.add(verb);
            if (!verb.equals("LIST")) return reply;
            if (list == null) throw new java.net.SocketTimeoutException();
            return list;
        }
        @Override void say(String name) { events.add(name); }
        @Override boolean sayGenerated(String text) {
            assertEquals(last, text);
            events.add("speak:" + text.substring(0, text.indexOf('?')));
            return speechAvailable;
        }
        @Override String hear(org.vosk.Recognizer recognizer, int mode) {
            assertEquals(2,mode);
            assertTrue(last, last.contains("Подтверждаю") && last.contains("Отмена"));
            events.add("hear");
            onAnswer.run();
            return answer;
        }
        boolean closeApp() throws Exception { return program(Commands.CLOSE,"закрой антигравити",KEY); }
        boolean runCommand(String heard, String narrow) throws Exception {
            Router route = Router.resolve(heard, narrow, actions(p), false,
                Commands.catalog(p.getString("catalog","")));
            assertEquals(Router.Type.APP, route.type);
            return program(route, KEY);
        }
    }
    static final String BLENDER = "a123456789abcdef|Blender 5.3";
    @Test public void firstSpokenCommandLoadsProgramsWithoutSavingAScenario() throws Exception {
        tap("ПК");
        ProgramEar ear = new ProgramEar(a.p);
        a.p.edit().putString("deviceToken","test-pair").apply();
        ear.list = BLENDER;
        assertTrue(ear.runCommand("открой блендер",""));
        assertEquals(List.of("LIST","OPEN:a123456789abcdef"),ear.events);
        idle(100);
        assertFalse(a.p.contains("cmd/открой блендер"));
        assertEquals(BLENDER,a.p.getString("catalog",""));
        assertNotNull(find(root,"Доступно программ  ·  1"));
        tap("Программы на ПК");
        assertNotNull(find(dialog(),"Blender 5.3"));
        assertTrue(labels(dialog()).contains("Открой Блендер"));
        // Late replies cannot restore a catalog from a previous pairing.
        AppCatalog.remember(a.p,"192.168.1.20","old-pair","stale|Old");
        AppCatalog.remember(a.p,"192.168.1.21","test-pair","stale|Old");
        assertEquals(BLENDER,a.p.getString("catalog",""));
    }
    @Test public void changedAndAmbiguousProgramsNeverLaunchFromCache() throws Exception {
        String other = "a000000000000001|Blender 4.2";
        for (String current : List.of("",other,BLENDER+";"+other)) {
            a.p.edit().putString("catalog",BLENDER).apply();
            ProgramEar ear = new ProgramEar(a.p);
            ear.list = current;
            assertFalse(ear.runCommand("открой блендер","открой блендер"));
            assertEquals(List.of("LIST","clarifyapp"),ear.events);
        }
        a.p.edit().remove("catalog").apply();
        ProgramEar ear = new ProgramEar(a.p);
        ear.list = "calc|Калькулятор";
        assertFalse(ear.runCommand("открой блендер",""));
        assertEquals(List.of("LIST","appmissing"),ear.events);
    }
    @Test public void discoveredCloseAndApproximateOpenAskForNamedConfirmation() throws Exception {
        for (String answer : List.of("отмена","подтверждаю")) {
            ProgramEar ear = new ProgramEar(a.p);
            ear.list = BLENDER;
            a.p.edit().putString("catalog",ear.list).apply();
            ear.answer = answer;
            boolean yes = "подтверждаю".equals(answer);
            assertEquals(yes,ear.runCommand("закрой блендер","закрой блендер"));
            assertEquals(List.of("LIST","speak:Закрыть «Blender 5.3»","hear",
                yes ? "CLOSE:a123456789abcdef" : "cancel"),ear.events);
            ear.events.clear();
            ear.list = "a000000000000002|Spotify";
            a.p.edit().putString("catalog",ear.list).apply();
            assertEquals(yes,ear.runCommand("открой с пути фай","открой спо ти фай"));
            assertEquals(List.of("LIST","speak:Открыть «Spotify»","hear",
                yes ? "OPEN:a000000000000002" : "cancel"),ear.events);
            ear.events.clear();
            ear.speechAvailable = false;
            assertFalse(ear.runCommand("открой с пути фай","открой спо ти фай"));
            assertEquals(List.of("LIST","speak:Открыть «Spotify»","clarifyapp"),ear.events);
        }
    }
    @Test public void closeNeedsExplicitConfirmationAfterFreshLookup() throws Exception {
        a.p.edit().putString("catalog","antigravity|Antigravity").apply();
        for (String answer : List.of("", "отмена", "да", "не подтверждаю", "подтверждаю")) {
            ProgramEar ear = new ProgramEar(a.p);
            ear.list = "u123456789abc|Antigravity";
            ear.answer = answer;
            boolean accepted = answer.equals("подтверждаю");
            assertEquals(accepted,ear.closeApp());
            assertEquals(List.of("LIST","askantigravity","hear",accepted ? "CLOSE:u123456789abc" : "cancel"),
                ear.events);
        }
        ProgramEar ear = new ProgramEar(a.p);
        ear.answer = "подтверждаю";
        ear.onAnswer = () -> a.p.edit().putString("ip","192.168.1.21").apply();
        assertFalse(ear.closeApp());
        assertEquals(List.of("LIST","askantigravity","hear"),ear.events);
        a.p.edit().putString("deviceToken","first-pairing").apply();
        ProgramEar rebound = new ProgramEar(a.p);
        rebound.answer = "подтверждаю";
        rebound.onAnswer = () -> a.p.edit().putString("deviceToken","second-pairing").apply();
        assertFalse(rebound.closeApp());
        assertEquals(List.of("LIST","askantigravity","hear"),rebound.events);
    }
    @Test public void closeRejectsStaleAbsentOrAmbiguousTargetsBeforePrompting() throws Exception {
        a.p.edit().putString("catalog","antigravity|Antigravity").apply();
        ProgramEar ear = new ProgramEar(a.p);
        assertFalse(ear.program(Commands.CLOSE,"закрой антигравити",""));
        assertEquals(List.of("pair"),ear.events);
        ear.events.clear();
        ear.list = null;
        assertFalse(ear.closeApp());
        assertEquals(List.of("LIST","offline"),ear.events);
        ear.events.clear();
        ear.list = "calc|Калькулятор";
        assertFalse(ear.closeApp());
        assertEquals(List.of("LIST","updatepc"),ear.events);
        ear.events.clear();
        ear.list = "u123456789abc|Antigravity;u987654321abc|Antigravity";
        assertFalse(ear.closeApp());
        assertEquals(List.of("LIST","clarifyapp"),ear.events);
        ear.events.clear();
        a.p.edit().putString("app/закрой антигравити","uabcdef123456").apply();
        ear.list = "antigravity|Antigravity";
        assertFalse(ear.closeApp());
        assertEquals(List.of("LIST","clarifyapp"),ear.events);
        for (String id : List.of("browser","files","invalid/path")) {
            ear.events.clear();
            a.p.edit().putString("app/закрой антигравити",id).apply();
            assertFalse(ear.closeApp());
            assertEquals(List.of("clarifyapp"),ear.events);
        }
    }
    @Test public void closeReportsWindowStateWithoutRetryingOrOpening() throws Exception {
        for (String reply : List.of("NOTRUNNING","AMBIGUOUS","MISSING","UNAVAILABLE")) {
            ProgramEar ear = new ProgramEar(a.p);
            ear.answer = "подтверждаю";
            ear.reply = reply;
            assertFalse(ear.closeApp());
            String feedback = reply.matches("NOTRUNNING|AMBIGUOUS") ? reply.toLowerCase(Locale.ROOT) : "missing";
            assertEquals(List.of("LIST","askantigravity","hear","CLOSE:antigravity",feedback),ear.events);
        }
    }
    @Test public void openDoesNotRequireCloseConfirmation() throws Exception {
        ProgramEar ear = new ProgramEar(a.p);
        assertTrue(ear.program(Commands.OPEN,"открой антигравити",ProgramEar.KEY));
        assertEquals(List.of("LIST","OPEN:antigravity"),ear.events);
        ear.events.clear();
        assertTrue(ear.program(Commands.OPEN,"открой калькулятор",ProgramEar.KEY));
        assertEquals(List.of("OPEN:calc"),ear.events);
    }
    @Test public void actionSearchAndClearThenBack() {
        tap("Команды");
        search("назвать время");
        assertNotNull(find(root,"сколько времени"));
        assertNotNull(find(root,"который час"));
        assertNotNull(find(root,"2 / "+Commands.KEYS.length));
        tap("Очистить поиск");
        assertAllCommands();
        assertNull(find(root,"Очистить поиск"));
        search("  «Я пришел»  ");
        assertNotNull(find(root,"я пришёл"));
        assertNotNull(find(root,"1 / "+Commands.KEYS.length));
        a.onBackPressed();
        idle(200);
        assertEquals(0,first(root,EditText.class).length());
        assertAllCommands();
        a.onBackPressed();
        idle(200);
        assertNotNull(find(root,"Включить микрофон"));
    }
    @Test public void restoreCommandScrollAndReselectToTop() {
        tap("Команды");
        ScrollView sc = first(root,ScrollView.class);
        sc.scrollTo(0,a.dp(680));
        idle(100);
        int offset = sc.getScrollY();
        assertTrue(offset>0);
        tap("ПК");
        tap("Команды");
        assertEquals(offset,first(root,ScrollView.class).getScrollY());
        recreate();
        assertEquals(offset,first(root,ScrollView.class).getScrollY());
        tap("Команды");
        // There is no hardware render loop in this headless test. Advance the smooth scroll as draw() does.
        for (int frame=0;frame<30;frame++) {
            idle(16);
            first(root,ScrollView.class).computeScroll();
        }
        assertEquals(0,first(root,ScrollView.class).getScrollY());
    }
    @Test public void navigationAndCardsHaveUsableBounds() {
        assertNotNull(find(root,"Включить микрофон"));
        assertTrue(find(root,"Тихий режим").getHeight()>0);
        assertTrue(find(root,"Компьютер").getHeight()>0);
        for (String name : List.of("Главная","Команды","ПК","Настройки")) {
            tap(name);
            for (View item : visible(root, View.class)) {
                if (item.isClickable() && item.isEnabled()) {
                    assertTrue("Small touch area "+item+" in "+name+" ("+item.getWidth()+"x"+item.getHeight()+")",
                        item.getHeight()>=a.dp(48) && item.getWidth()>=a.dp(48));
                }
                if (item instanceof TextView t && !(item instanceof EditText) && t.length()>0) {
                    assertNotNull(t.getText().toString(), t.getLayout());
                    assertTrue("Height for "+t.getText()+" is "+item.getHeight()+" px in "+name,
                        item.getHeight()+2 >= t.getLayout().getHeight()+t.getCompoundPaddingTop()+t.getCompoundPaddingBottom());
                    for(int i=0;i<t.getLayout().getLineCount();i++)
                        assertEquals("Truncated "+t.getText(),0,t.getLayout().getEllipsisCount(i));
                }
            }
        }
    }
    @Test public void pcTileReflectsSignals() {
        assertNotNull(find(root,"Не подключён"));
        tap("Компьютер");
        assertNotNull(find(root,"ПК не подключён"));
        a.p.edit().putString("deviceToken","mock").putString("deviceId","111111")
            .putString("ip","192.168.123.45").apply();
        a.screen.computer(null);
        assertNotNull(find(root,"Проверяю связь…"));
        assertFalse(find(root,"Проверить связь").isEnabled());
        a.screen.computer(Link.Connection.ONLINE);
        assertNotNull(find(root,"ПК на связи"));
        assertTrue(find(root,"Проверить связь").isEnabled());
        tap("Главная");
        assertNotNull(find(root,"На связи"));
        a.screen.computer(Link.Connection.NO_REPLY);
        assertNotNull(find(root,"Нет ответа"));
        a.screen.computer(Link.Connection.UNPAIRED);
        assertNotNull(find(root,"Нужен QR-код"));
        tap("ПК");
        assertNotNull(find(root,"Подключить по QR-коду"));
        assertNull(find(root,"Проверить связь"));
    }
}
