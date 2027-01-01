package nl.meerservices.tesla;

import java.util.ArrayList;
import java.util.List;

/** Houdt bij welke vingers op het scherm liggen. Los van Android, zodat het te testen is. */
final class Vingers {
    static final int NEER = 0, LOS = 1, BEWEEG = 2, STOP = 3, EXTRA_NEER = 5, EXTRA_LOS = 6;

    record Vinger(int id, float x, float y) { }
    interface Uitvoer { void gebeurtenis(int actie, int index, List<Vinger> vingers); }

    private final List<Vinger> lijst = new ArrayList<>();
    private final Uitvoer uit;

    Vingers(Uitvoer uit) { this.uit = uit; }

    void punt(int soort, int id, float x, float y) {
        if (soort == STOP) {
            if (!lijst.isEmpty()) uit.gebeurtenis(STOP, 0, List.copyOf(lijst));
            lijst.clear();
            return;
        }
        int n = -1;
        for (int i = 0; i < lijst.size(); i++) if (lijst.get(i).id == id) n = i;
        if (soort == NEER) {
            if (n >= 0 || lijst.size() >= 5) return;
            lijst.add(new Vinger(id, x, y));
            uit.gebeurtenis(lijst.size() == 1 ? NEER : EXTRA_NEER, lijst.size() - 1, List.copyOf(lijst));
        } else if (n >= 0) {
            lijst.set(n, new Vinger(id, x, y));
            if (soort == BEWEEG) uit.gebeurtenis(BEWEEG, 0, List.copyOf(lijst));
            else if (soort == LOS) {
                uit.gebeurtenis(lijst.size() == 1 ? LOS : EXTRA_LOS, n, List.copyOf(lijst));
                lijst.remove(n);
            }
        }
    }
}
