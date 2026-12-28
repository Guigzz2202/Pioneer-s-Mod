package fr.pioneers.society.habitant.ai;

import fr.pioneers.building.home.PiHome;
import fr.pioneers.building.home.furniture.ChairBlock;
import fr.pioneers.building.home.furniture.SeatEntity;
import fr.pioneers.core.block.ScanFilter;
import fr.pioneers.society.habitant.HabitantEntity;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

/**
 * 1.1.0 (lot 14) : les CHAISES du mod pour les habitants (repas a la Cuisine, temps libre) : une chaise libre dans une boite (premier tri
 * par palette, {@link ScanFilter}, regle de performance 7), s'y asseoir (le meme siege invisible que le joueur, {@link SeatEntity}) et se
 * lever.
 */
public final class Seats {

    private Seats() {
    }

    /** Chaise libre (personne dessus) la plus proche de {@code near} dans la boite [a, b], ou null. */
    @Nullable
    public static BlockPos free(ServerLevel level, BlockPos a, BlockPos b, BlockPos near) {
        if (!ScanFilter.mayContain(level, a, b, s -> s.getBlock() instanceof ChairBlock)) {
            return null;
        }
        BlockPos best = null;
        double bd = Double.MAX_VALUE;
        for (BlockPos q : BlockPos.betweenClosed(a, b)) {
            if (!(level.getBlockState(q).getBlock() instanceof ChairBlock) || taken(level, q)) {
                continue;
            }
            double d = q.distSqr(near);
            if (d < bd) {
                bd = d;
                best = q.immutable();
            }
        }
        return best;
    }

    public static boolean taken(ServerLevel level, BlockPos chair) {
        return !level.getEntitiesOfClass(SeatEntity.class, new AABB(chair)).isEmpty();
    }

    /** S'asseoir sur cette chaise (vrai si c'est fait). */
    public static boolean sit(HabitantEntity h, BlockPos chair) {
        if (!(h.level() instanceof ServerLevel level) || h.isPassenger()) {
            return false;
        }
        BlockState st = level.getBlockState(chair);
        if (!(st.getBlock() instanceof ChairBlock) || taken(level, chair)) {
            return false;
        }
        SeatEntity seat = new SeatEntity(PiHome.SEAT.get(), level);
        float yaw = st.getValue(ChairBlock.FACING).toYRot();
        seat.moveTo(chair.getX() + 0.5, chair.getY() + SeatEntity.HEIGHT, chair.getZ() + 0.5, yaw, 0);
        level.addFreshEntity(seat);
        h.getNavigation().stop();
        h.setYRot(yaw);
        h.setYHeadRot(yaw);
        return h.startRiding(seat, true);
    }

    /** Se lever (s'il est assis sur une chaise). */
    public static void stand(HabitantEntity h) {
        if (h.getVehicle() instanceof SeatEntity) {
            h.stopRiding();
        }
    }
}
