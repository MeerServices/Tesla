package nl.meerservices.tesla;

interface IScherm {
    void destroy() = 16777114;
    /** Leeg als het lukte, anders de foutmelding. */
    String uit() = 1;
    void aan() = 2;
    void hartslag() = 3;
    /** soort: 0 = neer, 1 = los, 2 = bewegen, 3 = alles loslaten */
    oneway void raak(int soort, int vinger, float x, float y) = 4;
    oneway void toets(int code) = 5;
}
