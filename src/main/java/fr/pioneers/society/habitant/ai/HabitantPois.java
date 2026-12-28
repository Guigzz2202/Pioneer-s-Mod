package fr.pioneers.society.habitant.ai;

import fr.pioneers.society.habitant.HabitantEntity;
import java.util.Optional;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.PoiTypeTags;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.entity.ai.village.poi.PoiType;
import net.minecraft.world.entity.ai.village.poi.PoiTypes;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraftforge.registries.ForgeRegistries;

/**
 * 1.1.0 (lot 1) : lits et postes de l'habitant par les POINTS D'INTERET vanilla (memoires HOME et JOB_SITE) : ce que faisaient les
 * comportements vanilla (prendre un lit libre, un poste libre, un metier) sans le cerveau. Recherches a 48 blocs, appelees a une heure de
 * prochain essai seulement.
 */
public final class HabitantPois {

    public static final int RANGE = 48;

    private HabitantPois() {
    }

    /**
     * 1.1.0 (lot 17) : rend un point d'interet (lit, poste) s'il existe encore. Un bloc casse retire deja le sien, et
     * {@code PoiManager.release} sur une case sans point d'interet fait planter le serveur (« POI never registered »).
     */
    public static void release(ServerLevel level, BlockPos pos) {
        if (level.getPoiManager().getType(pos).isPresent()) {
            level.getPoiManager().release(pos);
        }
    }

    /** Lit de l'habitant (tete du lit, meme dimension, toujours un lit) ; sinon en prend un libre. Null s'il n'y en a aucun. */
    @Nullable
    public static BlockPos home(ServerLevel level, HabitantEntity h, boolean claim) {
        Optional<GlobalPos> mem = h.getBrain().getMemory(MemoryModuleType.HOME);
        if (mem.isPresent()) {
            GlobalPos g = mem.get();
            if (g.dimension() == level.dimension() && isBed(level.getBlockState(g.pos()))) {
                return g.pos();
            }
            release(level, g.pos());
            h.getBrain().eraseMemory(MemoryModuleType.HOME);
        }
        if (!claim || (h.villageSettings() != null && !h.villageSettings().autoHome)) {
            return null;
        }
        boolean houses = h.data().village != null && hasHouse(level, h.data().village);
        Optional<BlockPos> taken = level.getPoiManager().take(t -> t.is(PoiTypes.HOME),
              (t, p) -> isBed(level.getBlockState(p)) && !level.getBlockState(p).getValue(BedBlock.OCCUPIED) && bedAllowed(level, h, p, houses),
              h.blockPosition(), RANGE);
        taken.ifPresent(p -> h.getBrain().setMemory(MemoryModuleType.HOME, GlobalPos.of(level.dimension(), p)));
        return taken.orElse(null);
    }

    /** 1.1.0 (lot 2) : un habitant d'un village de joueur dort dans une Maison de son village (s'il y en a une), sinon dans son village. */
    static boolean bedAllowed(ServerLevel level, HabitantEntity h, BlockPos p, boolean houses) {
        java.util.UUID v = h.data().village;
        if (v == null) {
            return true;
        }
        if (houses) {
            fr.pioneers.society.village.parcel.Parcel parcel = fr.pioneers.society.village.parcel.ParcelData.get(level).at(p);
            return parcel != null && parcel.village.equals(v) && parcel.type() == fr.pioneers.society.village.parcel.ParcelType.HOUSE;
        }
        var pv = fr.pioneers.society.village.hall.PlayerVillages.get(level.getServer()).at(level, p);
        return pv != null && pv.founder.equals(v);
    }

    static boolean hasHouse(ServerLevel level, java.util.UUID village) {
        for (fr.pioneers.society.village.parcel.Parcel p : fr.pioneers.society.village.parcel.ParcelData.get(level).of(village)) {
            if (p.type() == fr.pioneers.society.village.parcel.ParcelType.HOUSE) {
                return true;
            }
        }
        return false;
    }

    public static boolean isBed(BlockState s) {
        return s.getBlock() instanceof BedBlock && s.getValue(BedBlock.PART) == BedPart.HEAD;
    }

    /** Un lit libre reste-t-il a portee (pour une naissance) ? */
    public static boolean freeBed(ServerLevel level, BlockPos near) {
        return level.getPoiManager().getCountInRange(t -> t.is(PoiTypes.HOME), near, RANGE, PoiManager.Occupancy.HAS_SPACE) > 0;
    }

    /** Poste de l'habitant (meme dimension, a moins de 64 blocs), ou null. */
    @Nullable
    public static BlockPos jobSite(ServerLevel level, HabitantEntity h) {
        Optional<GlobalPos> mem = h.getBrain().getMemory(MemoryModuleType.JOB_SITE);
        if (mem.isEmpty()) {
            return null;
        }
        GlobalPos g = mem.get();
        if (g.dimension() != level.dimension() || g.pos().distSqr(h.blockPosition()) > 64 * 64) {
            return null;
        }
        //1.1.0 (lot 17) : poste casse ou remplace par un autre bloc : il n'en a plus
        if (level.getBlockState(g.pos()).isAir() || level.getPoiManager().getType(g.pos()).isEmpty()) {
            release(level, g.pos());
            h.getBrain().eraseMemory(MemoryModuleType.JOB_SITE);
            return null;
        }
        return g.pos();
    }

    /** Un sans-metier prend un poste libre et le metier qui va avec ; vrai s'il en a trouve un. */
    public static boolean acquireJob(ServerLevel level, HabitantEntity h) {
        Optional<BlockPos> taken = level.getPoiManager().take(t -> t.is(PoiTypeTags.ACQUIRABLE_JOB_SITE), (t, p) -> true,
              h.blockPosition(), RANGE);
        if (taken.isEmpty()) {
            return false;
        }
        BlockPos p = taken.get();
        Optional<Holder<PoiType>> type = level.getPoiManager().getType(p);
        VillagerProfession prof = null;
        if (type.isPresent()) {
            for (VillagerProfession v : ForgeRegistries.VILLAGER_PROFESSIONS) {
                if (v != VillagerProfession.NONE && v.acquirableJobSite().test(type.get())) {
                    prof = v;
                    break;
                }
            }
        }
        if (prof == null) {
            release(level, p);
            return false;
        }
        h.getBrain().setMemory(MemoryModuleType.JOB_SITE, GlobalPos.of(level.dimension(), p));
        h.setVillagerData(h.getVillagerData().setProfession(prof));
        return true;
    }
}
