package fr.pioneers.society.village.job;

import fr.pioneers.society.village.parcel.ParcelData;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.NotNull;

/**
 * 1.1.0 (lot 3) : un BLOC DE ZONE (piquet a fanion : Champ, Enclos, Bosquet, Carriere, Pecherie, Puits). Pose dans une parcelle, il en fait
 * une parcelle de travail, rattachee au batiment compatible le plus proche ({@code ParcelLogic.attach}). Clic droit (lot 10) : l'ecran
 * de sa parcelle.
 */
public class ZoneBlock extends Block {

    private static final VoxelShape SHAPE = Block.box(6, 0, 6, 10, 16, 10);
    public final String zone;

    public ZoneBlock(String zone, Properties props) {
        super(props);
        this.zone = zone;
    }

    @Override
    public @NotNull VoxelShape getShape(@NotNull BlockState s, @NotNull BlockGetter l, @NotNull BlockPos p, @NotNull CollisionContext c) {
        return SHAPE;
    }

    @Override
    public void setPlacedBy(@NotNull Level level, @NotNull BlockPos pos, @NotNull BlockState state, @Nullable LivingEntity placer, @NotNull ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (level instanceof ServerLevel sl) {
            ParcelData.register(sl, pos, "zone:" + zone);
            if (placer instanceof ServerPlayer p && ParcelData.get(sl).at(pos) == null) {
                p.displayClientMessage(Component.translatable("job.pioneers.msg.no_parcel"), true);
            }
        }
    }

    /** 1.1.0 (lot 10) : clic droit = l'ecran de sa parcelle (culture du Champ, rattachement, hauteurs...). */
    @Override
    public @NotNull net.minecraft.world.InteractionResult use(@NotNull BlockState state, @NotNull Level level, @NotNull BlockPos pos,
          @NotNull net.minecraft.world.entity.player.Player player, @NotNull net.minecraft.world.InteractionHand hand,
          @NotNull net.minecraft.world.phys.BlockHitResult hit) {
        if (level instanceof ServerLevel sl && player instanceof ServerPlayer sp) {
            fr.pioneers.society.village.parcel.Parcel p = ParcelData.get(sl).at(pos);
            if (p == null) {
                sp.displayClientMessage(Component.translatable("job.pioneers.msg.no_parcel"), true);
            } else {
                fr.pioneers.society.village.parcel.ParcelService.open(sp, sl, p);
            }
        }
        return net.minecraft.world.InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    public void onRemove(@NotNull BlockState state, @NotNull Level level, @NotNull BlockPos pos, @NotNull BlockState next, boolean moved) {
        if (!state.is(next.getBlock()) && level instanceof ServerLevel sl) {
            ParcelData.unregister(sl, pos);
        }
        super.onRemove(state, level, pos, next, moved);
    }
}
