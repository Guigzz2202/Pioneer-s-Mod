package fr.pioneers.society.habitant.ai;

import fr.pioneers.society.habitant.HabitantData;
import fr.pioneers.society.habitant.HabitantEntity;
import fr.pioneers.society.habitant.HabitantSchedule;
import fr.pioneers.society.habitant.HabitantState;
import fr.pioneers.society.village.hall.PlayerVillages;
import fr.pioneers.society.village.job.JobTile;
import fr.pioneers.society.village.parcel.Parcel;
import fr.pioneers.society.village.parcel.ParcelData;
import fr.pioneers.society.village.parcel.ParcelType;
import java.util.Optional;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.entity.ai.village.poi.PoiTypes;
import net.minecraft.world.level.block.FarmBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 1.1.0 (lot 19, Guillaume, 28/12/2026 : « j'ai besoin que les villageois soient moins errants : Maison, HDV, Travail ») : ou un habitant se
 * TIENT quand il n'a rien a faire. A chaque moment de la journee son lieu, et une zone autour d'ou il ne sort pas :
 * <ul>
 *     <li>travail : la parcelle de son bloc metier (il attend une tache sur place) ; sans emploi : l'Hotel de ville ;</li>
 *     <li>matin, repas, nuit sans lit libre : sa Maison (la parcelle, sinon autour du lit), sinon l'Hotel de ville ;</li>
 *     <li>temps libre : l'Hotel de ville (la cloche dans un village sauvage), ou chez lui (casanier, un soir sur trois, derniere heure) ;</li>
 *     <li>ni village, ni lit, ni cloche a moins de 48 blocs : son CAMP, la ou il s'est arrete.</li>
 * </ul>
 */
public final class HabitantPlaces {

    private HabitantPlaces() {
    }

    /** Un lieu : le point vise, la zone (bornes comprises, six blocs en hauteur) et l'etat affiche. */
    public record Place(BlockPos pos, int x0, int z0, int x1, int z1, HabitantState state) {

        static Place around(BlockPos p, int r, HabitantState s) {
            return new Place(p, p.getX() - r, p.getZ() - r, p.getX() + r, p.getZ() + r, s);
        }

        static Place parcel(BlockPos p, Parcel q, int more, HabitantState s) {
            return new Place(p, q.x0 - more, q.z0 - more, q.x1 + more, q.z1 + more, s);
        }

        public boolean contains(BlockPos p) {
            return p.getX() >= x0 && p.getX() <= x1 && p.getZ() >= z0 && p.getZ() <= z1 && Math.abs(p.getY() - pos.getY()) <= 6;
        }
    }

    /** Lieu de l'habitant pour ce moment de la journee ; jamais null (au pire : son camp). */
    public static Place of(ServerLevel sl, HabitantEntity h, HabitantSchedule.Phase phase) {
        PlayerVillages.Village v = HabitantGoals.village(sl, h);
        boolean day = phase == HabitantSchedule.Phase.WORK;
        Place p = null;
        if (day && !h.isBaby()) {
            p = work(sl, h);
        } else if (!day && !(phase == HabitantSchedule.Phase.LEISURE && outing(sl, h))) {
            p = home(sl, h);
        }
        if (p == null) {
            p = v != null ? hall(sl, v) : bell(sl, h);
        }
        if (p == null) {
            p = home(sl, h);
        }
        return p != null ? p : camp(h);
    }

    /** Sort-il ce soir ? Non : la derniere heure avant le coucher, un casanier, et un soir sur trois pour les autres. */
    private static boolean outing(ServerLevel sl, HabitantEntity h) {
        var st = h.villageSettings();
        int sleep = st == null ? 21 : st.sleep;
        long t = sl.getDayTime();
        return HabitantSchedule.hour(t) < sleep - 1 && !h.data().has(HabitantData.Trait.HOMEBODY)
               && Math.floorMod(h.getUUID().getLeastSignificantBits() + HabitantSchedule.day(t), 3L) != 0;
    }

    /** La parcelle de son bloc metier (village de joueur) ou les abords de son poste (village sauvage). */
    @Nullable
    static Place work(ServerLevel sl, HabitantEntity h) {
        BlockPos j = h.data().job;
        if (j != null) {
            if (!sl.isLoaded(j) || !(sl.getBlockEntity(j) instanceof JobTile t)) {
                return Place.around(j, 4, HabitantState.AT_WORK);
            }
            Parcel b = t.building(sl);
            return b == null ? Place.around(j, 4, HabitantState.AT_WORK) : Place.parcel(j, b, 0, HabitantState.AT_WORK);
        }
        if (h.data().village != null) {
            return null;
        }
        Optional<GlobalPos> site = h.getBrain().getMemory(MemoryModuleType.JOB_SITE);
        return site.isPresent() && site.get().dimension() == sl.dimension() ? Place.around(site.get().pos(), 4, HabitantState.AT_WORK) : null;
    }

    @Nullable
    static Place home(ServerLevel sl, HabitantEntity h) {
        Optional<GlobalPos> mem = h.getBrain().getMemory(MemoryModuleType.HOME);
        if (mem.isEmpty() || mem.get().dimension() != sl.dimension()) {
            return null;
        }
        BlockPos bed = mem.get().pos();
        if (sl.isLoaded(bed)) {
            bed = HabitantPois.home(sl, h, false);
            if (bed == null) {
                return null;
            }
            Parcel q = ParcelData.get(sl).at(bed);
            if (q != null && q.type() == ParcelType.HOUSE) {
                return Place.parcel(bed, q, 0, HabitantState.AT_HOME);
            }
        }
        return Place.around(bed, 4, HabitantState.AT_HOME);
    }

    /** L'Hotel de ville : sa parcelle et deux blocs autour. */
    @Nullable
    static Place hall(ServerLevel sl, PlayerVillages.Village v) {
        if (v.hall == null || v.dim != sl.dimension()) {
            return null;
        }
        Parcel q = ParcelData.get(sl).at(v.hall);
        return q != null && q.type() == ParcelType.HALL ? Place.parcel(v.hall, q, 2, HabitantState.AT_HALL)
                                                        : Place.around(v.hall, 6, HabitantState.AT_HALL);
    }

    /** La cloche du village sauvage (memoire, sinon la plus proche a moins de 48 blocs, cherchee une fois par minute). */
    @Nullable
    static Place bell(ServerLevel sl, HabitantEntity h) {
        Optional<GlobalPos> mem = h.getBrain().getMemory(MemoryModuleType.MEETING_POINT);
        if (mem.isPresent() && mem.get().dimension() == sl.dimension() && mem.get().pos().distSqr(h.blockPosition()) < 96 * 96) {
            BlockPos b = mem.get().pos();
            if (!sl.isLoaded(b) || sl.getPoiManager().existsAtPosition(PoiTypes.MEETING, b)) {
                return Place.around(b, 7, HabitantState.AT_BELL);
            }
            h.getBrain().eraseMemory(MemoryModuleType.MEETING_POINT);
        }
        long now = sl.getGameTime();
        if (now < h.nextBell) {
            return null;
        }
        h.nextBell = HabitantGoals.later(h, now, 1200);
        Optional<BlockPos> near = sl.getPoiManager().findClosest(t -> t.is(PoiTypes.MEETING), h.blockPosition(), HabitantPois.RANGE,
              PoiManager.Occupancy.ANY);
        if (near.isEmpty()) {
            return null;
        }
        h.getBrain().setMemory(MemoryModuleType.MEETING_POINT, GlobalPos.of(sl.dimension(), near.get().immutable()));
        return Place.around(near.get().immutable(), 7, HabitantState.AT_BELL);
    }

    /** Hors de tout village : la ou il s'est arrete ; emmene ailleurs (plus de 24 blocs), il s'y installe. */
    static Place camp(HabitantEntity h) {
        BlockPos c = h.data().camp;
        if (c == null || c.distSqr(h.blockPosition()) > 24 * 24) {
            c = h.blockPosition();
            h.data().camp = c;
        }
        return Place.around(c, 5, HabitantState.AT_CAMP);
    }

    /**
     * Une case de la zone ou se tenir (sol plein, deux cases libres, ni culture ni liquide), a l'abri si le lieu l'est ; tiree au hasard a
     * huit blocs au plus de l'habitant. Null : rien trouve en dix essais (il reste ou il est).
     */
    @Nullable
    static BlockPos stand(ServerLevel sl, HabitantEntity h, Place p) {
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        boolean roof = p.state() != HabitantState.AT_CAMP && sl.isLoaded(p.pos()) && !sl.canSeeSky(p.pos().above());
        int hx = h.blockPosition().getX(), hz = h.blockPosition().getZ();
        int x0 = Math.max(p.x0(), Math.min(hx - 8, p.x1())), x1 = Math.min(p.x1(), Math.max(hx + 8, p.x0()));
        int z0 = Math.max(p.z0(), Math.min(hz - 8, p.z1())), z1 = Math.min(p.z1(), Math.max(hz + 8, p.z0()));
        for (int i = 0; i < 10; i++) {
            int x = x0 + h.getRandom().nextInt(Math.max(1, x1 - x0 + 1)), z = z0 + h.getRandom().nextInt(Math.max(1, z1 - z0 + 1));
            for (int dy = 2; dy >= -2; dy--) {
                m.set(x, p.pos().getY() + dy, z);
                if (!free(sl, m)) {
                    continue;
                }
                m.move(Direction.UP);
                boolean head = free(sl, m);
                boolean sky = roof && sl.canSeeSky(m);
                m.move(Direction.DOWN, 2);
                BlockState floor = sl.getBlockState(m);
                if (head && !sky && !(floor.getBlock() instanceof FarmBlock) && floor.isFaceSturdy(sl, m, Direction.UP)) {
                    return m.above().immutable();
                }
            }
        }
        return null;
    }

    private static boolean free(ServerLevel sl, BlockPos p) {
        BlockState s = sl.getBlockState(p);
        return s.getFluidState().isEmpty() && s.getCollisionShape(sl, p).isEmpty() && !(s.getBlock() instanceof net.minecraft.world.level.block.CropBlock);
    }
}
