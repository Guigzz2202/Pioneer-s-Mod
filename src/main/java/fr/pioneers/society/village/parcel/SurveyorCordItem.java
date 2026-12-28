package fr.pioneers.society.village.parcel;

import fr.pioneers.core.profile.RpActions;
import fr.pioneers.core.profile.RpNet;
import fr.pioneers.society.village.hall.PlayerVillages;
import fr.pioneers.society.village.hall.VillageClaims;
import fr.pioneers.society.village.hall.VillageRules;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import org.jetbrains.annotations.NotNull;

/**
 * 1.1.0 (lot 2) : le CORDEAU D'ARPENTEUR. Clic droit sur un premier coin au sol, puis sur le coin oppose : une parcelle nait entre les
 * deux (sol = le plus bas des deux coins, hauteurs par defaut de son futur type) ; Maj + clic droit dans une parcelle : son ecran (lot 10 ;
 * la suppression s'y confirme), ailleurs : annule le trace en cours.
 * En main, il montre les contours des parcelles proches ({@code ParcelClient}).
 */
public class SurveyorCordItem extends Item {

    private static final String CORNER = "corner";
    /** 1.1.0 (lot 10) : parcelle a redessiner (bouton « Redimensionner » de son ecran) : les deux prochains coins la retracent. */
    public static final String RESIZE = "resize";

    public SurveyorCordItem(Properties props) {
        super(props);
    }

    @Nullable
    public static BlockPos corner(ItemStack stack) {
        CompoundTag t = stack.getTag();
        return t != null && t.contains(CORNER) ? NbtUtils.readBlockPos(t.getCompound(CORNER)) : null;
    }

    @Override
    public @NotNull InteractionResult useOn(@NotNull UseOnContext ctx) {
        if (!(ctx.getLevel() instanceof ServerLevel level) || !(ctx.getPlayer() instanceof ServerPlayer player)) {
            return InteractionResult.SUCCESS;
        }
        return click(level, player, ctx.getItemInHand(), ctx.getClickedPos());
    }

    /** 1.1.0 (lot 18) : clic hors de portee : le bloc vise jusqu'a 32 blocs compte (une grande parcelle se trace sans aller a l'autre bout). */
    @Override
    public @NotNull InteractionResultHolder<ItemStack> use(@NotNull Level level, @NotNull Player player, @NotNull InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (player.pick(32, 1, false) instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK) {
            if (level instanceof ServerLevel sl && player instanceof ServerPlayer sp) {
                click(sl, sp, stack, hit.getBlockPos());
            }
            return InteractionResultHolder.success(stack);
        }
        return InteractionResultHolder.pass(stack);
    }

    private static InteractionResult click(ServerLevel level, ServerPlayer player, ItemStack stack, BlockPos pos) {
        ParcelData d = ParcelData.get(level);
        PlayerVillages.Village v = VillageClaims.here(level, pos, player.getUUID());
        if (v == null) {
            say(player, PlayerVillages.get(level.getServer()).at(level, pos) == null ? "parcel.pioneers.msg.no_village" : "parcel.pioneers.msg.no_right");
            return InteractionResult.CONSUME;
        }
        if (player.isShiftKeyDown()) {
            //1.1.0 (lot 10) : Maj + clic droit dans une parcelle = son ecran (renommer, redimensionner, supprimer...) ; ailleurs : annule le trace
            Parcel p = d.at(pos);
            if (p == null) {
                //1.1.0 (lot 18) : le sol sous une parcelle peu profonde compte aussi
                p = d.at(pos.above());
            }
            stack.removeTagKey(CORNER);
            stack.removeTagKey(RESIZE);
            if (p != null && p.village.equals(v.founder)) {
                ParcelLogic.settle(level, d, p);
                ParcelService.open(player, level, p);
            } else {
                say(player, "parcel.pioneers.msg.cancel");
            }
            return InteractionResult.CONSUME;
        }
        BlockPos a = corner(stack);
        if (a == null) {
            stack.getOrCreateTag().put(CORNER, NbtUtils.writeBlockPos(pos));
            player.displayClientMessage(Component.translatable("parcel.pioneers.msg.corner", pos.getX(), pos.getY(), pos.getZ()), true);
            return InteractionResult.CONSUME;
        }
        stack.removeTagKey(CORNER);
        CompoundTag tag = stack.getTag();
        if (tag != null && tag.contains(RESIZE)) {
            Parcel old = d.get(tag.getInt(RESIZE));
            stack.removeTagKey(RESIZE);
            if (old != null && old.village.equals(v.founder)) {
                resize(level, player, v, d, old, a, pos, Math.min(a.getY(), pos.getY()) + 1);
                return InteractionResult.CONSUME;
            }
        }
        report(level, player, v, ParcelLogic.draw(level, v, a, pos, player.getUUID()));
        return InteractionResult.CONSUME;
    }

    /** 1.1.0 (lot 18) : dit le resultat d'un trace : taille et type, chunks pris au passage ; un refus reste dans la discussion. */
    static void report(ServerLevel level, ServerPlayer player, PlayerVillages.Village v, ParcelLogic.Drawn r) {
        if (r.parcel() == null) {
            player.displayClientMessage(Component.translatable("parcel.pioneers.msg.refused", Component.translatable("parcel.pioneers.fault." + r.fault())),
                  false);
            return;
        }
        Parcel p = r.parcel();
        player.displayClientMessage(Component.translatable(r.redrawn() ? "parcel.pioneers.msg.resized" : "parcel.pioneers.msg.created", p.width(), p.depth(),
              ParcelLogic.title(p)), false);
        if (r.chunks() > 0) {
            player.displayClientMessage(Component.translatable("parcel.pioneers.msg.grown", r.chunks(), v.chunks.size(), VillageRules.MAX_CHUNKS), false);
        }
        push(level, player);
    }

    @Override
    public void appendHoverText(@NotNull ItemStack stack, @Nullable net.minecraft.world.level.Level level, @NotNull java.util.List<Component> tooltip,
          @NotNull net.minecraft.world.item.TooltipFlag flag) {
        fr.pioneers.core.tooltip.Tooltips.of(tooltip).desc("item.pioneers.surveyor_cord.desc");
    }

    /**
     * 1.1.0 (lot 10) : retrace une parcelle existante entre deux coins ({@link ParcelLogic#reshape} : hauteurs gardees, village agrandi au
     * besoin) ; refuse si elle chevauche une autre parcelle ou laisse dehors un de ses blocs inscrits.
     */
    public static void resize(ServerLevel level, ServerPlayer player, PlayerVillages.Village v, ParcelData d, Parcel old, BlockPos a, BlockPos b,
          int base) {
        ParcelLogic.Drawn r = ParcelLogic.reshape(level, v, old, a.getX(), a.getZ(), b.getX(), b.getZ(), base, player.getUUID(), java.util.List.of());
        if (r.parcel() != null) {
            ParcelLogic.settle(level, d, old);
        }
        report(level, player, v, r);
    }

    private static void say(ServerPlayer p, String key) {
        p.displayClientMessage(Component.translatable(key), true);
    }

    /** Envoie au joueur les contours des parcelles proches. */
    public static void push(ServerLevel level, ServerPlayer player) {
        RpNet.send(player, RpActions.PARCELS, ParcelLogic.list(level, player));
    }
}
