package fr.pioneers.society.village.hall;

import net.minecraft.nbt.CompoundTag;

/**
 * 1.1.0 (lot 2) : COMPORTEMENTS PAR DEFAUT d'un village de joueur, regles a l'Hotel de ville (specification, section Hotel de ville).
 * Heures en heures de jeu (0..23, 6 = lever du soleil).
 */
public final class VillageSettings {

    public boolean autoJob = true, autoHome = true, curfew, births = true, travelers = true, bellGather = true;
    public int wake = 6, workStart = 7, workEnd = 18, sleep = 21;

    public CompoundTag save() {
        CompoundTag t = new CompoundTag();
        t.putBoolean("job", autoJob);
        t.putBoolean("home", autoHome);
        t.putBoolean("curfew", curfew);
        t.putBoolean("births", births);
        t.putBoolean("travelers", travelers);
        t.putBoolean("bell", bellGather);
        t.putIntArray("hours", new int[]{wake, workStart, workEnd, sleep});
        return t;
    }

    public static VillageSettings load(CompoundTag t) {
        VillageSettings s = new VillageSettings();
        if (t.isEmpty()) {
            return s;
        }
        s.autoJob = t.getBoolean("job");
        s.autoHome = t.getBoolean("home");
        s.curfew = t.getBoolean("curfew");
        s.births = t.getBoolean("births");
        s.travelers = t.getBoolean("travelers");
        s.bellGather = t.getBoolean("bell");
        int[] h = t.getIntArray("hours");
        if (h.length == 4) {
            s.wake = h[0];
            s.workStart = h[1];
            s.workEnd = h[2];
            s.sleep = h[3];
        }
        s.sanitize();
        return s;
    }

    /** Heures coherentes : lever < debut du travail < fin du travail < coucher, dans 0..23. */
    public void sanitize() {
        wake = clamp(wake, 3, 9);
        workStart = clamp(workStart, wake, 12);
        workEnd = clamp(workEnd, workStart + 4, 21);
        sleep = clamp(sleep, workEnd + 1, 23);
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    /** Reglage par son nom (paquet de l'ecran) : bascule un interrupteur ou decale une heure de {@code delta}. */
    public boolean apply(String key, int delta) {
        switch (key) {
            case "job" -> autoJob = !autoJob;
            case "home" -> autoHome = !autoHome;
            case "curfew" -> curfew = !curfew;
            case "births" -> births = !births;
            case "travelers" -> travelers = !travelers;
            case "bell" -> bellGather = !bellGather;
            case "wake" -> wake += delta;
            case "work_start" -> workStart += delta;
            case "work_end" -> workEnd += delta;
            case "sleep" -> sleep += delta;
            default -> {
                return false;
            }
        }
        sanitize();
        return true;
    }
}
