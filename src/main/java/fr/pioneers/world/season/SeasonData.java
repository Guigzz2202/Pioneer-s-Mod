package fr.pioneers.world.season;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * 1.0.5-beta (lot 1) : le DECALAGE du calendrier d'un monde (donnee de l'Overworld, fichier {@code data/pioneers_seasons.dat}). Cree a la
 * premiere ouverture en 1.0.5 : decalage = debut du jour en cours, donc aujourd'hui = 1er jour du printemps (monde neuf : temps 0, meme
 * chose). Change seulement par {@code /pioneer season set} ; 1.0.7 : recale quand la duree des saisons change ({@link Seasons#rescale}), pour
 * garder la saison en cours.
 */
public class SeasonData extends SavedData {

    public static final String NAME = "pioneers_seasons";
    private long offset;
    /** 1.0.7 : duree des saisons avec laquelle le decalage a ete pose (0 = monde d'avant : {@link Seasons#LEGACY_LENGTH}). */
    private int length;

    private SeasonData(long offset, int length) {
        this.offset = offset;
        this.length = length;
    }

    public static SeasonData get(ServerLevel overworld) {
        return overworld.getDataStorage().computeIfAbsent(SeasonData::load,
              () -> new SeasonData(Math.floorDiv(overworld.getDayTime(), Seasons.DAY) * Seasons.DAY, 0), NAME);
    }

    public long offset() {
        return offset;
    }

    public void setOffset(long offset) {
        if (offset != this.offset) {
            this.offset = offset;
            setDirty();
        }
    }

    /** Duree des saisons du decalage (0 : inconnue, monde neuf ou d'avant la 1.0.7). */
    public int length() {
        return length;
    }

    public void setLength(int length) {
        if (length != this.length) {
            this.length = length;
            setDirty();
        }
    }

    private static SeasonData load(CompoundTag tag) {
        return new SeasonData(tag.getLong("offset"), tag.getInt("version") >= 2 ? tag.getInt("length") : Seasons.LEGACY_LENGTH);
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        tag.putLong("offset", offset);
        tag.putInt("length", length);
        tag.putInt("version", 2);
        return tag;
    }
}
