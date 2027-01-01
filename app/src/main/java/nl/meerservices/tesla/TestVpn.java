package nl.meerservices.tesla;

import android.content.Intent;
import android.net.VpnService;
import android.os.ParcelFileDescriptor;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Geeft de telefoon extra adressen die niet als lokaal adres herkend worden. Er loopt geen internetverkeer doorheen. */
public class TestVpn extends VpnService {
    private static final int[] POORTEN = { 8585, 8686, 18585 };
    static volatile int poort = POORTEN[0];
    static final String[] ADRESSEN = { "3.3.3.3", "240.3.3.3", "198.18.33.33" };
    static final String STOP = "stop";
    static volatile boolean actief;
    static volatile Runnable gewijzigd;
    private static final StringBuilder LOG = new StringBuilder();

    private ParcelFileDescriptor tunnel;
    private WebServer server;

    static String log() { synchronized (LOG) { return LOG.toString(); } }

    static void regel(String tekst) {
        synchronized (LOG) {
            if (LOG.length() > 8000) LOG.setLength(4000);
            LOG.insert(0, new SimpleDateFormat("HH:mm:ss", Locale.ROOT).format(new Date()) + "  " + tekst + "\n");
        }
        Runnable r = gewijzigd;
        if (r != null) r.run();
    }

    @Override public int onStartCommand(Intent i, int vlaggen, int id) {
        if (i == null || STOP.equals(i.getAction())) { sluit(); stopSelf(); return START_NOT_STICKY; }
        if (actief) return START_NOT_STICKY;
        try {
            server = new WebServer(TestVpn::regel);
            poort = server.start(POORTEN);
            if (poort != POORTEN[0]) regel("Poort " + POORTEN[0] + " is bezet. Typ de adressen hierboven over, de tegels in de Tesla werken nu niet.");
            tunnel = maak(ADRESSEN);
            if (tunnel == null) tunnel = maak(ADRESSEN[0]);
            regel(tunnel == null ? "VPN niet gestart. Alleen het hotspotadres kan werken." : "VPN gestart");
            actief = true;
            regel("Klaar. Wacht op de Tesla.");
        } catch (Exception e) {
            regel("Starten mislukt: " + e.getMessage());
            sluit(); stopSelf();
        }
        return START_NOT_STICKY;
    }

    private ParcelFileDescriptor maak(String... adressen) {
        try {
            Builder b = new Builder().setSession("Tesla Test").setMtu(1500).allowBypass();
            b.addAllowedApplication(getPackageName());           // andere apps merken hier niets van
            for (String a : adressen) b.addAddress(a, 32);
            return b.establish();
        } catch (Exception e) {
            regel("VPN met " + String.join(", ", adressen) + ": " + e.getMessage());
            return null;
        }
    }

    private void sluit() {
        boolean was = actief;
        actief = false;
        if (server != null) { server.stop(); server = null; }
        try { if (tunnel != null) tunnel.close(); } catch (Exception ignored) { }
        tunnel = null;
        if (was) regel("Gestopt");
    }

    @Override public void onRevoke() { sluit(); stopSelf(); }
    @Override public void onDestroy() { sluit(); super.onDestroy(); }
}
