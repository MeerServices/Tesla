package nl.meerservices.tesla;

interface IScherm {
    void destroy() = 16777114;
    /** Leeg als het lukte, anders de foutmelding. */
    String uit() = 1;
    void aan() = 2;
    void hartslag() = 3;
}
