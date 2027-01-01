package nl.meerservices.tesla;

import android.app.Activity;
import android.content.Intent;
import android.net.VpnService;
import android.os.Bundle;
import android.provider.Settings;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.Arrays;
import java.util.Collections;

public class MainActivity extends Activity {
    private TextView status, adressen, log;
    private Button knop;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        int r = (int) (20 * getResources().getDisplayMetrics().density);
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(r, r, r, r);
        tekst(l, 26, "Tesla Test 0.2");
        tekst(l, 16, "1. Zet je hotspot aan en verbind de Tesla ermee via wifi.\n2. Tik op Start.\n3. Open geparkeerd in de Tesla de adressen hieronder, een voor een.");
        knop = new Button(this);
        knop.setOnClickListener(v -> wissel());
        l.addView(knop);
        Button h = new Button(this);
        h.setText("Hotspotinstellingen");
        h.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_WIRELESS_SETTINGS)));
        l.addView(h);
        status = tekst(l, 18, "");
        adressen = tekst(l, 20, "");
        adressen.setTextIsSelectable(true);
        log = tekst(l, 14, "");
        ScrollView s = new ScrollView(this);
        s.setFitsSystemWindows(true);
        s.addView(l);
        setContentView(s);
    }

    private TextView tekst(LinearLayout l, int maat, String t) {
        TextView v = new TextView(this);
        v.setTextSize(maat);
        v.setText(t);
        v.setPadding(0, 16, 0, 16);
        l.addView(v);
        return v;
    }

    @Override protected void onResume() { super.onResume(); TestVpn.gewijzigd = () -> runOnUiThread(this::toon); toon(); }
    @Override protected void onPause() { TestVpn.gewijzigd = null; super.onPause(); }

    private void wissel() {
        if (TestVpn.actief) { startService(new Intent(this, TestVpn.class).setAction(TestVpn.STOP)); return; }
        Intent vraag = VpnService.prepare(this);
        if (vraag != null) startActivityForResult(vraag, 1); else onActivityResult(1, RESULT_OK, null);
    }

    @Override protected void onActivityResult(int code, int uitkomst, Intent data) {
        if (uitkomst == RESULT_OK) startService(new Intent(this, TestVpn.class));
        else TestVpn.regel("Geen toestemming voor de VPN.");
    }

    private void toon() {
        knop.setText(TestVpn.actief ? "Stop" : "Start");
        status.setText(TestVpn.actief ? "Actief" : "Staat uit");
        StringBuilder t = new StringBuilder("Adressen voor de Tesla:\n");
        for (String a : TestVpn.ADRESSEN) t.append("http://").append(a).append(":").append(TestVpn.poort).append("\n");
        try {
            for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces()))
                for (InetAddress a : Collections.list(n.getInetAddresses()))
                    if (a instanceof Inet4Address && a.isSiteLocalAddress() && !Arrays.asList(TestVpn.ADRESSEN).contains(a.getHostAddress()))
                        t.append("http://").append(a.getHostAddress()).append(":").append(TestVpn.poort).append("  (").append(n.getName()).append(")\n");
        } catch (Exception ignored) { }
        adressen.setText(t);
        log.setText(TestVpn.log());
    }
}
