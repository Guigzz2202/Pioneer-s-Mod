package fr.pioneers.society.habitant;

import java.util.UUID;
import javax.annotation.Nullable;

/**
 * 1.1.0 (lot 1, retour de Guillaume du 14/12/2026 : habitants humains, hommes et femmes, peaux et cheveux varies) : APPARENCE d'un
 * habitant, tiree de son UUID (la meme au serveur et au client, sans paquet) : sexe, teinte de peau, yeux, coiffure, couleur des cheveux
 * (grise ou blanche pour un ancien), barbe. Textures : {@code T:village/habitant_skins.py} ; memes tables que l'apercu
 * {@code T:village/habitant_preview.py}.
 */
public record HabitantLook(boolean female, int tone, String eyes, String hair, int hairColor, @Nullable String beard, String voice,
                          int outfit, int cloth, int accent, float height, float build, int pose) {

    /** Teintes de peau (multipliees sur la peau grise). */
    public static final int[] TONES = {0xFFE2C8, 0xF6CEAA, 0xE2B288, 0xC49268, 0x9C6C4A, 0x704E38};
    public static final int[] HAIR_COLORS = {0x342C2A, 0x563C2C, 0x845C3C, 0x964A2E, 0xE2C080, 0xC66C38};
    public static final int GRAY = 0xAAA8A4, WHITE = 0xECEAE6;
    /** 1.1.0 (lot 19) : teintures vegetales des vetements de tous les jours, et des accessoires (foulard, bonnet, cape, chale). */
    public static final int[] CLOTHS = {0x6E8A5A, 0x8C5A46, 0x5A728C, 0xA8884E, 0x7A5E7E, 0x5E7E78, 0x96705A, 0x6A6E76};
    public static final int[] ACCENTS = {0xB04A3A, 0xD0A040, 0x3E6A86, 0x5C7A46, 0x8A4A66, 0xC8BCA4, 0x4A4E62};
    static final String[] EYES = {"brown", "brown", "hazel", "blue", "green", "gray"};
    static final String[] MALE_HAIR = {"m_short", "m_crop", "m_wavy", "m_quiff", "m_tied"};
    static final String[] FEMALE_HAIR = {"f_long", "f_bun", "f_braid", "f_bob", "f_pony"};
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
        //1.1.0 (lot 19) : voix, tenue de tous les jours (quatre par sexe) et ses couleurs, taille et carrure, pose au repos
        long g = Long.rotateLeft(h, 29) * 0xC2B2AE3D27D4EB4FL;
        g ^= g >>> 31;
        String voice = (female ? "f" : "m") + (1 + (int) Math.floorMod(g >>> 2, 3));
        int cloth = CLOTHS[(int) Math.floorMod(g >>> 6, CLOTHS.length)], accent = ACCENTS[(int) Math.floorMod(g >>> 12, ACCENTS.length)];
        float height = (female ? 0.95F : 0.98F) + (int) Math.floorMod(g >>> 18, 8) * 0.01F;
        float build = 0.96F + (int) Math.floorMod(g >>> 24, 10) * (female ? 0.008F : 0.014F);
        return new HabitantLook(female, tone, eyes, hair, color, beard, voice, (int) Math.floorMod(g >>> 30, 4), cloth, accent, height, build,
              (int) Math.floorMod(g >>> 34, 4));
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

    public boolean ponytail() {
        return "f_pony".equals(hair) || "m_tied".equals(hair);
    }

    public boolean quiff() {
        return "m_quiff".equals(hair);
    }

    /** Oreilles visibles : les coiffures qui ne les couvrent pas. */
    public boolean ears() {
        return !longHair() && !"f_bob".equals(hair) && !"f_braid".equals(hair) && !"f_bun".equals(hair);
    }

    public boolean fullBeard() {
        return "full".equals(beard);
    }
}
