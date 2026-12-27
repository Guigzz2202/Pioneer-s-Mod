package fr.pioneers.society.village.parcel;

import fr.pioneers.core.profile.RpActions;
import fr.pioneers.core.profile.RpNet;
import fr.pioneers.society.village.hall.PlayerVillages;
import fr.pioneers.society.village.hall.VillageAccess;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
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
        BlockPos pos = ctx.getClickedPos();
        ItemStack stack = ctx.getItemInHand();
        PlayerVillages.Village v = PlayerVillages.get(level.getServer()).at(level, pos);
        if (v == null) {
            say(player, "parcel.pioneers.msg.no_village");
            return InteractionResult.CONSUME;
        }
        if (!VillageAccess.manage(level.getServer(), player.getUUID(), v)) {
            say(player, "parcel.pioneers.msg.no_right");
            return InteractionResult.CONSUME;
        }
        ParcelData d = ParcelData.get(level);
        if (player.isShiftKeyDown()) {
            //1.1.0 (lot 10) : Maj + clic droit dans une parcelle = son ecran (renommer, redimensionner, supprimer...) ; ailleurs : annule le trace
            Parcel p = d.at(pos);
            stack.removeTagKey(CORNER);
            stack.removeTagKey(RESIZE);
            if (p != null && p.village.equals(v.founder)) {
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
        int base = Math.min(a.getY(), pos.getY()) + 1;
        CompoundTag tag = stack.getTag();
        if (tag != null && tag.contains(RESIZE)) {
            Parcel old = d.get(tag.getInt(RESIZE));
            stack.removeTagKey(RESIZE);
            if (old != null && old.village.equals(v.founder)) {
                resize(level, player, v, d, old, a, pos, base);
                return InteractionResult.CONSUME;
            }
        }
        ParcelType t = ParcelType.UNTYPED;
        Parcel q = new Parcel(-1, v.founder, a.getX(), base - t.down, a.getZ(), pos.getX(), base + t.up, pos.getZ(), base);
        String fault = ParcelLogic.createFault(level, v, q);
        if (fault != null) {
            say(player, "parcel.pioneers.fault." + fault);
            return InteractionResult.CONSUME;
        }
        Parcel p = d.add(v.founder, q.x0, q.y0, q.z0, q.x1, q.y1, q.z1, base);
        p.beds = ParcelData.countBeds(level, p);
        player.displayClientMessage(Component.translatable("parcel.pioneers.msg.created", p.width(), p.depth(),
              Component.translatable("parcel.pioneers.type." + p.type().id())), false);
        push(level, player);
        return InteractionResult.CONSUME;
    }

    @Override
    public void appendHoverText(@NotNull ItemStack stack, @Nullable net.minecraft.world.level.Level level, @NotNull java.util.List<Component> tooltip,
          @NotNull net.minecraft.world.item.TooltipFlag flag) {
        fr.pioneers.core.tooltip.Tooltips.of(tooltip).desc("item.pioneers.surveyor_cord.desc");
    }

    /**
     * 1.1.0 (lot 10) : retrace une parcelle existante entre deux coins (hauteurs gardees) ; refuse si elle deborde du village, chevauche
     * une autre parcelle ou laisse dehors un de ses blocs inscrits.
     */
    public static void resize(ServerLevel level, ServerPlayer player, PlayerVillages.Village v, ParcelData d, Parcel old, BlockPos a, BlockPos b,
          int base) {
        int up = old.y1 - old.base, down = old.base - old.y0;
        Parcel q = new Parcel(old.id, v.founder, a.getX(), base - down, a.getZ(), b.getX(), base + up, b.getZ(), base);
        String fault = ParcelRules.sizeFault(q.width(), q.depth());
        if (fault == null) {
            for (int cx = q.x0 >> 4; cx <= q.x1 >> 4 && fault == null; cx++) {
                for (int cz = q.z0 >> 4; cz <= q.z1 >> 4; cz++) {
                    if (!v.chunks.contains(net.minecraft.world.level.ChunkPos.asLong(cx, cz))) {
                        fault = "outside_village";
                        break;
                    }
                }
            }
        }
        if (fault == null) {
            for (Parcel o : d.touching(q)) {
                if (o.id != old.id && !ParcelRules.nestOk(q, o) && !ParcelRules.nestOk(o, q)) {
                    fault = "overlap";
                    break;
                }
            }
        }
        if (fault == null) {
            for (BlockPos in : old.blocks.keySet()) {
                if (!q.contains(in)) {
                    fault = "resize_blocks";
                    break;
                }
            }
        }
        if (fault != null) {
            say(player, "parcel.pioneers.fault." + fault);
            return;
        }
        old.x0 = q.x0;
        old.x1 = q.x1;
        old.z0 = q.z0;
        old.z1 = q.z1;
        old.base = base;
        old.heights(up, down);
        d.reindex(old);
        old.beds = ParcelData.countBeds(level, old);
        d.setDirty();
        player.displayClientMessage(Component.translatable("parcel.pioneers.msg.resized", old.width(), old.depth()), true);
        push(level, player);
    }

    private static void say(ServerPlayer p, String key) {
        p.displayClientMessage(Component.translatable(key), true);
    }

    /** Envoie au joueur les contours des parcelles proches. */
    public static void push(ServerLevel level, ServerPlayer player) {
        PlayerVillages.Village mine = PlayerVillages.get(level.getServer()).of(player.getUUID());
        RpNet.send(player, RpActions.PARCELS, ParcelLogic.list(level, player.blockPosition(), mine == null ? null : mine.founder));
    }
}
