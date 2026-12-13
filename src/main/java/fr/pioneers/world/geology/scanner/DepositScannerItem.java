package fr.pioneers.world.geology.scanner;

import fr.pioneers.core.Texts;
import fr.pioneers.core.tooltip.GearTips;
import fr.pioneers.core.tooltip.Tooltips;
import fr.pioneers.equipment.gear.electric.ElectricCharge;
import fr.pioneers.equipment.gear.electric.PoweredItem;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.common.capabilities.ICapabilityProvider;
import net.minecraftforge.fml.DistExecutor;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * 1.0.7 (Guillaume, 13/12/2026 : « un scanneur qui fonctionne un peu comme un /locate pour la veine que le joueur cherche, MK1 a 4, portee
 * 2000, 4000, 8000, 16000 blocs ») : scanner de gisements electrique. Clic droit : un ecran liste les gisements de la dimension ; un clic
 * sur l'un d'eux lance le balayage ({@link DepositLocator}, etale sur plusieurs ticks) qui rend le plus proche encore exploitable : ses
 * coordonnees, sa distance, sa direction ; il rejoint les filons connus de la carte. Chaque balayage coute {@link #scanCost()} FE ; recharge comme le set
 * Voltaique (buffer d'energie, etabli de modulation, chargeurs).
 */
public class DepositScannerItem extends Item implements PoweredItem {

    /** Portee (blocs) par MK. */
    public static final int[] RANGES = {2_000, 4_000, 8_000, 16_000};
    /** Reserve (FE) et cout d'un balayage (FE) par MK : dix balayages par charge. */
    public static final long[] CAPACITIES = {200_000, 400_000, 800_000, 1_600_000};
    public static final long[] COSTS = {20_000, 40_000, 80_000, 160_000};

    /** 1 a 4. */
    private final int mk;

    public DepositScannerItem(int mk, Properties properties) {
        super(properties.stacksTo(1).rarity(mk >= 3 ? Rarity.RARE : Rarity.UNCOMMON));
        this.mk = mk;
    }

    public int mk() {
        return mk;
    }

    public int range() {
        return RANGES[mk - 1];
    }

    public long scanCost() {
        return COSTS[mk - 1];
    }

    @Override
    public long energyCapacity() {
        return CAPACITIES[mk - 1];
    }

    @NotNull
    @Override
    public InteractionResultHolder<ItemStack> use(@NotNull Level level, @NotNull Player player, @NotNull InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (level.isClientSide) {
            DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> fr.pioneers.world.geology.scanner.client.DepositScannerClient.open(hand));
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    @Override
    public ICapabilityProvider initCapabilities(ItemStack stack, @Nullable CompoundTag nbt) {
        return ElectricCharge.provider(stack);
    }

    @Override
    public boolean isBarVisible(@NotNull ItemStack stack) {
        return true;
    }

    @Override
    public int getBarWidth(@NotNull ItemStack stack) {
        return Math.round(13F * ElectricCharge.ratio(stack));
    }

    @Override
    public int getBarColor(@NotNull ItemStack stack) {
        return ElectricCharge.ENERGY_BAR;
    }

    @Override
    public boolean shouldCauseReequipAnimation(ItemStack oldStack, ItemStack newStack, boolean slotChanged) {
        return slotChanged || oldStack.getItem() != newStack.getItem();
    }

    @Override
    public void appendHoverText(@NotNull ItemStack stack, @Nullable Level level, @NotNull List<Component> tooltip, @NotNull TooltipFlag flag) {
        Tooltips tips = Tooltips.of(tooltip);
        tips.desc("item.pioneers.deposit_scanner.desc");
        tips.spec("item.pioneers.deposit_scanner.range", Texts.grouped(range()));
        tips.spec("item.pioneers.deposit_scanner.cost", Texts.grouped(scanCost()));
        ElectricCharge.tooltip(stack, tooltip);
        GearTips.rank(tips, GearTips.MK1 + mk - 1);
        tips.hint("item.pioneers.deposit_scanner.hint");
    }
}
