package nl.meerservices.tesla;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.Intent;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.Display;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import java.util.List;
import org.json.JSONObject;

/** Voert aanrakingen uit de Tesla uit. Werkt alleen zolang SpiegelService een verbinding heeft. */
public class BedieningService extends AccessibilityService {
    static volatile BedieningService nu;
    private final Handler hoofd = new Handler(Looper.getMainLooper());
    private GestureDescription.StrokeDescription lijn;
    private volatile View donker;
    private Aanraking aanraking;

    @Override protected void onServiceConnected() {
        aanraking = new Aanraking(this::stuk);
        nu = this;
        SpiegelService.bedieningGewijzigd();
    }

    @Override public boolean onUnbind(Intent i) {
        nu = null;
        zetDonker(false);
        SpiegelService.bedieningGewijzigd();
        return super.onUnbind(i);
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent e) { }
    @Override public void onInterrupt() { }

    boolean isDonker() { return donker != null; }

    void opdracht(JSONObject j) { hoofd.post(() -> voerUit(j)); }

    void donker(boolean aan) { hoofd.post(() -> { zetDonker(aan); SpiegelService.bedieningGewijzigd(); }); }

    void los() { hoofd.post(() -> { aanraking.los(); zetDonker(false); }); }

    private void voerUit(JSONObject j) {
        switch (j.optString("t")) {
            case "d", "m", "u" -> {
                Display d = getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY);
                DisplayMetrics m = new DisplayMetrics();
                d.getRealMetrics(m);
                aanraking.punt(j.optString("t").charAt(0), deel(j.optDouble("x")) * (m.widthPixels - 1), deel(j.optDouble("y")) * (m.heightPixels - 1));
            }
            case "terug" -> performGlobalAction(GLOBAL_ACTION_BACK);
            case "home" -> performGlobalAction(GLOBAL_ACTION_HOME);
            case "recent" -> performGlobalAction(GLOBAL_ACTION_RECENTS);
            default -> { }
        }
    }

    private static float deel(double v) { return Double.isNaN(v) ? 0 : (float) Math.max(0, Math.min(1, v)); }

    private boolean stuk(List<float[]> punten, boolean begin, boolean einde, int ms) {
        Path p = new Path();
        p.moveTo(punten.get(0)[0], punten.get(0)[1]);
        for (int i = 1; i < punten.size(); i++) p.lineTo(punten.get(i)[0], punten.get(i)[1]);
        try {
            lijn = begin || lijn == null ? new GestureDescription.StrokeDescription(p, 0, ms, !einde) : lijn.continueStroke(p, 0, ms, !einde);
            return dispatchGesture(new GestureDescription.Builder().addStroke(lijn).build(), new GestureResultCallback() {
                @Override public void onCompleted(GestureDescription g) { aanraking.klaar(); }
                @Override public void onCancelled(GestureDescription g) { lijn = null; aanraking.afgebroken(); }
            }, hoofd);
        } catch (RuntimeException e) { lijn = null; return false; }
    }

    /** Een onzichtbaar venster van 1 pixel dat de helderheid op het minimum zet. Het gedeelde beeld verandert niet. */
    private void zetDonker(boolean aan) {
        WindowManager w = getSystemService(WindowManager.class);
        if (!aan) {
            if (donker != null) { try { w.removeView(donker); } catch (RuntimeException ignored) { } donker = null; }
            return;
        }
        if (donker != null) return;
        WindowManager.LayoutParams l = new WindowManager.LayoutParams(1, 1, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
            PixelFormat.TRANSLUCENT);
        l.screenBrightness = 0f;
        View v = new View(this);
        try { w.addView(v, l); donker = v; } catch (RuntimeException ignored) { }
    }
}
