package fr.pioneers.society.village.job;

import fr.pioneers.logistics.robotics.works.WorksPlan;
import java.util.HashMap;
import java.util.Map;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import org.jetbrains.annotations.NotNull;

/**
 * 1.1.0 (lot 16) : les chantiers des blocs Chantier d'une dimension (cle : position du bloc). Sauves a part du bloc-entite : un plan peut
 * peser lourd, et le bloc part aux clients avec sa tranche.
 */
public final class SiteData extends SavedData {

    private static final String NAME = "pioneers_village_sites";

    private final Map<Long, BuildSite> sites = new HashMap<>();

    private SiteData() {
    }

    public static SiteData get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(tag -> load(level, tag), SiteData::new, NAME);
    }

    @Nullable
    public BuildSite site(BlockPos pos) {
        return sites.get(pos.asLong());
    }

    /**
     * Confie un plan au Chantier (il remplace le precedent) et fait aussitot une premiere tranche du releve : un petit plan a son devis
     * des l'envoi.
     */
    public BuildSite start(ServerLevel level, BlockPos pos, WorksPlan plan, String name) {
        BuildSite s = new BuildSite(plan, name);
        s.resurvey();
        s.survey(level, 65536, level.getGameTime());
        sites.put(pos.asLong(), s);
        setDirty();
        return s;
    }

    public void remove(BlockPos pos) {
        if (sites.remove(pos.asLong()) != null) {
            setDirty();
        }
    }

    /** Relecture d'une sauvegarde (GameTests : comme au redemarrage du serveur). */
    public static SiteData read(ServerLevel level, CompoundTag tag) {
        return load(level, tag);
    }

    private static SiteData load(ServerLevel level, CompoundTag tag) {
        SiteData d = new SiteData();
        for (Tag e : tag.getList("sites", Tag.TAG_COMPOUND)) {
            CompoundTag c = (CompoundTag) e;
            d.sites.put(c.getLong("pos"), BuildSite.load(level, c.getCompound("site")));
        }
        return d;
    }

    @NotNull
    @Override
    public CompoundTag save(@NotNull CompoundTag tag) {
        ListTag list = new ListTag();
        for (Map.Entry<Long, BuildSite> e : sites.entrySet()) {
            CompoundTag c = new CompoundTag();
            c.putLong("pos", e.getKey());
            c.put("site", e.getValue().save());
            list.add(c);
        }
        tag.put("sites", list);
        return tag;
    }
}
