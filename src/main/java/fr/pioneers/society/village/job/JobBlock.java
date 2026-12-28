package fr.pioneers.society.village.job;

import fr.pioneers.society.village.hall.PlayerVillages;
import fr.pioneers.society.village.hall.VillageAccess;
import fr.pioneers.society.village.parcel.ParcelData;
import fr.pioneers.society.village.parcel.ParcelLogic;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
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
 * 1.1.0 (lot 3) : un BLOC METIER (Cabane du bucheron, Ferme, Cabane du pecheur, Atelier du carrier). Pose dans une parcelle, il lui donne son
 * type de batiment ; clic droit = son ecran (lot 10 : etat, ce qu'il faut, production, parcelles, ouvriers, stock, journal, niveau) ;
 * clic droit avec l'outil du metier = il va dans la case Outil. Le casser garde son experience dans l'objet (butin {@code copy_nbt}) et
 * libere ses habitants.
 */
public class JobBlock extends HorizontalDirectionalBlock implements EntityBlock {

    private static final VoxelShape SHAPE = Block.box(1, 0, 1, 15, 14, 15);
    public final JobKind kind;

    public JobBlock(JobKind kind, Properties props) {
        super(props);
        this.kind = kind;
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
        if (level instanceof ServerLevel sl) {
            //1.1.0 (lot 18) : sa parcelle se trace toute seule ; refus dans une parcelle qui a deja son bloc
            place(sl, pos, kind.id(), placer, stack);
        }
    }

    /** Pose d'un bloc de parcelle (metier, piquet) par un joueur : {@link ParcelLogic#placed} ; un refus rend l'objet. */
    static void place(ServerLevel level, BlockPos pos, String id, @Nullable LivingEntity placer, ItemStack stack) {
        if (!(placer instanceof ServerPlayer p)) {
            ParcelData.register(level, pos, id);
        } else if (!ParcelLogic.placed(level, pos, id, p)) {
            ItemStack back = stack.copyWithCount(1);
            level.removeBlock(pos, false);
            if (!p.isCreative() && !p.getInventory().add(back)) {
                p.drop(back, false);
            }
        }
    }

    @Override
    public void onRemove(@NotNull BlockState state, @NotNull Level level, @NotNull BlockPos pos, @NotNull BlockState next, boolean moved) {
        if (!state.is(next.getBlock()) && level instanceof ServerLevel sl) {
            ParcelData.unregister(sl, pos);
            //1.1.0 (lot 16) : le plan du Chantier part avec son bloc
            if (kind == JobKind.CONSTRUCTION_SITE) {
                SiteData.get(sl).remove(pos);
            }
        }
        super.onRemove(state, level, pos, next, moved);
    }

    @Override
    public @NotNull InteractionResult use(@NotNull BlockState state, @NotNull Level level, @NotNull BlockPos pos, @NotNull Player player,
          @NotNull InteractionHand hand, @NotNull BlockHitResult hit) {
        if (level instanceof ServerLevel sl && player instanceof ServerPlayer sp && level.getBlockEntity(pos) instanceof JobTile t) {
            PlayerVillages.Village v = PlayerVillages.get(sl.getServer()).at(sl, pos);
            if (v != null && !VillageAccess.build(sl.getServer(), sp.getUUID(), v)) {
                sp.displayClientMessage(Component.translatable("parcel.pioneers.msg.no_right"), true);
                return InteractionResult.CONSUME;
            }
            //1.1.0 (lot 10) : clic droit avec l'outil du metier : il va dans la case Outil (vide), sans ouvrir l'ecran
            ItemStack held = player.getItemInHand(hand);
            int slot = held.isEmpty() ? -1 : JobTools.slotFor(sl, t, held);
            if (slot >= 0 && t.tool.getStackInSlot(slot).isEmpty()) {
                JobTools.put(t, slot, held.split(1));
                sp.displayClientMessage(Component.translatable("job.pioneers.msg.tool_set", t.tool.getStackInSlot(slot).getHoverName()), true);
                level.playSound(null, pos, net.minecraft.sounds.SoundEvents.ITEM_FRAME_ADD_ITEM, net.minecraft.sounds.SoundSource.BLOCKS, 1, 1);
                return InteractionResult.CONSUME;
            }
            JobService.open(sp, sl, pos);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    /** 1.1.0 (lot 15) : un comparateur lit le remplissage du stockage du bloc (0 sans ouvrier ni stockage), comme un coffre. */
    @Override
    public boolean hasAnalogOutputSignal(@NotNull BlockState state) {
        return true;
    }

    @Override
    public int getAnalogOutputSignal(@NotNull BlockState state, @NotNull Level level, @NotNull BlockPos pos) {
        if (!(level instanceof net.minecraft.server.level.ServerLevel sl) || !(level.getBlockEntity(pos) instanceof JobTile t) || t.workers.isEmpty()) {
            return 0;
        }
        java.util.List<net.minecraftforge.items.IItemHandler> hs = t.handlersView(sl);
        return hs.isEmpty() ? 0 : Math.max(1, Math.round(JobStatus.fill(hs) * 15F / 100F));
    }

    @Override
    public BlockEntity newBlockEntity(@NotNull BlockPos pos, @NotNull BlockState state) {
        return new JobTile(pos, state);
    }
}
