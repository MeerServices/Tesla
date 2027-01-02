package nl.meerservices.tesla;

import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.content.res.Configuration;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Handler;
import android.os.Bundle;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.view.Display;
import android.view.KeyEvent;
import android.view.Surface;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.json.JSONObject;
import org.webrtc.DataChannel;
import org.webrtc.DefaultVideoDecoderFactory;
import org.webrtc.DefaultVideoEncoderFactory;
import org.webrtc.EglBase;
import org.webrtc.IceCandidate;
import org.webrtc.MediaConstraints;
import org.webrtc.MediaStream;
import org.webrtc.MediaStreamTrack;
import org.webrtc.PeerConnection;
import org.webrtc.PeerConnectionFactory;
import org.webrtc.RtpParameters;
import org.webrtc.RtpReceiver;
import org.webrtc.RtpTransceiver;
import org.webrtc.SdpObserver;
import org.webrtc.SessionDescription;
import org.webrtc.SurfaceTextureHelper;
import org.webrtc.VideoSource;
import org.webrtc.VideoTrack;

/** Stuurt het telefoonscherm rechtstreeks naar de Tesla-browser. Alles loopt op een eigen draad. */
public class SpiegelService extends Service {
    static final String STOP = "stop", LICHT = "licht", CODE = "code", UITKOMST = "uitkomst";
    static volatile boolean actief;
    static volatile String status = "Staat uit";
    static volatile Runnable gewijzigd;
    private static final int MELDING = 1, MAX_PIXELS = 1000000;

    private final List<Postbus> posten = new ArrayList<>();
    private Handler werk;
    private HandlerThread draad;
    private Sleutel sleutel;
    private MediaProjection projectie;
    private VirtualDisplay scherm;
    private Surface vlak;
    private SurfaceTextureHelper textuur;
    private EglBase egl;
    private PeerConnectionFactory fabriek;
    private VideoSource bron;
    private VideoTrack spoor;
    private PeerConnection pc;
    private DataChannel kanaal;
    private Zwart zwart;
    private int tel;
    private PowerManager.WakeLock wakker;
    private static volatile SpiegelService nu;
    private String id, antwoord;
    private volatile boolean verbonden, gestopt;
    private boolean hapert, eerder;                              // eerder = er is al eens beeld geweest
    private int breedte, hoogte;

    @Override public IBinder onBind(Intent i) { return null; }

    private static void meld(String t) {
        status = t;
        Runnable r = gewijzigd;
        if (r != null) r.run();
    }

