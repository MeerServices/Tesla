package nl.meerservices.tesla;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;
import android.location.LocationManager;
import android.media.projection.MediaProjectionConfig;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import rikka.shizuku.Shizuku;

public class MainActivity extends Activity {
    private static final int ALLES = 1, MELDINGEN = 2, APP = 3, LOCATIE = 10;
    private static final String APPS = "apps", LAATSTE = "laatste";
    private TextView status;
    private EditText code;
    private Button alles, app, stop;
    private LinearLayout gekozen;
    private TextView shizuku;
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
        tekst(l, 26, "Tesla Spiegel 1.6");
        LinearLayout twee = new LinearLayout(this);
        alles = groot(twee);
        alles.setText("Spiegel\nalles");
        alles.setOnClickListener(v -> start(ALLES));
        app = groot(twee);
        app.setOnClickListener(v -> spiegelApp(laatste()));
        l.addView(twee);
        stop = new Button(this);
        stop.setTextSize(20);
        stop.setText("Stop");
        stop.setOnClickListener(v -> stopService(new Intent(this, SpiegelService.class)));
        l.addView(stop);
        status = tekst(l, 20, "");
        gekozen = new LinearLayout(this);
        gekozen.setOrientation(LinearLayout.VERTICAL);
        l.addView(gekozen);
        Button kies = new Button(this);
        kies.setText("Apps toevoegen of weghalen");
        kies.setOnClickListener(v -> kiesApps());
        l.addView(kies);
        tekst(l, 16, "1. Zet je hotspot en mobiele data aan en verbind de Tesla met je hotspot.\n2. Open in de Tesla: meerservices.github.io/Tesla/spiegel.html\n3. Typ hieronder de koppelcode van de Tesla. Dat hoeft maar een keer.\n4. Tik op Spiegel alles, of op een app om die meteen te openen.");
        code = new EditText(this);
        code.setHint("Koppelcode");
        code.setTextSize(24);
        code.setSingleLine(true);
        code.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        code.setText(bewaard.getString("code", ""));
        l.addView(code);
        shizuku = tekst(l, 18, "");
        shizukuKnop = new Button(this);
        shizukuKnop.setOnClickListener(v -> shizukuStap());
        l.addView(shizukuKnop);
        tekst(l, 14, "Ook bij Spiegel app is je hele scherm in de auto te zien, dus ook meldingen en andere apps die je opent. Geluid gaat via bluetooth. Rijd je, dan gaat het beeld in de auto vanzelf uit. Daarvoor meet de app je snelheid via de locatie. Die wordt niet bewaard of verstuurd.");
        ScrollView s = new ScrollView(this);
        s.setFitsSystemWindows(true);
        s.addView(l);
        setContentView(s);
        Shizuku.addRequestPermissionResultListener(antwoord);
        Shizuku.addBinderReceivedListener(komt);
        Shizuku.addBinderDeadListener(gaat);
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(new String[] { Manifest.permission.POST_NOTIFICATIONS }, MELDINGEN);
    }

    private TextView tekst(LinearLayout l, int maat, String t) {
        TextView v = new TextView(this);
        v.setTextSize(maat);
        v.setText(t);
        v.setPadding(0, 16, 0, 16);
        l.addView(v);
        return v;
    }

    @Override protected void onResume() { super.onResume(); toonApps(); SpiegelService.gewijzigd = () -> runOnUiThread(this::toon); toon(); }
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

    private Button groot(LinearLayout rij) {
        Button k = new Button(this);
        k.setTextSize(20);
        k.setAllCaps(false);
        k.setMaxLines(3);
        k.setEllipsize(TextUtils.TruncateAt.END);
        k.setMinHeight(punten(110));
        rij.addView(k, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1));
        return k;
    }

    private int punten(int dp) { return (int) (dp * getResources().getDisplayMetrics().density); }

    /** De gekozen apps die nog op de telefoon staan, in volgorde van toevoegen. */
    private List<String> apps() {
        List<String> l = new ArrayList<>();
        for (String p : bewaard.getString(APPS, "").split("\n"))
            if (!p.isEmpty() && getPackageManager().getLaunchIntentForPackage(p) != null) l.add(p);
        return l;
    }

    private String laatste() {
        List<String> l = apps();
        String p = bewaard.getString(LAATSTE, "");
        return l.contains(p) ? p : l.isEmpty() ? null : l.get(0);
    }

    private String naam(String pakket) {
        PackageManager m = getPackageManager();
        try { return m.getApplicationLabel(m.getApplicationInfo(pakket, 0)).toString(); }
        catch (PackageManager.NameNotFoundException e) { return pakket; }
    }

    private void toonApps() {
        gekozen.removeAllViews();
        for (String p : apps()) {
            Button k = new Button(this);
            k.setAllCaps(false);
            k.setTextSize(18);
            k.setText(naam(p));
            k.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
            try {
                Drawable i = getPackageManager().getApplicationIcon(p);
                i.setBounds(0, 0, punten(36), punten(36));
                k.setCompoundDrawablesRelative(i, null, null, null);
                k.setCompoundDrawablePadding(punten(12));
            } catch (PackageManager.NameNotFoundException ignored) { }
            k.setOnClickListener(v -> spiegelApp(p));
            gekozen.addView(k);
        }
        String l = laatste();
        app.setText(l == null ? "Spiegel\napp" : "Spiegel app\n" + naam(l));
    }

    private void kiesApps() {
        new Thread(() -> {
            PackageManager m = getPackageManager();
            List<String[]> lijst = new ArrayList<>();            // pakket en naam
            List<String> gehad = new ArrayList<>();
            for (ResolveInfo r : m.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)) {
                String p = r.activityInfo.packageName;
                if (p.equals(getPackageName()) || gehad.contains(p)) continue;
                gehad.add(p);
                lijst.add(new String[] { p, naam(p) });
            }
            lijst.sort((a, b) -> a[1].compareToIgnoreCase(b[1]));
            runOnUiThread(() -> { if (!isFinishing() && !isDestroyed()) toonKeuze(lijst); });
        }).start();
    }

    private void toonKeuze(List<String[]> lijst) {
        List<String> keuze = apps();
        CharSequence[] namen = new CharSequence[lijst.size()];
        boolean[] aan = new boolean[namen.length];
        for (int i = 0; i < namen.length; i++) { namen[i] = lijst.get(i)[1]; aan[i] = keuze.contains(lijst.get(i)[0]); }
        AlertDialog d = new AlertDialog.Builder(this).setTitle("Welke apps wil je spiegelen?")
            .setMultiChoiceItems(namen, aan, (x, i, ja) -> {
                String p = lijst.get(i)[0];
                keuze.remove(p);
                if (ja) keuze.add(p);
            })
            .setNegativeButton("Annuleren", null)
            .setPositiveButton("Opslaan", (x, i) -> { bewaard.edit().putString(APPS, TextUtils.join("\n", keuze)).apply(); toonApps(); })
            .create();
        d.getListView().setFastScrollEnabled(true);
        d.show();
    }

    private void spiegelApp(String pakket) {
        if (pakket == null) { kiesApps(); return; }
        bewaard.edit().putString(LAATSTE, pakket).apply();
        toonApps();
        start(APP);
    }

    private void open(String pakket) {
        Intent i = pakket == null ? null : getPackageManager().getLaunchIntentForPackage(pakket);
        if (i == null) { status.setText("Deze app staat niet meer op je telefoon."); return; }
        try { startActivity(i); } catch (RuntimeException e) { status.setText("Deze app opent niet: " + e.getMessage()); }
    }

    /** Vanaf Android 14 kan de app zelf om het hele scherm vragen. Dan vervalt het keuzemenu. */
    private Intent vraag() {
        MediaProjectionManager m = getSystemService(MediaProjectionManager.class);
        return Build.VERSION.SDK_INT >= 34 ? m.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay()) : m.createScreenCaptureIntent();
    }

    private void start(int soort) {
        if (SpiegelService.actief) { if (soort == APP) open(laatste()); return; }
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[] { Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION }, LOCATIE + soort);
            return;
        }
        if (!getSystemService(LocationManager.class).isProviderEnabled(LocationManager.GPS_PROVIDER)) {
            status.setText("Zet eerst locatie aan op je telefoon. Die is nodig om je snelheid te meten.");
            return;
        }
        String c = Sleutel.schoon(code.getText().toString());
        if (c.length() != 10) { status.setText("De koppelcode heeft 10 tekens."); return; }
        bewaard.edit().putString("code", c.substring(0, 5) + "-" + c.substring(5)).apply();
        startActivityForResult(vraag(), soort);
    }

    @Override public void onRequestPermissionsResult(int verzoek, String[] wat, int[] uitkomst) {
        super.onRequestPermissionsResult(verzoek, wat, uitkomst);
        if (verzoek < LOCATIE || uitkomst.length == 0) return;
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) start(verzoek - LOCATIE);
        else status.setText("Geef Tesla Spiegel toegang tot je exacte locatie via Instellingen, Apps, Tesla Spiegel, Rechten. Die is nodig om je snelheid te meten.");
    }

    @Override protected void onActivityResult(int verzoek, int uitkomst, Intent data) {
        super.onActivityResult(verzoek, uitkomst, data);
        if (verzoek != ALLES && verzoek != APP) return;
        if (uitkomst != RESULT_OK || data == null) { status.setText("Geen toestemming om het scherm te delen."); return; }
        startForegroundService(new Intent(this, SpiegelService.class)
            .putExtra(SpiegelService.CODE, bewaard.getString("code", "")).putExtra(SpiegelService.UITKOMST, data));
        // Even wachten: de dienst moet lopen voordat deze app naar de achtergrond gaat
        if (verzoek == APP) new Handler(Looper.getMainLooper()).postDelayed(() -> { if (SpiegelService.actief) open(laatste()); }, 800);
    }

    private void toon() {
        alles.setEnabled(!SpiegelService.actief);
        stop.setVisibility(SpiegelService.actief ? View.VISIBLE : View.GONE);
        code.setEnabled(!SpiegelService.actief);
        status.setText(SpiegelService.status);
        int s = Zwart.stand();
        boolean er = getPackageManager().getLaunchIntentForPackage("moe.shizuku.privileged.api") != null;
        shizuku.setText(s == Zwart.KLAAR ? "Aanraken en scherm uit: klaar voor gebruik"
            : s == Zwart.TOESTEMMING ? "Aanraken en scherm uit: geef nog toestemming"
            : er ? "Aanraken en scherm uit: start Shizuku eerst" : "Aanraken en scherm uit: installeer Shizuku eerst");
        shizukuKnop.setText(s == Zwart.TOESTEMMING ? "Toestemming geven" : er ? "Shizuku openen" : "Shizuku downloaden");
    }
}
