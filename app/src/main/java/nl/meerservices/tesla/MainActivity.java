package nl.meerservices.tesla;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import rikka.shizuku.Shizuku;

public class MainActivity extends Activity {
    private TextView status;
    private EditText code;
    private Button knop;
    private TextView bediening, shizuku;
    private Button shizukuKnop;
    private final Shizuku.OnRequestPermissionResultListener antwoord = (c, r) -> runOnUiThread(() -> { SpiegelService.bedieningGewijzigd(); toon(); });
    private final Shizuku.OnBinderReceivedListener komt = () -> runOnUiThread(this::toon);
    private final Shizuku.OnBinderDeadListener gaat = () -> runOnUiThread(this::toon);
    private SharedPreferences bewaard;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        bewaard = getSharedPreferences("spiegel", MODE_PRIVATE);
        int r = (int) (20 * getResources().getDisplayMetrics().density);
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(r, r, r, r);
        tekst(l, 26, "Tesla Spiegel 1.2");
        tekst(l, 16, "1. Zet je hotspot en mobiele data aan en verbind de Tesla met je hotspot.\n2. Open in de Tesla: meerservices.github.io/Tesla/spiegel.html\n3. Typ hieronder de koppelcode van de Tesla. Dat hoeft maar een keer.\n4. Tik op Start en kies het hele scherm.");
        code = new EditText(this);
        code.setHint("Koppelcode");
        code.setTextSize(24);
        code.setSingleLine(true);
        code.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        code.setText(bewaard.getString("code", ""));
        l.addView(code);
        knop = new Button(this);
        knop.setTextSize(20);
        knop.setOnClickListener(v -> wissel());
        l.addView(knop);
        status = tekst(l, 20, "");
        bediening = tekst(l, 18, "");
        Button aan = new Button(this);
        aan.setText("Toegankelijkheid openen");
        aan.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        l.addView(aan);
        Button info = new Button(this);
        info.setText("App-info (bij beperkte instelling)");
        info.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", getPackageName(), null))));
        l.addView(info);
        shizuku = tekst(l, 18, "");
        shizukuKnop = new Button(this);
        shizukuKnop.setOnClickListener(v -> shizukuStap());
        l.addView(shizukuKnop);
        tekst(l, 14, "Alles op je scherm is in de auto te zien, ook meldingen. Geluid gaat via bluetooth. Gebruik dit alleen als je geparkeerd staat.");
        ScrollView s = new ScrollView(this);
        s.setFitsSystemWindows(true);
        s.addView(l);
        setContentView(s);
        Shizuku.addRequestPermissionResultListener(antwoord);
        Shizuku.addBinderReceivedListener(komt);
        Shizuku.addBinderDeadListener(gaat);
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(new String[] { Manifest.permission.POST_NOTIFICATIONS }, 2);
    }

    private TextView tekst(LinearLayout l, int maat, String t) {
        TextView v = new TextView(this);
        v.setTextSize(maat);
        v.setText(t);
        v.setPadding(0, 16, 0, 16);
        l.addView(v);
        return v;
    }

    @Override protected void onResume() { super.onResume(); SpiegelService.gewijzigd = () -> runOnUiThread(this::toon); toon(); }
    @Override protected void onPause() { SpiegelService.gewijzigd = null; super.onPause(); }

    @Override protected void onDestroy() {
        Shizuku.removeRequestPermissionResultListener(antwoord);
        Shizuku.removeBinderReceivedListener(komt);
        Shizuku.removeBinderDeadListener(gaat);
        super.onDestroy();
    }

    private void shizukuStap() {
        if (Zwart.stand() == Zwart.TOESTEMMING) {
            try { Shizuku.requestPermission(3); } catch (RuntimeException e) { shizuku.setText("Shizuku reageert niet: " + e.getMessage()); }
            return;
        }
        Intent app = getPackageManager().getLaunchIntentForPackage("moe.shizuku.privileged.api");
        startActivity(app != null ? app : new Intent(Intent.ACTION_VIEW, Uri.parse("https://shizuku.rikka.app/download/")));
    }

    private void wissel() {
        if (SpiegelService.actief) { stopService(new Intent(this, SpiegelService.class)); return; }
        String c = Sleutel.schoon(code.getText().toString());
        if (c.length() != 10) { status.setText("De koppelcode heeft 10 tekens."); return; }
        bewaard.edit().putString("code", c.substring(0, 5) + "-" + c.substring(5)).apply();
        startActivityForResult(getSystemService(MediaProjectionManager.class).createScreenCaptureIntent(), 1);
    }

    @Override protected void onActivityResult(int verzoek, int uitkomst, Intent data) {
        super.onActivityResult(verzoek, uitkomst, data);
        if (verzoek != 1) return;
        if (uitkomst != RESULT_OK || data == null) { status.setText("Geen toestemming om het scherm te delen."); return; }
        startForegroundService(new Intent(this, SpiegelService.class)
            .putExtra(SpiegelService.CODE, bewaard.getString("code", "")).putExtra(SpiegelService.UITKOMST, data));
    }

    private void toon() {
        knop.setText(SpiegelService.actief ? "Stop" : "Start");
        code.setEnabled(!SpiegelService.actief);
        status.setText(SpiegelService.status);
        int s = Zwart.stand();
        boolean er = getPackageManager().getLaunchIntentForPackage("moe.shizuku.privileged.api") != null;
        shizuku.setText(s == Zwart.KLAAR ? "Scherm echt uit: klaar voor gebruik"
            : s == Zwart.TOESTEMMING ? "Scherm echt uit: geef nog toestemming"
            : er ? "Scherm echt uit: start Shizuku eerst" : "Scherm echt uit: installeer Shizuku eerst");
        shizukuKnop.setText(s == Zwart.TOESTEMMING ? "Toestemming geven" : er ? "Shizuku openen" : "Shizuku downloaden");
        bediening.setText(BedieningService.nu != null ? "Bediening vanaf de Tesla: aan"
            : "Bediening vanaf de Tesla: uit\nZet bij Toegankelijkheid > Geinstalleerde apps Tesla Spiegel bediening aan. Meldt Android een beperkte instelling? Open dan App-info, tik op de drie puntjes en sta beperkte instellingen toe.");
    }
}
