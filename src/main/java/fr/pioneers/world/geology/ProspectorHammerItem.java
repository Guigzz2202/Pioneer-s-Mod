package fr.pioneers.world.geology;

import fr.pioneers.tech.bronze.BronzeEvents;
import fr.pioneers.core.Texts;
import fr.pioneers.core.tooltip.Tooltips;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.PickaxeItem;
import net.minecraft.world.item.Tier;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Marteau de prospecteur : pic leger (mine la pierre) qui sonde le sous-sol au clic droit sur le sol. Sur un gisement : son minerai, sa
 * reserve et le niveau de foreuse ; puis les gisements les plus proches.
 * <p>
 * 1.0.7 (Guillaume, 13/12/2026 : « que les pioches de prospection soient largement plus fortes ») : portee de 192 a 1 024 blocs selon le
 * tier du materiau ({@link fr.pioneers.tech.materials.PiTiers#prospectorRange}), et les {@link #SHOWN} gisements les plus proches avec
 * LEUR MINERAI (un par minerai), leur distance et leur direction ; coordonnees a partir du tier 2 (acier, laiton).
 */
public class ProspectorHammerItem extends PickaxeItem {

    public static final int RANGE = 192;
    /** Gisements nommes par coup de marteau (un par minerai). */
    public static final int SHOWN = 3;
    private static final String[] DIRS = {"south", "south_west", "west", "north_west", "north", "north_east", "east", "south_east"};

    /** Portee de l'echo (blocs) : les marteaux des tiers superieurs sondent plus loin. */
    private final int range;
    /** Coordonnees des gisements dans le rapport (tier 2 et plus). */
    private final boolean coordinates;

    public ProspectorHammerItem(Tier tier, Properties properties) {
        this(tier, RANGE, properties);
    }

    public ProspectorHammerItem(Tier tier, int range, Properties properties) {
        super(tier, 0, -2.6F, properties);
        this.range = range;
        this.coordinates = range >= fr.pioneers.tech.materials.PiTiers.PROSPECTOR_COORDINATES;
    }

    public int range() {
        return range;
    }

    @NotNull
    @Override
    public InteractionResult useOn(@NotNull UseOnContext context) {
        Player player = context.getPlayer();
        Level level = context.getLevel();
        if (player == null) {
            return InteractionResult.PASS;
        }
        if (level.isClientSide) {
            return InteractionResult.SUCCESS;
        }
        ServerLevel server = (ServerLevel) level;
        BlockPos pos = context.getClickedPos();
        server.playSound(null, pos, SoundEvents.STONE_HIT, SoundSource.PLAYERS, 1F, 0.7F + server.random.nextFloat() * 0.3F);
        for (Component line : report(server, pos, range, coordinates)) {
            player.displayClientMessage(line, false);
        }
        //1.0.7 : les filons nommes rejoignent les filons connus du joueur (carte et minimap)
        if (player instanceof net.minecraft.server.level.ServerPlayer sp) {
            List<Deposits.Deposit> found = new ArrayList<>();
            Deposits.Deposit here = Deposits.at(server, pos.getX() >> 4, pos.getZ() >> 4);
            if (here != null) {
                found.add(here);
            }
            for (Deposits.Nearest n : Deposits.nearestTypes(server, pos, range, here == null ? SHOWN : SHOWN - 1, true)) {
                found.add(n.deposit());
            }
            fr.pioneers.world.geology.known.KnownDeposits.discover(sp, server, found);
        }
        context.getItemInHand().hurtAndBreak(1, player, p -> p.broadcastBreakEvent(context.getHand()));
        player.getCooldowns().addCooldown(this, 20);
        BronzeEvents.award(server, pos, "prospect");
        return InteractionResult.CONSUME;
    }

    public static List<Component> report(ServerLevel level, BlockPos pos) {
        return report(level, pos, RANGE, false);
    }

    /** Rapport du coup de marteau : gisement sous les pieds, puis les plus proches dans la portee (un par minerai). */
    public static List<Component> report(ServerLevel level, BlockPos pos, int range, boolean coordinates) {
        List<Component> out = new ArrayList<>();
        Deposits.Deposit here = Deposits.at(level, pos.getX() >> 4, pos.getZ() >> 4);
        if (here != null) {
            int left = here.left(level);
            out.add(Component.translatable("geology.pioneers.here", Component.translatable(here.type().translationKey()).withStyle(ChatFormatting.GOLD),
                  Texts.grouped(left), Texts.grouped(here.reserve()),
                  here.type().tier()).withStyle(ChatFormatting.AQUA));
        }
        List<Deposits.Nearest> near = Deposits.nearestTypes(level, pos, range, here == null ? SHOWN : SHOWN - 1, true);
        if (near.isEmpty()) {
            if (here == null) {
                out.add(Component.translatable("geology.pioneers.nothing", range).withStyle(ChatFormatting.GRAY));
            }
            return out;
        }
        out.add(Component.translatable("geology.pioneers.near_header", Texts.grouped(range)).withStyle(ChatFormatting.YELLOW));
        for (Deposits.Nearest n : near) {
            out.add(line(n, pos, coordinates));
        }
        return out;
    }

    /** « Magnetite a ~120 blocs, vers le nord-est (x, z) ». */
    public static Component line(Deposits.Nearest near, BlockPos pos, boolean coordinates) {
        Component name = Component.translatable(near.deposit().type().translationKey()).withStyle(ChatFormatting.GOLD);
        int dist = (int) Math.max(1, Math.round(near.distance() / 4.0) * 4);
        Component dir = Component.translatable("geology.pioneers.dir." + direction(pos, near.x(), near.z()));
        if (coordinates) {
            BlockPos c = Deposits.center(near.deposit(), pos.getY());
            return Component.translatable("geology.pioneers.near_type_at", name, Texts.grouped(dist), dir, c.getX(), c.getZ())
                  .withStyle(ChatFormatting.YELLOW);
        }
        return Component.translatable("geology.pioneers.near_type", name, Texts.grouped(dist), dir).withStyle(ChatFormatting.YELLOW);
    }

    /** Huit directions de la rose des vents, de {@code pos} vers (x, z). */
    public static String direction(BlockPos pos, int x, int z) {
        double angle = Math.toDegrees(Math.atan2(-(x - pos.getX()), z - pos.getZ()));
        return DIRS[(int) Math.floorMod(Math.round(angle / 45.0), 8)];
    }

    @Override
    public void appendHoverText(@NotNull ItemStack stack, @Nullable Level level, @NotNull List<Component> tooltip, @NotNull TooltipFlag flag) {
        Tooltips tips = Tooltips.of(tooltip);
        tips.spec("geology.pioneers.hammer_range", Texts.grouped(range));
        tips.hint("geology.pioneers.hammer_tip");
    }
}
