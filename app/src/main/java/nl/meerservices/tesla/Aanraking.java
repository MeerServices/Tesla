package nl.meerservices.tesla;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/** Maakt van losse aanraakpunten aaneengesloten stukjes gebaar. Los van Android, zodat het te testen is. */
final class Aanraking {
    interface Uitvoer { boolean stuk(List<float[]> punten, boolean begin, boolean einde, int ms); }

    private record Punt(char soort, float x, float y) { }

    private final Uitvoer uit;
    private final ArrayDeque<Punt> rij = new ArrayDeque<>();
    private boolean bezig, beneden;
    private float cx, cy;

    Aanraking(Uitvoer uit) { this.uit = uit; }

    /** soort: d = neer, m = bewegen, u = los */
    void punt(char soort, float x, float y) { rij.add(new Punt(soort, x, y)); pomp(); }

    void los() { if (beneden || !rij.isEmpty()) { rij.add(new Punt('u', cx, cy)); pomp(); } }

    void klaar() { bezig = false; if (beneden || !rij.isEmpty()) pomp(); }

    void afgebroken() {                                          // wacht op de volgende aanraking
        bezig = false; beneden = false;
        while (!rij.isEmpty() && rij.peek().soort != 'd') rij.poll();
        if (!rij.isEmpty()) pomp();
    }

    private void pomp() {
        if (bezig) return;
        List<float[]> p = new ArrayList<>();
        boolean begin = !beneden, einde = false;
        if (begin) {
            while (!rij.isEmpty() && rij.peek().soort != 'd') rij.poll();
            Punt d = rij.poll();
            if (d == null) return;
            cx = d.x; cy = d.y;
            p.add(new float[] { cx, cy });
        } else {
            p.add(new float[] { cx, cy });
            while (!rij.isEmpty() && rij.peek().soort == 'm') {
                Punt m = rij.poll();
                if (m.x == cx && m.y == cy) continue;
                cx = m.x; cy = m.y;
                p.add(new float[] { cx, cy });
            }
            if (!rij.isEmpty()) {
                einde = true;
                if (rij.peek().soort == 'u') rij.poll();         // bij een nieuwe 'd' ontbrak het loslaten
            }
        }
        bezig = true;
        beneden = !einde;
        if (!uit.stuk(p, begin, einde, begin ? 16 : 32)) { bezig = false; beneden = false; rij.clear(); }
    }
}
