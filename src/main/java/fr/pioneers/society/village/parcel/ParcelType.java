package fr.pioneers.society.village.parcel;

import java.util.Locale;

/**
 * 1.1.0 (lot 2) : ce qu'est une parcelle, d'apres les blocs inscrits dedans. Hauteurs par defaut et bornes (au-dessus / en dessous du sol)
 * de la specification, section Parcelles.
 */
public enum ParcelType {
    UNTYPED(16, 4, 32, 8, 0x9A9A9A),
    HOUSE(16, 4, 32, 8, 0xE0B050),
    BUILDING(16, 4, 32, 8, 0x5FA8E0),
    FIELD(8, 2, 16, 4, 0x7CC060),
    PEN(8, 2, 16, 4, 0xC09060),
    GROVE(40, 4, 64, 8, 0x3F9050),
    QUARRY(20, 30, 32, 64, 0xB0B0B8),
    FISHERY(4, 16, 8, 32, 0x50A0D0),
    SHAFT(0, 0, 0, 0, 0x806040),
    /** 1.1.0 (lot 18) : la parcelle de l'Hotel de ville. */
    HALL(16, 4, 32, 8, 0xF0D060),
    INVALID(16, 4, 32, 8, 0xE04040);

    public final int up, down, maxUp, maxDown, color;

    ParcelType(int up, int down, int maxUp, int maxDown, int color) {
        this.up = up;
        this.down = down;
        this.maxUp = maxUp;
        this.maxDown = maxDown;
        this.color = color;
    }

    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** Type d'une parcelle de travail d'apres son bloc de zone (« zone:<id> »). */
    public static ParcelType zone(String id) {
        return switch (id) {
            case "field" -> FIELD;
            case "pen" -> PEN;
            case "grove" -> GROVE;
            case "quarry" -> QUARRY;
            case "fishery" -> FISHERY;
            case "shaft" -> SHAFT;
            default -> INVALID;
        };
    }

    public static ParcelType byId(String id) {
        for (ParcelType t : values()) {
            if (t.id().equals(id)) {
                return t;
            }
        }
        return UNTYPED;
    }

    /** Demi-cote de la parcelle tracee d'elle-meme autour du bloc qui lui donne ce type (cote = 2 x + 1). */
    public int autoRadius() {
        return switch (this) {
            case PEN, FISHERY, QUARRY -> 5;
            case GROVE -> 7;
            default -> 4;
        };
    }

    public boolean work() {
        return this == FIELD || this == PEN || this == GROVE || this == QUARRY || this == FISHERY || this == SHAFT;
    }
}
