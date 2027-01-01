package nl.meerservices.tesla;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/**
 * Draait via Shizuku met shell-rechten en doet maar een ding: het telefoonscherm uit- en aanzetten.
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
                if (System.nanoTime() - laatst > GRENS) aan();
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
