package fr.pioneers.society.habitant;

import java.util.UUID;
import javax.annotation.Nullable;

/**
 * 1.1.0 (lot 1, retour de Guillaume du 14/12/2026 : habitants humains, hommes et femmes, peaux et cheveux varies) : APPARENCE d'un
 * habitant, tiree de son UUID (la meme au serveur et au client, sans paquet) : sexe, teinte de peau, yeux, coiffure, couleur des cheveux
 * (grise ou blanche pour un ancien), barbe. Textures : {@code T:village/habitant_skins.py} ; memes tables que l'apercu
 * {@code T:village/habitant_preview.py}.
 */
public record HabitantLook(boolean female, int tone, String eyes, String hair, int hairColor, @Nullable String beard) {

    /** Teintes de peau (multipliees sur la peau grise). */
    public static final int[] TONES = {0xFFE2C8, 0xF6CEAA, 0xE2B288, 0xC49268, 0x9C6C4A, 0x704E38};
    public static final int[] HAIR_COLORS = {0x342C2A, 0x563C2C, 0x845C3C, 0x964A2E, 0xE2C080, 0xC66C38};
    public static final int GRAY = 0xAAA8A4, WHITE = 0xECEAE6;
    static final String[] EYES = {"brown", "brown", "hazel", "blue", "green", "gray"};
    static final String[] MALE_HAIR = {"m_short", "m_crop", "m_wavy", "m_short", "m_crop"};
    static final String[] FEMALE_HAIR = {"f_long", "f_bun", "f_braid", "f_bob"};
    static final String[] BEARDS = {"full", "mustache", "goatee", "stubble"};

    public static HabitantLook of(UUID id, boolean elder) {
        long h = id.getMostSignificantBits() * 0x9E3779B97F4A7C15L ^ id.getLeastSignificantBits();
        boolean female = (h & 1) == 0;
        int tone = (int) Math.floorMod(h >>> 3, TONES.length);
        String eyes = EYES[(int) Math.floorMod(h >>> 9, EYES.length)];
        String hair = female ? FEMALE_HAIR[(int) Math.floorMod(h >>> 13, FEMALE_HAIR.length)]
                             : MALE_HAIR[(int) Math.floorMod(h >>> 13, MALE_HAIR.length)];
        if (!female && elder && ((h >>> 41) & 1) == 0) {
            hair = "m_balding";
        }
        int color = HAIR_COLORS[(int) Math.floorMod(h >>> 19, HAIR_COLORS.length)];
        //peaux foncees : cheveux fonces le plus souvent
        if (tone >= 4 && ((h >>> 23) & 3) != 0) {
            color = HAIR_COLORS[(int) Math.floorMod(h >>> 25, 2)];
        }
        if (elder) {
            color = ((h >>> 29) & 1) == 0 ? GRAY : WHITE;
        }
        String beard = null;
        if (!female && ((h >>> 31) & 3) != 0) {
            beard = BEARDS[(int) Math.floorMod(h >>> 35, BEARDS.length)];
        }
        return new HabitantLook(female, tone, eyes, hair, color, beard);
    }

    /** Volumes de cheveux de la coiffure (chignon, natte, cheveux longs) et de la barbe fournie. */
    public boolean bun() {
        return "f_bun".equals(hair);
    }

    public boolean braid() {
        return "f_braid".equals(hair);
    }

    public boolean longHair() {
        return "f_long".equals(hair);
    }

    public boolean fullBeard() {
        return "full".equals(beard);
    }
}
