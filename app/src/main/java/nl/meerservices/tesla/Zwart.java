package nl.meerservices.tesla;

import android.content.ComponentName;
import android.content.Context;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.IBinder;
import android.os.RemoteException;
import rikka.shizuku.Shizuku;

/** Koppeling met Shizuku. Alle methoden lopen op de draad van SpiegelService. */
final class Zwart {
    static final int GEEN = 0, TOESTEMMING = 1, KLAAR = 2;

    private final Handler werk;
    private final Runnable veranderd;
    private final Shizuku.UserServiceArgs wat;
    private IScherm dienst;
    private boolean gevraagd;
    boolean uit;
    String fout = "";

    private final ServiceConnection lijn = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName n, IBinder b) {
            werk.post(() -> { dienst = b != null && b.pingBinder() ? IScherm.Stub.asInterface(b) : null; veranderd.run(); });
        }
        @Override public void onServiceDisconnected(ComponentName n) {
            werk.post(() -> { dienst = null; gevraagd = false; uit = false; veranderd.run(); });
        }
    };
    private final Shizuku.OnBinderReceivedListener komt;

    Zwart(Context c, Handler werk, Runnable veranderd) {
        this.werk = werk;
        this.veranderd = veranderd;
        wat = new Shizuku.UserServiceArgs(new ComponentName(c.getPackageName(), SchermDienst.class.getName()))
            .daemon(false).processNameSuffix("scherm").debuggable(false).version(13);
        komt = () -> werk.post(this::zoek);
        Shizuku.addBinderReceivedListenerSticky(komt);
    }

    static int stand() {
        try {
            if (!Shizuku.pingBinder()) return GEEN;
            return Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED ? KLAAR : TOESTEMMING;
        } catch (RuntimeException e) { return GEEN; }
    }

    boolean kan() { return dienst != null; }

    void zoek() {
        if (dienst != null || gevraagd || stand() != KLAAR) return;
        try { gevraagd = true; Shizuku.bindUserService(wat, lijn); } catch (RuntimeException e) { gevraagd = false; fout = String.valueOf(e.getMessage()); }
    }

    boolean zet(boolean aan) {
        if (dienst == null) return false;
        try {
            if (aan) { fout = dienst.uit(); uit = fout.isEmpty(); return uit; }
            if (uit) dienst.aan();
            uit = false;
            return true;
        } catch (RemoteException | RuntimeException e) { uit = false; fout = String.valueOf(e.getMessage()); return false; }
    }

    void raak(int soort, int vinger, float x, float y) {
        if (dienst != null) try { dienst.raak(soort, vinger, x, y); } catch (RemoteException | RuntimeException ignored) { }
    }

    void toets(int code) {
        if (dienst != null) try { dienst.toets(code); } catch (RemoteException | RuntimeException ignored) { }
    }

    void hartslag() {
        if (dienst != null) try { dienst.hartslag(); } catch (RemoteException | RuntimeException ignored) { }
    }

    void stop() {
        zet(false);
        Shizuku.removeBinderReceivedListener(komt);
        if (gevraagd) try { Shizuku.unbindUserService(wat, lijn, true); } catch (RuntimeException ignored) { }
        dienst = null;
    }
}
