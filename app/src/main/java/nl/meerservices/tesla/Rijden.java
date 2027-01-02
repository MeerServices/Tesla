package nl.meerservices.tesla;

/** Bepaalt uit losse snelheidsmetingen of de auto rijdt. Snelheid in meter per seconde, tijd in milliseconden. */
final class Rijden {
    static final float RIJDT = 2, STAAT = 1;
    static final long STIL = 3000, VEROUDERD = 180000;
    private int snel;
    private long stilSinds = -1, laatst;
    boolean rijdt;

    void meting(long tijd, float snelheid) {
        if (snelheid >= RIJDT) {                                 // twee keer, want een enkele meting kan een uitschieter zijn
            stilSinds = -1;
            if (++snel >= 2) rijdt = true;
        } else {
            snel = 0;
            if (snelheid >= STAAT) stilSinds = -1;
            else if (stilSinds < 0) stilSinds = tijd;
            else if (tijd - stilSinds >= STIL) rijdt = false;
        }
        laatst = tijd;
    }

    /** In een tunnel blijft het beeld uit. Pas na lang geen ontvangst, zoals in een garage, mag het weer aan. */
    void klok(long tijd) { if (rijdt && tijd - laatst > VEROUDERD) { rijdt = false; snel = 0; stilSinds = -1; } }
}