    @Override public int onStartCommand(Intent i, int vlaggen, int startId) {
        if (i == null || STOP.equals(i.getAction())) { stopSelf(); return START_NOT_STICKY; }
        if (LICHT.equals(i.getAction())) {
            if (actief && werk != null) werk.post(() -> zetDonker(false)); else stopSelf();
            return START_NOT_STICKY;
        }
        if (actief) return START_NOT_STICKY;
        actief = true;
        startForeground(MELDING, melding(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION | ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION);
        meld("Starten…");
        nu = this;
        draad = new HandlerThread("spiegel");
        draad.start();
        werk = new Handler(draad.getLooper());
        Intent uitkomst = i.getParcelableExtra(UITKOMST);
        String code = i.getStringExtra(CODE);
        werk.post(() -> {
            try { begin(code, uitkomst); }
            catch (Exception | UnsatisfiedLinkError e) { fout("Starten mislukt: " + e.getMessage()); }
        });
        return START_NOT_STICKY;
    }

    private String laatsteFout;
    private void fout(String t) { laatsteFout = t; stopSelf(); }

    private Notification melding() {
        NotificationManager m = getSystemService(NotificationManager.class);
        m.createNotificationChannel(new NotificationChannel("spiegel", "Spiegelen", NotificationManager.IMPORTANCE_LOW));
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(this, 1, new Intent(this, SpiegelService.class).setAction(STOP), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent licht = PendingIntent.getService(this, 2, new Intent(this, SpiegelService.class).setAction(LICHT), PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, "spiegel").setSmallIcon(android.R.drawable.ic_menu_share)
            .setContentTitle("Je scherm gaat naar de Tesla").setContentIntent(open).setOngoing(true)
            .addAction(new Notification.Action.Builder(null, "Stop", stop).build())
            .addAction(new Notification.Action.Builder(null, "Scherm licht", licht).build()).build();
    }

    private final Rijden rijden = new Rijden();
    private boolean zwartBeeld;
    /** Alleen de snelheid wordt gebruikt. Er wordt geen plaats bewaard of verstuurd. */
    private final LocationListener meter = new LocationListener() {
        @Override public void onLocationChanged(Location l) {
            if (l.hasSpeed()) rijden.meting(SystemClock.elapsedRealtime(), l.getSpeed());
            kijkRijden();
        }
        @Override public void onProviderDisabled(String p) { fout("Gestopt, want locatie staat uit. Zet locatie aan en start opnieuw."); }
        @Override public void onProviderEnabled(String p) { }
        @Override public void onStatusChanged(String p, int s, Bundle b) { }
    };

    private void kijkRijden() {
        if (gestopt || spoor == null || zwartBeeld == rijden.rijdt) return;
        zwartBeeld = rijden.rijdt;
        spoor.setEnabled(!zwartBeeld);                           // een uitgezet spoor stuurt zwart beeld
        if (zwartBeeld) zwart.raak(Vingers.STOP, 0, 0, 0);
        if (verbonden) meldVerbonden();
        stand();
    }

    private void meldVerbonden() { meld(zwartBeeld ? "Beeld uit tijdens het rijden" : "Verbonden met de Tesla"); }

    private void begin(String code, Intent uitkomst) throws Exception {
        sleutel = new Sleutel(code);
        zwart = new Zwart(this, werk, this::stand);
        PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(getApplicationContext()).createInitializationOptions());
        egl = EglBase.create();
        PeerConnectionFactory.Options o = new PeerConnectionFactory.Options();
        // Zonder netwerkbewaking bindt de bibliotheek geen verbinding aan een vast netwerk.
        // De Tesla zit op de hotspot, maar spreekt het mobiele adres van de telefoon aan.
        o.disableNetworkMonitor = true;
        fabriek = PeerConnectionFactory.builder().setOptions(o)
            .setVideoEncoderFactory(new DefaultVideoEncoderFactory(egl.getEglBaseContext(), true, true))
            .setVideoDecoderFactory(new DefaultVideoDecoderFactory(egl.getEglBaseContext())).createPeerConnectionFactory();
        bron = fabriek.createVideoSource(true);
        spoor = fabriek.createVideoTrack("scherm", bron);

        getSystemService(LocationManager.class).requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000, 0, meter, draad.getLooper());

        // Zonder dit valt het scherm vanzelf uit, en dan stopt Android het delen
        wakker = getSystemService(PowerManager.class).newWakeLock(PowerManager.SCREEN_DIM_WAKE_LOCK, "tesla:spiegel");
        wakker.acquire(6 * 60 * 60 * 1000L);
        projectie = getSystemService(MediaProjectionManager.class).getMediaProjection(Activity.RESULT_OK, uitkomst);
        projectie.registerCallback(new MediaProjection.Callback() {
            @Override public void onStop() { if (!gestopt) fout("Gestopt. Android stopt het delen als je de telefoon vergrendelt. Start het spiegelen opnieuw."); }
            @Override public void onCapturedContentResize(int b, int h) { maat(b, h); }
        }, werk);
        textuur = SurfaceTextureHelper.create("schermbeeld", egl.getEglBaseContext());
        bron.getCapturerObserver().onCapturerStarted(true);
        textuur.startListening(f -> bron.getCapturerObserver().onFrameCaptured(f));
        int[] s = schermmaat();
        reken(s[0], s[1]);
        textuur.setTextureSize(breedte, hoogte);
        vlak = new Surface(textuur.getSurfaceTexture());
        scherm = projectie.createVirtualDisplay("Tesla Spiegel", breedte, hoogte, 200,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, vlak, null, werk);

        String luister = sleutel.kanaal + "/tel";
        posten.add(new Postbus("broker.emqx.io", 8883, true, null, null, luister, this::post));
        posten.add(new Postbus("broker.hivemq.com", 8883, true, null, null, luister, this::post));
        posten.add(new Postbus("public.cloud.shiftr.io", 8883, true, "public", "public", luister, this::post));
        opnieuw();
        werk.post(groet);
        werk.post(ververs);
    }

