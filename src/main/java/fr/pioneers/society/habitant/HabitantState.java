package fr.pioneers.society.habitant;

import java.util.Locale;

/** 1.1.0 (lot 1) : ce que fait l'Habitant, tel que la fiche l'affiche (cle de langue {@code habitant.pioneers.state.<id>}). */
public enum HabitantState {
    IDLE, GOING_TO_WORK, WORKING, LOOKING_FOR_WORK, LEISURE, GOING_HOME, SLEEPING, FLEEING, HIDING, TRADING,
    //1.1.0 (lot 14) : en fin de liste (etat envoye par son rang)
    EATING, SITTING, CELEBRATING, LEAVING,
    //1.1.0 (lot 15)
    FOLLOWING, WAITING, GATHERING,
    //1.1.0 (lot 19) : ou il se tient sans rien avoir a faire (HabitantPlaces)
    AT_WORK, AT_HOME, AT_HALL, AT_BELL, AT_CAMP, HEADING;

    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static HabitantState byOrdinal(int i) {
        HabitantState[] v = values();
        return i >= 0 && i < v.length ? v[i] : IDLE;
    }
}
