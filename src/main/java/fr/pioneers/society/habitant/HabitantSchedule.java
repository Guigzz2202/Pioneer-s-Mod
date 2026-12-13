package fr.pioneers.society.habitant;

/**
 * 1.1.0 (lot 1) : la JOURNEE d'un habitant (regles pures). Heure de jeu : 0 = 6 h. Lever 6 h, travail 7 h - 12 h et 13 h - 18 h, repas
 * a midi, temps libre 18 h - 21 h, sommeil 21 h - 6 h ; un Matinal avance tout d'une heure. Les horaires reglables arrivent avec l'Hotel
 * de ville (lot 2).
 */
public final class HabitantSchedule {

    public enum Phase {
        MORNING, WORK, MEAL, LEISURE, SLEEP
    }

    private HabitantSchedule() {
    }

    /** Heure du jour (0..23) pour un temps de jour vanilla. */
    public static int hour(long dayTime) {
        return (int) ((Math.floorMod(dayTime, 24000L) / 1000L + 6L) % 24L);
    }

    public static Phase phase(long dayTime, boolean early) {
        int h = (hour(dayTime) + (early ? 1 : 0)) % 24;
        if (h >= 21 || h < 6) {
            return Phase.SLEEP;
        }
        if (h < 7) {
            return Phase.MORNING;
        }
        if (h == 12) {
            return Phase.MEAL;
        }
        if (h < 18) {
            return Phase.WORK;
        }
        return Phase.LEISURE;
    }

    /** Jour de jeu (un jour commence a 6 h). */
    public static long day(long dayTime) {
        return Math.floorDiv(dayTime, 24000L);
    }
}
