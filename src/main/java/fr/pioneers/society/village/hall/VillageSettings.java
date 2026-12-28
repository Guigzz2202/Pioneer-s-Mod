package fr.pioneers.society.village.hall;

import net.minecraft.nbt.CompoundTag;

/**
 * 1.1.0 (lot 2) : COMPORTEMENTS PAR DEFAUT d'un village de joueur, regles a l'Hotel de ville (specification, section Hotel de ville).
 * Heures en heures de jeu (0..23, 6 = lever du soleil).
 */
public final class VillageSettings {

    public boolean autoJob = true, autoHome = true, curfew, births = true, travelers = true, bellGather = true;
    public int wake = 6, workStart = 7, workEnd = 18, sleep = 21;
    /** 1.1.0 (lot 11) : sortes d'annonces envoyees aux gestionnaires (bits de {@code VillageNotices.Kind}). */
    public int notices = fr.pioneers.society.village.map.VillageNotices.ALL;
    /** 1.1.0 (lot 14) : politiques du village : un jour de repos par semaine ; les fetes de saison. */
    public boolean restDay, festivals = true;

    public CompoundTag save() {
        CompoundTag t = new CompoundTag();
        t.putBoolean("job", autoJob);
        t.putBoolean("home", autoHome);
        t.putBoolean("curfew", curfew);
        t.putBoolean("births", births);
        t.putBoolean("travelers", travelers);
        t.putBoolean("bell", bellGather);
        t.putIntArray("hours", new int[]{wake, workStart, workEnd, sleep});
        t.putInt("notices", notices);
        t.putBoolean("rest", restDay);
        t.putBoolean("fest", festivals);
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
        s.notices = t.contains("notices") ? t.getInt("notices") : fr.pioneers.society.village.map.VillageNotices.ALL;
        s.restDay = t.getBoolean("rest");
        s.festivals = !t.contains("fest") || t.getBoolean("fest");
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
            case "rest" -> restDay = !restDay;
            case "fest" -> festivals = !festivals;
            case "wake" -> wake += delta;
            case "work_start" -> workStart += delta;
            case "work_end" -> workEnd += delta;
            case "sleep" -> sleep += delta;
            default -> {
                //1.1.0 (lot 11) : « notice_<sorte> » coche ou decoche une sorte d'annonce
                if (key.startsWith("notice_")) {
                    for (fr.pioneers.society.village.map.VillageNotices.Kind k : fr.pioneers.society.village.map.VillageNotices.Kind.values()) {
                        if (k.id().equals(key.substring(7))) {
                            notices ^= k.bit();
                            return true;
                        }
                    }
                }
                return false;
            }
        }
        sanitize();
        return true;
    }
}
