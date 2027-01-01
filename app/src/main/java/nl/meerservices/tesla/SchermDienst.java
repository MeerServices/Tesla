package nl.meerservices.tesla;

import android.os.SystemClock;
import android.view.InputDevice;
import android.view.InputEvent;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import android.view.MotionEvent;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/**
 * Draait via Shizuku met shell-rechten: zet het telefoonscherm uit en aan en voert aanrakingen uit de Tesla uit.
 * Blijft de hartslag van de app 10 seconden weg, dan gaat het scherm vanzelf weer aan.
 */
public class SchermDienst extends IScherm.Stub {
    private static final long GRENS = TimeUnit.SECONDS.toNanos(10);
    private boolean uit;
    private volatile long laatst;

    public SchermDienst() {
        Thread t = new Thread(() -> {
            while (true) {
                try { Thread.sleep(1000); } catch (InterruptedException e) { return; }
                if (System.nanoTime() - laatst > GRENS) { aan(); laatLos(); }
            }
        }, "noodrem");
        t.setDaemon(true);
        t.start();
    }

    @Override public synchronized String uit() {
        laatst = System.nanoTime();
        uit = true;
        String f = voer("power-off");
        if (!f.isEmpty()) aan();
        return f;
    }

    @Override public synchronized void aan() {
        if (!uit) return;
        if (voer("power-on").isEmpty()) uit = false;             // anders probeert de noodrem het opnieuw
    }

    @Override public void hartslag() { laatst = System.nanoTime(); }

    private final Vingers vingers = new Vingers(this::beweging);
    private long neer;
    private Object invoer;
    private Method geef;

    @Override public synchronized void raak(int soort, int vinger, float x, float y) { laatst = System.nanoTime(); vingers.punt(soort, vinger, x, y); }

    private synchronized void laatLos() { vingers.punt(Vingers.STOP, 0, 0, 0); }

    @Override public synchronized void toets(int code) {
        if (code != KeyEvent.KEYCODE_BACK && code != KeyEvent.KEYCODE_HOME && code != KeyEvent.KEYCODE_APP_SWITCH) return;
        long t = SystemClock.uptimeMillis();
        for (int actie : new int[] { KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP })
            voerIn(new KeyEvent(t, t, actie, code, 0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_KEYBOARD));
    }

    private void beweging(int actie, int index, List<Vingers.Vinger> v) {
        long t = SystemClock.uptimeMillis();
        if (actie == Vingers.NEER) neer = t;
        MotionEvent.PointerProperties[] e = new MotionEvent.PointerProperties[v.size()];
        MotionEvent.PointerCoords[] c = new MotionEvent.PointerCoords[v.size()];
        for (int i = 0; i < e.length; i++) {
            e[i] = new MotionEvent.PointerProperties();
            e[i].id = v.get(i).id();
            e[i].toolType = MotionEvent.TOOL_TYPE_FINGER;
            c[i] = new MotionEvent.PointerCoords();
            c[i].x = v.get(i).x();
            c[i].y = v.get(i).y();
            c[i].pressure = 1;
            c[i].size = 1;
        }
        // De nummers in Vingers zijn gelijk aan die van MotionEvent (0, 1, 2, 3, 5 en 6)
        MotionEvent m = MotionEvent.obtain(neer, t, actie | index << MotionEvent.ACTION_POINTER_INDEX_SHIFT, e.length, e, c, 0, 0, 1, 1, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0);
        voerIn(m);
        m.recycle();
    }

    private void voerIn(InputEvent e) {
        try {
            if (geef == null) {
                Class<?> k;
                try { k = Class.forName("android.hardware.input.InputManagerGlobal"); }
                catch (ClassNotFoundException x) { k = Class.forName("android.hardware.input.InputManager"); }
                invoer = k.getMethod("getInstance").invoke(null);
                geef = k.getMethod("injectInputEvent", InputEvent.class, int.class);
            }
            geef.invoke(invoer, e, 0);                           // 0 = niet wachten op de app
        } catch (ReflectiveOperationException x) { android.util.Log.e("TeslaSpiegel", "aanraken", x); }
    }

    @Override public void destroy() { aan(); System.exit(0); }

    private static String voer(String wat) {
        Process p = null;
        try {
            p = new ProcessBuilder("cmd", "display", wat, "0").redirectErrorStream(true).start();
            p.getOutputStream().close();
            if (!p.waitFor(5, TimeUnit.SECONDS)) return "Android reageert niet";
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[1024];
            InputStream in = p.getInputStream();
            for (int n; (n = in.read(buf)) > 0 && b.size() < 4000; ) b.write(buf, 0, n);
            String t = b.toString().trim(), k = t.toLowerCase(Locale.ROOT);
            if (p.exitValue() == 0 && !k.contains("error") && !k.contains("unknown") && !k.contains("exception")) return "";
            return t.isEmpty() ? "code " + p.exitValue() : t.substring(0, Math.min(120, t.length()));
        } catch (Exception e) {
            return String.valueOf(e.getMessage());
        } finally { if (p != null) p.destroy(); }
    }
}
