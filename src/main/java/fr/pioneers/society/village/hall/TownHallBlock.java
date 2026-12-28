package fr.pioneers.society.village.hall;

import fr.pioneers.society.village.parcel.Parcel;
import fr.pioneers.society.village.parcel.ParcelData;
import fr.pioneers.society.village.parcel.ParcelLogic;
import fr.pioneers.society.village.parcel.ParcelRules;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.NotNull;

/**
 * 1.1.0 (lot 2) : l'HOTEL DE VILLE (pupitre du registre). Le poser dans un chunk de sa nation fonde le village du joueur ({@link HallService}),
 * clic droit = l'ecran du village ; le casser suspend le village (rien n'est perdu, il se repose dans un chunk du village).
 */
public class TownHallBlock extends HorizontalDirectionalBlock implements EntityBlock {

    private static final VoxelShape SHAPE = Block.box(1, 0, 1, 15, 14, 15);

    public TownHallBlock(Properties props) {
        super(props);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) {
        b.add(FACING);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        return defaultBlockState().setValue(FACING, ctx.getHorizontalDirection().getOpposite());
    }

    @Override
    public @NotNull VoxelShape getShape(@NotNull BlockState s, @NotNull BlockGetter l, @NotNull BlockPos p, @NotNull CollisionContext c) {
        return SHAPE;
    }

    @Override
    public void setPlacedBy(@NotNull Level level, @NotNull BlockPos pos, @NotNull BlockState state, @Nullable LivingEntity placer, @NotNull ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (level instanceof ServerLevel sl && placer instanceof ServerPlayer p) {
            //1.1.0 (lot 18) : sa parcelle a lui ; refus dans celle d'un bloc metier
            Parcel in = ParcelData.get(sl).at(pos);
            if (in != null && !in.blocks.isEmpty()) {
                p.displayClientMessage(Component.translatable("parcel.pioneers.msg.has_block", ParcelLogic.name(in.blocks.values().iterator().next())), false);
                level.destroyBlock(pos, true);
            } else if (!HallService.place(sl, pos, p)) {
                level.destroyBlock(pos, true);
            } else if (level.getBlockEntity(pos) instanceof Tile t) {
                t.founder = p.getUUID();
                t.setChanged();
                ParcelLogic.placed(sl, pos, ParcelRules.HALL, p);
            }
        }
    }

    @Override
    public void onRemove(@NotNull BlockState state, @NotNull Level level, @NotNull BlockPos pos, @NotNull BlockState next, boolean moved) {
        if (!state.is(next.getBlock()) && level instanceof ServerLevel sl && level.getBlockEntity(pos) instanceof Tile t && t.founder != null) {
            HallService.removed(sl, pos, t.founder);
            ParcelData.unregister(sl, pos);
        }
        super.onRemove(state, level, pos, next, moved);
    }

    @Override
    public @NotNull InteractionResult use(@NotNull BlockState state, @NotNull Level level, @NotNull BlockPos pos, @NotNull Player player,
          @NotNull InteractionHand hand, @NotNull BlockHitResult hit) {
        if (level instanceof ServerLevel sl && player instanceof ServerPlayer sp && level.getBlockEntity(pos) instanceof Tile t && t.founder != null) {
            HallService.open(sl, sp, t.founder);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    public BlockEntity newBlockEntity(@NotNull BlockPos pos, @NotNull BlockState state) {
        return new Tile(pos, state);
    }

    /** Ce que le bloc retient : le fondateur du village. */
    public static class Tile extends BlockEntity {
        @Nullable
        public UUID founder;

        public Tile(BlockPos pos, BlockState state) {
            super(HallBlocks.HALL_TILE.get(), pos, state);
        }

        @Override
        protected void saveAdditional(@NotNull CompoundTag tag) {
            super.saveAdditional(tag);
            if (founder != null) {
                tag.putUUID("founder", founder);
            }
        }

        @Override
        public void load(@NotNull CompoundTag tag) {
            super.load(tag);
            founder = tag.hasUUID("founder") ? tag.getUUID("founder") : null;
        }
    }
}
