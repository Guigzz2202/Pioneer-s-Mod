package fr.pioneers.society.habitant;

import java.util.Locale;

/**
 * 1.1.0 (lot 1) : BESOINS et HUMEUR (regles pures). Cinq besoins de 0 a 100 ; l'humeur (0..10) en est la moyenne. Au lot 1, Dormir,
 * Surete et Travail sont calcules ; Manger et Confort restent neutres (70) jusqu'aux lots des repas (6) et des maisons (2).
 * <p>
 * 1.1.0 (lot 14) : Confort = la Maison ou il dort ({@link HabitantComfort}) ; l'humeur gagne 1 un jour de fete et perd 2 en deuil ; elle
 * regle la vitesse du travail ({@link #speed}) ; trois soirs de suite a 2 ou moins, l'habitant quitte le village ({@link #LEAVE_DAYS}).
 */
public final class HabitantNeeds {

    public enum Need {
        FOOD, SLEEP, SAFETY, COMFORT, WORK;

        public String id() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    public static final int NEUTRAL = 70;

    private HabitantNeeds() {
    }

    /** Dormir : 100 s'il a dormi la nuit derniere, -35 par nuit manquee. */
    public static int sleep(long today, long sleptDay) {
        if (sleptDay < 0) {
            return NEUTRAL;
        }
        long missed = Math.max(0, today - sleptDay - 1);
        return (int) Math.max(0, 100 - 35 * missed);
    }

    /** Surete : faible apres une blessure (3 jours), tres faible pendant un raid. */
    public static int safety(long today, long hurtDay, boolean raid) {
        if (raid) {
            return 10;
        }
        return today - hurtDay < 3 ? 30 : 90;
    }

    /** Travail : un poste = 85, un niais = 60, sans emploi = 40. */
    /**
     * 1.1.0 (lot 6) : nourriture : repas de la Cuisine du village pris aujourd'hui = 100, hier = 60, avant = 20 ; un village sans Cuisine
     * (ou un village sauvage) reste neutre (on ne punit pas un debut de partie).
     */
    public static int food(long today, long ateDay, boolean kitchen) {
        if (!kitchen) {
            return NEUTRAL;
        }
        long d = today - ateDay;
        return d <= 0 ? 100 : d == 1 ? 60 : 20;
    }

    public static int work(boolean hasJob, boolean nitwit) {
        return hasJob ? 85 : nitwit ? 60 : 40;
    }

    /** 1.1.0 (lot 14) : humeur a laquelle un soir compte comme malheureux, et soirs de suite avant le depart. */
    public static final int UNHAPPY = 2, LEAVE_DAYS = 3;

    /** 1.1.0 (lot 14) : vitesse du travail selon l'humeur, en pour cent (70 a 115). */
    public static int speed(int mood) {
        return mood <= 2 ? 70 : mood <= 4 ? 85 : mood <= 7 ? 100 : mood <= 9 ? 110 : 115;
    }

    /** 1.1.0 (lot 14) : duree d'un geste a cette humeur (au moins un tick). */
    public static int ticks(int base, int mood) {
        return Math.max(1, Math.round(base * 100F / speed(mood)));
    }

    /** 1.1.0 (lot 14) : humeur avec la fete (+1) et le deuil (-2), de 0 a 10. */
    public static int mood(int[] needs, boolean festival, boolean mourning) {
        return Math.max(0, Math.min(10, mood(needs) + (festival ? 1 : 0) - (mourning ? 2 : 0)));
    }

    /** Humeur 0..10 : moyenne des besoins. */
    public static int mood(int[] needs) {
        int s = 0;
        for (int n : needs) {
            s += n;
        }
        return Math.round(s / (float) needs.length / 10F);
    }
}