    private int[] schermmaat() {
        Display d = getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY);
        DisplayMetrics m = new DisplayMetrics();
        d.getRealMetrics(m);
        return new int[] { m.widthPixels, m.heightPixels };
    }

    private void reken(int b, int h) {
        double f = Math.min(1, Math.sqrt((double) MAX_PIXELS / ((double) b * h)));
        breedte = Math.max(16, (int) (b * f) / 16 * 16);
        hoogte = Math.max(16, (int) (h * f) / 16 * 16);
    }

    private void maat(int b, int h) {                            // draaien of open- en dichtvouwen
        int ob = breedte, oh = hoogte;
        if (gestopt || scherm == null || b <= 0 || h <= 0) return;
        reken(b, h);
        if (ob == breedte && oh == hoogte) return;
        textuur.setTextureSize(breedte, hoogte);
        scherm.resize(breedte, hoogte, 200);
    }

    @Override public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        if (werk != null) werk.postDelayed(() -> { int[] s = schermmaat(); maat(s[0], s[1]); }, 300);
    }

    /** Een stilstaand scherm levert geen beelden. Zo ziet de Tesla toch meteen iets. */
    private final Runnable ververs = new Runnable() {
        @Override public void run() {
            if (gestopt) return;
            if (verbonden) textuur.forceFrame();
            if (++tel % 4 == 0) zwart.hartslag();
            rijden.klok(SystemClock.elapsedRealtime());
            kijkRijden();
            werk.postDelayed(this, 500);
        }
    };

    private final Runnable groet = new Runnable() {
        @Override public void run() {
            if (gestopt) return;
            if (pc == null) {
                boolean post = false;
                for (Postbus p : posten) post |= p.klaar;
                meld(post ? eerder ? "Wachten op de Tesla. Het beeld komt vanzelf terug." : "Tesla zoeken…" : "Geen internet voor het koppelen. Staat mobiele data aan?");
                stuur("hallo", null);
            }
            werk.postDelayed(this, 2000);
        }
    };

    private void stuur(String soort, String sdp) {
        try {
            JSONObject j = new JSONObject().put("soort", soort).put("id", id);
            if (sdp != null) j.put("sdp", sdp);
            String t = sleutel.dicht(j.toString());
            for (Postbus p : posten) p.stuur(sleutel.kanaal + "/auto", t);
        } catch (Exception ignored) { }
    }

    private void post(String t) {
        werk.post(() -> {
            if (gestopt) return;
            try {
                JSONObject j = new JSONObject(sleutel.open(t));
                if ("zoek".equals(j.optString("soort"))) {       // de Tesla is er weer: niet wachten op de volgende groet
                    if (hapert) opnieuw();
                    if (pc == null) stuur("hallo", null);
                    return;
                }
                if (!"aanbod".equals(j.optString("soort")) || !id.equals(j.optString("id"))) return;
                if (pc == null) neemAan(j.getString("sdp"));
                else if (antwoord != null) stuur("antwoord", antwoord);
            } catch (Exception ignored) { }                      // niet van onze Tesla
        });
    }

    /** Laat de Tesla weten of aanraken kan en of het scherm donker is. */
    static void bedieningGewijzigd() {
        SpiegelService s = nu;
        if (s != null && s.werk != null) s.werk.post(s::stand);
        Runnable r = gewijzigd;
        if (r != null) r.run();
    }

    private void stand() {
        if (!gestopt && zwart != null) zwart.zoek();
        if (gestopt || kanaal == null || kanaal.state() != DataChannel.State.OPEN) return;
        String t = "{\"bediening\":" + zwart.kan() + ",\"donker\":" + zwart.uit + ",\"rijdt\":" + zwartBeeld + "}";
        kanaal.send(new DataChannel.Buffer(ByteBuffer.wrap(t.getBytes(StandardCharsets.UTF_8)), false));
    }

    private void koppel(DataChannel d) {
        if (kanaal != null || !"bediening".equals(d.label())) return;
        kanaal = d;
        d.registerObserver(new DataChannel.Observer() {
            @Override public void onBufferedAmountChange(long l) { }
            @Override public void onStateChange() { werk.post(SpiegelService.this::stand); }
            @Override public void onMessage(DataChannel.Buffer b) {
                byte[] t = new byte[b.data.remaining()];
                b.data.get(t);
                if (!verbonden || t.length > 300) return;
                try {
                    JSONObject j = new JSONObject(new String(t, StandardCharsets.UTF_8));
                    werk.post(() -> opdracht(j));
                } catch (Exception ignored) { }
            }
        });
        stand();
    }

    private void opdracht(JSONObject j) {
        if (gestopt || !verbonden || zwartBeeld) return;
        String t = j.optString("t");
        switch (t) {
            case "d", "u", "m" -> {
                int[] s = schermmaat();
                zwart.raak(t.equals("d") ? Vingers.NEER : t.equals("u") ? Vingers.LOS : Vingers.BEWEEG, j.optInt("i") & 15,
                    deel(j.optDouble("x")) * (s[0] - 1), deel(j.optDouble("y")) * (s[1] - 1));
            }
            case "terug" -> zwart.toets(KeyEvent.KEYCODE_BACK);
            case "home" -> zwart.toets(KeyEvent.KEYCODE_HOME);
            case "recent" -> zwart.toets(KeyEvent.KEYCODE_APP_SWITCH);
            case "donker" -> zetDonker(j.optBoolean("aan"));
            default -> { }
        }
    }

    private static float deel(double v) { return Double.isNaN(v) ? 0 : (float) Math.max(0, Math.min(1, v)); }

    private void zetDonker(boolean aan) {
        if (gestopt) return;
        if (!zwart.zet(aan) && aan) meld("Scherm uitzetten lukt niet: " + zwart.fout);
        stand();
    }

    private void losLaten() {
        kanaal = null;
        if (zwart != null) { zwart.raak(Vingers.STOP, 0, 0, 0); zwart.zet(false); }
    }

    private void opnieuw() {
        losLaten();
        if (pc != null) { PeerConnection oud = pc; pc = null; oud.dispose(); }
        verbonden = hapert = false;
        antwoord = null;
        id = UUID.randomUUID().toString();
    }

    private void neemAan(String sdp) {
        meld("Tesla gevonden. Verbinden…");
        PeerConnection.RTCConfiguration c = new PeerConnection.RTCConfiguration(new ArrayList<>());
        c.sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN;
        c.continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_ONCE;
        final String deze = id;
        pc = fabriek.createPeerConnection(c, new Waarnemer(deze));
        if (pc == null) { opnieuw(); return; }
        pc.setRemoteDescription(new Stap(deze) {
            @Override void klaar() {
                for (RtpTransceiver t : pc.getTransceivers())
                    if (t.getMediaType() == MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO) {
                        t.setDirection(RtpTransceiver.RtpTransceiverDirection.SEND_ONLY);
                        t.getSender().setTrack(spoor, false);
                    }
                pc.createAnswer(new Stap(deze) {
                    @Override void gemaakt(SessionDescription s) {
                        pc.setLocalDescription(new Stap(deze) {
                            @Override void klaar() {
                                grenzen();
                                werk.postDelayed(() -> { if (deze.equals(id)) antwoorden(); }, 3000);
                            }
                        }, s);
                    }
                }, new MediaConstraints());
            }
        }, new SessionDescription(SessionDescription.Type.OFFER, sdp));
        werk.postDelayed(() -> { if (deze.equals(id) && !verbonden) { meld("Geen verbinding. Opnieuw proberen…"); opnieuw(); } }, 12000);
    }

    private void grenzen() {
        for (RtpTransceiver t : pc.getTransceivers()) {
            RtpParameters p = t.getSender().getParameters();
            for (RtpParameters.Encoding e : p.encodings) { e.maxBitrateBps = 6000000; e.maxFramerate = 30; }
            p.degradationPreference = RtpParameters.DegradationPreference.MAINTAIN_RESOLUTION;   // tekst moet leesbaar blijven
            if (!p.encodings.isEmpty()) t.getSender().setParameters(p);
        }
    }

    private void antwoorden() {
        if (pc == null || antwoord != null || pc.getLocalDescription() == null) return;
        antwoord = pc.getLocalDescription().description;
        stuur("antwoord", antwoord);
    }

    private abstract class Stap implements SdpObserver {
        private final String ronde;
        Stap(String r) { ronde = r; }
        void klaar() { }
        void gemaakt(SessionDescription s) { }
        private void als(Runnable r) { werk.post(() -> { if (!gestopt && pc != null && ronde.equals(id)) r.run(); }); }
        @Override public void onCreateSuccess(SessionDescription s) { als(() -> gemaakt(s)); }
        @Override public void onSetSuccess() { als(this::klaar); }
        @Override public void onCreateFailure(String f) { als(() -> { meld("Fout: " + f); opnieuw(); }); }
        @Override public void onSetFailure(String f) { als(() -> { meld("Fout: " + f); opnieuw(); }); }
    }

    private class Waarnemer implements PeerConnection.Observer {
        private final String ronde;
        Waarnemer(String r) { ronde = r; }
        @Override public void onConnectionChange(PeerConnection.PeerConnectionState s) {
            werk.post(() -> {
                if (gestopt || !ronde.equals(id)) return;
                verbonden = s == PeerConnection.PeerConnectionState.CONNECTED;
                hapert = s == PeerConnection.PeerConnectionState.DISCONNECTED;
                if (verbonden) { eerder = true; meldVerbonden(); }
                else if (s == PeerConnection.PeerConnectionState.FAILED) { meld("Verbinding weg. Opnieuw zoeken…"); opnieuw(); }
                else if (hapert) {
                    meld("Verbinding hapert…");
                    werk.postDelayed(() -> { if (!gestopt && ronde.equals(id) && hapert) opnieuw(); }, 4000);
                }
            });
        }
        @Override public void onIceGatheringChange(PeerConnection.IceGatheringState s) {
            if (s == PeerConnection.IceGatheringState.COMPLETE) werk.post(() -> { if (!gestopt && ronde.equals(id)) antwoorden(); });
        }
        @Override public void onSignalingChange(PeerConnection.SignalingState s) { }
        @Override public void onIceConnectionChange(PeerConnection.IceConnectionState s) { }
        @Override public void onIceConnectionReceivingChange(boolean b) { }
        @Override public void onIceCandidate(IceCandidate c) { }
        @Override public void onIceCandidatesRemoved(IceCandidate[] c) { }
        @Override public void onAddStream(MediaStream s) { }
        @Override public void onRemoveStream(MediaStream s) { }
        @Override public void onDataChannel(DataChannel d) { werk.post(() -> { if (!gestopt && ronde.equals(id)) koppel(d); }); }
        @Override public void onRenegotiationNeeded() { }
        @Override public void onAddTrack(RtpReceiver r, MediaStream[] s) { }
    }

    @Override public void onDestroy() {
        if (werk != null) {
            werk.post(() -> {
                gestopt = true;
                nu = null;
                getSystemService(LocationManager.class).removeUpdates(meter);
                losLaten();
                if (zwart != null) zwart.stop();
                if (wakker != null && wakker.isHeld()) wakker.release();
                if (sleutel != null && id != null) stuur("stop", null);
                for (Postbus p : posten) p.stop();
                if (scherm != null) scherm.release();
                if (projectie != null) projectie.stop();
                if (textuur != null) textuur.stopListening();
                if (pc != null) pc.dispose();
                if (spoor != null) spoor.dispose();
                if (bron != null) bron.dispose();
                if (vlak != null) vlak.release();
                if (textuur != null) textuur.dispose();
                if (fabriek != null) fabriek.dispose();
                if (egl != null) egl.release();
                actief = false;
                meld(laatsteFout == null ? "Staat uit" : laatsteFout);
                draad.quitSafely();
            });
        }
        super.onDestroy();
    }
}
