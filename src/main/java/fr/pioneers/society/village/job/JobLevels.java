package fr.pioneers.society.village.job;

/**
 * 1.1.0 (lot 3) : les 10 niveaux d'un bloc metier (specification, Niveaux ; valeurs de depart H13, a equilibrer en jeu) : experience
 * totale, vitesse, habitants, usure d'outil, parcelles de travail en plus, rendement de recolte (jamais une fabrication).
 * <p>
 * 1.1.0 (lot 17) : les valeurs se lisent dans {@code data/pioneers/village/levels.json} (rechargees avec les donnees, {@code /reload} ;
 * ecrit par {@code T:gc/village/village_balance.py}) ; sans fichier, ou valeur fautive, les valeurs ci-dessous.
 */
public final class JobLevels {

    public static final int MAX = 10;
    static final int[] XP_DEFAULT = {0, 100, 250, 500, 900, 1500, 2400, 3600, 5200, 7500};
    static final int[] SPEED_DEFAULT = {100, 110, 120, 130, 140, 155, 170, 185, 200, 220};
    static final int[] WORKERS_DEFAULT = {1, 1, 1, 1, 2, 2, 2, 2, 2, 3};
    static final int[] WEAR_DEFAULT = {0, 0, 20, 20, 20, 20, 20, 40, 40, 40};
    static final int[] EXTRA_DEFAULT = {0, 0, 0, 1, 1, 1, 2, 2, 2, 2};
    static final int[] YIELD_DEFAULT = {0, 0, 0, 0, 0, 10, 10, 10, 20, 20};
    static int[] xp = XP_DEFAULT, speed = SPEED_DEFAULT, workers = WORKERS_DEFAULT, wear = WEAR_DEFAULT, extra = EXTRA_DEFAULT, yield = YIELD_DEFAULT;

    private JobLevels() {
    }

    /** Lit {@code levels.json} (null : valeurs par defaut). Chaque table a 10 valeurs ; l'experience croit depuis 0. */
    public static void load(@javax.annotation.Nullable com.google.gson.JsonObject o) {
        xp = table(o, "xp", XP_DEFAULT, 0, Integer.MAX_VALUE);
        if (xp[0] != 0) {
            xp = XP_DEFAULT;
        }
        for (int i = 1; i < MAX; i++) {
            if (xp[i] <= xp[i - 1]) {
                fr.pioneers.Pioneers.LOGGER.error("levels.json : experience non croissante, valeurs par defaut");
                xp = XP_DEFAULT;
                break;
            }
        }
        speed = table(o, "speed", SPEED_DEFAULT, 10, 1000);
        workers = table(o, "workers", WORKERS_DEFAULT, 1, 8);
        wear = table(o, "wear_saved", WEAR_DEFAULT, 0, 100);
        extra = table(o, "extra_works", EXTRA_DEFAULT, 0, 8);
        yield = table(o, "yield_bonus", YIELD_DEFAULT, 0, 300);
    }

    static int[] table(@javax.annotation.Nullable com.google.gson.JsonObject o, String key, int[] def, int min, int max) {
        if (o == null || !o.has(key) || !o.get(key).isJsonArray() || o.getAsJsonArray(key).size() != MAX) {
            if (o != null) {
                fr.pioneers.Pioneers.LOGGER.error("levels.json : « {} » absent ou sans {} valeurs, valeurs par defaut", key, MAX);
            }
            return def;
        }
        int[] out = new int[MAX];
        for (int i = 0; i < MAX; i++) {
            out[i] = Math.max(min, Math.min(max, o.getAsJsonArray(key).get(i).getAsInt()));
        }
        return out;
    }

    static int at(int[] t, int level) {
        return t[Math.max(1, Math.min(MAX, level)) - 1];
    }

    public static int level(int xpTotal) {
        int l = 1;
        for (int i = 1; i < xp.length; i++) {
            if (xpTotal >= xp[i]) {
                l = i + 1;
            }
        }
        return l;
    }

    /** Experience totale du niveau {@code level} (1..10). */
    public static int xpFor(int level) {
        return at(xp, level);
    }

    /** Vitesse en pourcents. */
    public static int speed(int level) {
        return at(speed, level);
    }

    /** Duree d'un geste de {@code base} ticks au niveau 1. */
    public static int ticks(int base, int level) {
        return Math.max(5, base * 100 / speed(level));
    }

    public static int workers(int level) {
        return at(workers, level);
    }

    /** Chance (sur 100) qu'un geste n'use pas l'outil. */
    public static int wearSaved(int level) {
        return at(wear, level);
    }

    /** Parcelles de travail en plus de la base du metier. */
    public static int extraWorks(int level) {
        return at(extra, level);
    }

    /** Rendement de recolte en pourcents de plus. */
    public static int yieldBonus(int level) {
        return at(yield, level);
    }
}
