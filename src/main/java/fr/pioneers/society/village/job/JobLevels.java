package fr.pioneers.society.village.job;

/**
 * 1.1.0 (lot 3) : les 10 niveaux d'un bloc metier (specification, Niveaux ; valeurs de depart H13, a equilibrer en jeu) : experience
 * totale, vitesse, habitants, usure d'outil, parcelles de travail en plus, rendement de recolte (jamais une fabrication).
 */
public final class JobLevels {

    public static final int MAX = 10;
    static final int[] XP = {0, 100, 250, 500, 900, 1500, 2400, 3600, 5200, 7500};
    static final int[] SPEED = {100, 110, 120, 130, 140, 155, 170, 185, 200, 220};

    private JobLevels() {
    }

    public static int level(int xp) {
        int l = 1;
        for (int i = 1; i < XP.length; i++) {
            if (xp >= XP[i]) {
                l = i + 1;
            }
        }
        return l;
    }

    /** Experience totale du niveau {@code level} (1..10). */
    public static int xpFor(int level) {
        return XP[Math.max(1, Math.min(MAX, level)) - 1];
    }

    /** Vitesse en pourcents. */
    public static int speed(int level) {
        return SPEED[Math.max(1, Math.min(MAX, level)) - 1];
    }

    /** Duree d'un geste de {@code base} ticks au niveau 1. */
    public static int ticks(int base, int level) {
        return Math.max(5, base * 100 / speed(level));
    }

    public static int workers(int level) {
        return level >= 10 ? 3 : level >= 5 ? 2 : 1;
    }

    /** Chance (sur 100) qu'un geste n'use pas l'outil. */
    public static int wearSaved(int level) {
        return level >= 8 ? 40 : level >= 3 ? 20 : 0;
    }

    /** Parcelles de travail en plus de la base du metier. */
    public static int extraWorks(int level) {
        return level >= 7 ? 2 : level >= 4 ? 1 : 0;
    }

    /** Rendement de recolte en pourcents de plus. */
    public static int yieldBonus(int level) {
        return level >= 9 ? 20 : level >= 6 ? 10 : 0;
    }
}
