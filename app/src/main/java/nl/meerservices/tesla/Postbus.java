package nl.meerservices.tesla;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/** Kleine MQTT-client, alleen voor de kennismaking tussen telefoon en Tesla. Herstelt zichzelf. */
final class Postbus {
    private final String host, naam, geheim, luister;
    private final int poort;
    private final boolean tls;
    private final Consumer<String> ontvang;
    private final ExecutorService zender = Executors.newSingleThreadExecutor();
    private volatile boolean stop;
    private volatile Socket socket;
    volatile boolean klaar;

    Postbus(String host, int poort, boolean tls, String naam, String geheim, String luister, Consumer<String> ontvang) {
        this.host = host; this.poort = poort; this.tls = tls; this.naam = naam; this.geheim = geheim;
        this.luister = luister; this.ontvang = ontvang;
        Thread t = new Thread(this::loop, "postbus-" + host);
        t.setDaemon(true);
        t.start();
    }

    void stuur(String onderwerp, String bericht) {
        if (stop || !klaar) return;
        zender.execute(() -> {
            try {
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                tekst(b, onderwerp);
                b.write(bericht.getBytes(StandardCharsets.UTF_8));
                pakket(0x30, b.toByteArray());
            } catch (IOException e) { sluit(); }
        });
    }

    void stop() { stop = true; zender.execute(this::sluit); zender.shutdown(); }

    private void sluit() { try { Socket s = socket; if (s != null) s.close(); } catch (IOException ignored) { } }

    private void loop() {
        while (!stop) {
            try { verbind(); } catch (Exception ignored) { }
            klaar = false;
            sluit();
            try { Thread.sleep(3000); } catch (InterruptedException e) { return; }
        }
    }

    private void verbind() throws IOException {
        Socket s = new Socket();
        socket = s;
        s.connect(new InetSocketAddress(host, poort), 10000);
        s.setSoTimeout(15000);
        if (tls) {
            SSLSocket v = (SSLSocket) ((SSLSocketFactory) SSLSocketFactory.getDefault()).createSocket(s, host, poort, true);
            SSLParameters p = v.getSSLParameters();
            p.setEndpointIdentificationAlgorithm("HTTPS");       // controleer dat dit echt de server is
            v.setSSLParameters(p);
            v.startHandshake();
            socket = s = v;
        }
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        tekst(b, "MQTT");
        b.write(4); b.write(naam == null ? 2 : 0xc2); b.write(0); b.write(60);
        tekst(b, "tt" + UUID.randomUUID().toString().replace("-", "").substring(0, 12));
        if (naam != null) { tekst(b, naam); tekst(b, geheim); }
        pakket(0x10, b.toByteArray());
        DataInputStream in = new DataInputStream(s.getInputStream());
        while (!stop) {
            int type;
            try { type = in.readUnsignedByte() >> 4; }
            catch (java.net.SocketTimeoutException e) {          // stil: laat merken dat we er nog zijn
                if (!klaar) throw e;
                pakket(0xc0, new byte[0]);
                type = in.readUnsignedByte() >> 4;
            }
            int l = 0, m = 1, c;
            do { c = in.readUnsignedByte(); l += (c & 127) * m; m *= 128; } while ((c & 128) != 0);
            if (l > 300000) throw new IOException("te groot");
            byte[] d = new byte[l];
            in.readFully(d);
            if (type == 2) {
                if (d[1] != 0) throw new IOException("geweigerd");
                ByteArrayOutputStream o = new ByteArrayOutputStream();
                o.write(0); o.write(1); tekst(o, luister); o.write(0);
                pakket(0x82, o.toByteArray());
            } else if (type == 9) {
                if ((d[2] & 0x80) != 0) throw new IOException("geweigerd");
                klaar = true;
            } else if (type == 3) {
                int t = ((d[0] & 255) << 8) + (d[1] & 255) + 2;
                ontvang.accept(new String(d, t, l - t, StandardCharsets.UTF_8));
            }
        }
    }

    private static void tekst(ByteArrayOutputStream b, String t) throws IOException {
        byte[] x = t.getBytes(StandardCharsets.UTF_8);
        b.write(x.length >> 8); b.write(x.length & 255); b.write(x);
    }

    private synchronized void pakket(int type, byte[] d) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        b.write(type);
        int n = d.length;
        do { int x = n % 128; n /= 128; b.write(n > 0 ? x | 128 : x); } while (n > 0);
        b.write(d);
        OutputStream o = socket.getOutputStream();
        o.write(b.toByteArray());
        o.flush();
    }
}
