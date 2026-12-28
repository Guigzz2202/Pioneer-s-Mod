package fr.pioneers.society.village.parcel;

import java.util.Collection;
import java.util.Map;
import javax.annotation.Nullable;

/**
 * 1.1.0 (lot 2) : regles PURES des parcelles (specification, section Parcelles) : bornes de taille, type d'apres les blocs inscrits,
 * chevauchements (seule exception : le Puits dans sa Mine), raison d'invalidite affichee au joueur.
 */
public final class ParcelRules {

    public static final int MIN = 3, MAX = 64, MAX_HEIGHT = 128;
    /** Le bloc metier de la mine (le Puits ne se trace que dedans). */
    public static final String MINE = "mine";
    /** 1.1.0 (lot 12) : le bloc Enclos fait de sa parcelle un Enclos (parcelle de travail a elle seule, sans batiment). */
    public static final String PEN_JOB = "animal_pen";

    /** 1.1.0 (lot 18) : l'Hotel de ville : sa parcelle est a lui seul. */
    public static final String HALL = "town_hall";

    private ParcelRules() {
    }

    /** Type : aucun bloc et des lits = Maison ; un bloc metier = batiment ; un bloc de zone = parcelle de travail ; plus d'un bloc = invalide. */
    public static ParcelType type(Collection<String> blocks, int beds) {
        if (blocks.isEmpty()) {
            return beds > 0 ? ParcelType.HOUSE : ParcelType.UNTYPED;
        }
        if (blocks.size() > 1) {
            return ParcelType.INVALID;
        }
        String b = blocks.iterator().next();
        if (PEN_JOB.equals(b)) {
            return ParcelType.PEN;
        }
        if (HALL.equals(b)) {
            return ParcelType.HALL;
        }
        return b.startsWith("zone:") ? ParcelType.zone(b.substring(5)) : ParcelType.BUILDING;
    }

    /** Taille au sol permise (largeur et profondeur), le Puits a taille fixe a part. */
    @Nullable
    public static String sizeFault(int width, int depth) {
        if (width < MIN || depth < MIN) {
            return "too_small";
        }
        if (width > MAX || depth > MAX) {
            return "too_big";
        }
        return null;
    }

    /** Deux parcelles peuvent-elles se chevaucher ? Seulement un Puits entierement dans une Mine. */
    public static boolean nestOk(Parcel inner, Parcel outer) {
        return inner.type() == ParcelType.SHAFT && inMine(inner, outer);
    }

    /** 1.1.0 (lot 18) : cette parcelle est-elle dessinee tout entiere dans celle d'une Mine (la hauteur de la Mine n'y change rien) ? */
    public static boolean inMine(Parcel inner, Parcel outer) {
        return MINE.equals(outer.jobId()) && inner.x0 >= outer.x0 && inner.x1 <= outer.x1 && inner.z0 >= outer.z0 && inner.z1 <= outer.z1;
    }

    /** Raison d'invalidite d'une parcelle (null si elle est valide), hors chevauchement et chunks (regles du monde). */
    @Nullable
    public static String fault(Parcel p, Map<Integer, Parcel> all) {
        ParcelType t = p.type();
        if (t == ParcelType.INVALID) {
            return "two_blocks";
        }
        //1.1.0 (lot 12) : un Enclos porte son bloc metier : rien a rattacher
        if (t.work() && t != ParcelType.SHAFT && p.jobId() == null) {
            Parcel b = all.get(p.attached);
            if (b == null || b.type() != ParcelType.BUILDING) {
                return "not_attached";
            }
        }
        return null;
    }
}
