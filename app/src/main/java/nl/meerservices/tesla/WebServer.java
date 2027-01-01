package nl.meerservices.tesla;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Kleine webserver voor de verbindingstest. Geeft alleen de testpagina en testdata, geen gegevens van de telefoon. */
final class WebServer {
    interface Logboek { void regel(String tekst); }

    private final Logboek log;
    private final ExecutorService draden = Executors.newFixedThreadPool(8);
    private volatile ServerSocket poort;

    WebServer(Logboek log) { this.log = log; }

    /** Neemt de eerste vrije poort uit de lijst en geeft die terug. */
    int start(int... nummers) throws IOException {
        IOException fout = null;
        for (int n : nummers) {
            ServerSocket s = new ServerSocket();
            try {
                s.setReuseAddress(true);
                s.bind(new InetSocketAddress(n));
                luister(s);
                return n;
            } catch (IOException e) { fout = e; s.close(); }
        }
        throw fout == null ? new IOException("geen poort opgegeven") : fout;
    }

    private void luister(ServerSocket s) {
        poort = s;
        Thread t = new Thread(() -> {
            while (!s.isClosed()) {
                try { Socket c = s.accept(); draden.execute(() -> behandel(c)); }
                catch (Exception e) { if (!s.isClosed()) log.regel("Serverfout: " + e.getMessage()); }
            }
        }, "webserver");
        t.setDaemon(true);
        t.start();
    }

    void stop() {
        try { if (poort != null) poort.close(); } catch (IOException ignored) { }
        draden.shutdownNow();
    }

    /** Alleen apparaten op het eigen netwerk of de hotspot, niet vanaf internet. */
    static boolean toegestaan(InetAddress a) {
        return a.isSiteLocalAddress() || a.isLoopbackAddress() || a.isLinkLocalAddress();
    }

    private void behandel(Socket c) {
        try (Socket s = c) {
            if (!toegestaan(s.getInetAddress()) && !s.getInetAddress().equals(s.getLocalAddress())) return;
            s.setSoTimeout(8000);
            s.setTcpNoDelay(true);
            String kop = leesKop(s.getInputStream());
            int a = kop.indexOf(' '), b = kop.indexOf(' ', a + 1);
            if (a < 0 || b < 0) return;
            String pad = kop.substring(a + 1, b);
            String via = s.getLocalAddress().getHostAddress(), van = s.getInetAddress().getHostAddress();
            OutputStream uit = new BufferedOutputStream(s.getOutputStream(), 65536);
            if (pad.equals("/")) {
                log.regel("GELUKT: " + van + " opende de pagina via " + via);
                stuur(uit, "200 OK", "text/html; charset=utf-8", Pagina.html(via).getBytes(StandardCharsets.UTF_8));
            } else if (pad.startsWith("/ping")) {
                stuur(uit, "200 OK", "text/plain", "ok".getBytes(StandardCharsets.UTF_8));
            } else if (pad.startsWith("/data")) {
                byte[] blok = new byte[65536];
                new java.util.Random(1).nextBytes(blok);
                int keer = 128;                                  // 8 MB
                kop(uit, "200 OK", "application/octet-stream", (long) blok.length * keer);
                for (int i = 0; i < keer; i++) uit.write(blok);
            } else if (pad.startsWith("/uitslag?")) {
                String t = URLDecoder.decode(pad.substring(9), "UTF-8").replaceAll("[\\r\\n]", " ");
                log.regel(t.substring(0, Math.min(t.length(), 200)));
                stuur(uit, "200 OK", "text/plain", "ok".getBytes(StandardCharsets.UTF_8));
            } else {
                stuur(uit, "404 Not Found", "text/plain", "niet gevonden".getBytes(StandardCharsets.UTF_8));
            }
            uit.flush();
        } catch (Exception ignored) { }                          // verbroken verbinding
    }

    private static String leesKop(InputStream in) throws IOException {
        StringBuilder b = new StringBuilder();
        int c;
        while (b.length() < 16384 && (c = in.read()) >= 0) {
            b.append((char) c);
            if (c == '\n' && b.length() > 3 && b.charAt(b.length() - 3) == '\n') break;
        }
        int r = b.indexOf("\r\n");
        return r < 0 ? "" : b.substring(0, r);
    }

    private static void kop(OutputStream uit, String status, String type, long lengte) throws IOException {
        uit.write(("HTTP/1.1 " + status + "\r\nContent-Type: " + type + "\r\nContent-Length: " + lengte
            + "\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
    }

    private static void stuur(OutputStream uit, String status, String type, byte[] inhoud) throws IOException {
        kop(uit, status, type, inhoud.length);
        uit.write(inhoud);
    }
}
