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
 * deux (sol = le plus bas des deux coins, hauteurs par defaut de son futur type) ; Maj + clic droit dans une parcelle : elle est retiree.
 * En main, il montre les contours des parcelles proches ({@code ParcelClient}).
 */
public class SurveyorCordItem extends Item {

    private static final String CORNER = "corner";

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
            Parcel p = d.at(pos);
            if (p != null && p.village.equals(v.founder)) {
                d.remove(p);
                say(player, "parcel.pioneers.msg.removed");
                push(level, player);
            }
            stack.removeTagKey(CORNER);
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

    private static void say(ServerPlayer p, String key) {
        p.displayClientMessage(Component.translatable(key), true);
    }

    /** Envoie au joueur les contours des parcelles proches. */
    public static void push(ServerLevel level, ServerPlayer player) {
        PlayerVillages.Village mine = PlayerVillages.get(level.getServer()).of(player.getUUID());
        RpNet.send(player, RpActions.PARCELS, ParcelLogic.list(level, player.blockPosition(), mine == null ? null : mine.founder));
    }
}
