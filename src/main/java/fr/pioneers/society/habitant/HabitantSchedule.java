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
        return phase(dayTime, early, 6, 7, 18, 21);
    }

    /** 1.1.0 (lot 2) : journee aux horaires d'un village (lever, debut et fin du travail, coucher), repas a midi. */
    public static Phase phase(long dayTime, boolean early, int wake, int workStart, int workEnd, int sleep) {
        int h = (hour(dayTime) + (early ? 1 : 0)) % 24;
        if (h >= sleep || h < wake) {
            return Phase.SLEEP;
        }
        if (h < workStart) {
            return Phase.MORNING;
        }
        if (h == 12 && workStart < 12 && workEnd > 13) {
            return Phase.MEAL;
        }
        if (h < workEnd) {
            return Phase.WORK;
        }
        return Phase.LEISURE;
    }

    /** Jour de jeu (un jour commence a 6 h). */
    public static long day(long dayTime) {
        return Math.floorDiv(dayTime, 24000L);
    }

    /** 1.1.0 (lot 14) : jour de repos (reglage de l'HDV) : le septieme jour de chaque semaine. */
    public static boolean restDay(long day) {
        return Math.floorMod(day, 7L) == 6L;
    }
}
