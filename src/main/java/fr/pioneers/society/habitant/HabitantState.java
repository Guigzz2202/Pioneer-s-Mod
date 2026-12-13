package fr.pioneers.society.habitant;

import java.util.Locale;

/** 1.1.0 (lot 1) : ce que fait l'Habitant, tel que la fiche l'affiche (cle de langue {@code habitant.pioneers.state.<id>}). */
public enum HabitantState {
    IDLE, GOING_TO_WORK, WORKING, LOOKING_FOR_WORK, LEISURE, GOING_HOME, SLEEPING, FLEEING, HIDING, TRADING;

    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static HabitantState byOrdinal(int i) {
        HabitantState[] v = values();
        return i >= 0 && i < v.length ? v[i] : IDLE;
    }
}
