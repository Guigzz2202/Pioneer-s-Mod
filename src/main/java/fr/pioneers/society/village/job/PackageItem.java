package fr.pioneers.society.village.job;

import fr.pioneers.core.tooltip.Tooltips;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.NotNull;

/**
 * 1.1.0 (lot 5) : le COLIS POSTAL d'une commande du village : il arrive a la boite aux lettres (NBT {@code letter.k = package} pour l'avis
 * de la boite) ; clic droit = on l'ouvre et son contenu va a l'inventaire (le reste tombe au sol).
 */
public class PackageItem extends Item {

    public PackageItem(Properties props) {
        super(props);
    }

    public static ItemStack make(List<ItemStack> contents, @Nullable UUID village) {
        ItemStack s = new ItemStack(JobBlocks.PACKAGE.get());
        CompoundTag t = s.getOrCreateTag();
        ListTag l = new ListTag();
        for (ItemStack c : contents) {
            if (!c.isEmpty()) {
                l.add(c.save(new CompoundTag()));
            }
        }
        t.put("contents", l);
        CompoundTag letter = new CompoundTag();
        letter.putString("k", "package");
        t.put("letter", letter);
        return s;
    }

    static List<ItemStack> contents(ItemStack s) {
        List<ItemStack> out = new ArrayList<>();
        CompoundTag t = s.getTag();
        if (t != null) {
            for (Tag x : t.getList("contents", Tag.TAG_COMPOUND)) {
                ItemStack c = ItemStack.of((CompoundTag) x);
                if (!c.isEmpty()) {
                    out.add(c);
                }
            }
        }
        return out;
    }

    @Override
    public @NotNull InteractionResultHolder<ItemStack> use(@NotNull Level level, @NotNull Player player, @NotNull InteractionHand hand) {
        ItemStack s = player.getItemInHand(hand);
        if (!level.isClientSide) {
            for (ItemStack c : contents(s)) {
                if (!player.getInventory().add(c)) {
                    player.drop(c, false);
                }
            }
            level.playSound(null, player.blockPosition(), SoundEvents.BUNDLE_DROP_CONTENTS, SoundSource.PLAYERS, 0.8F, 1.0F);
            s.shrink(1);
        }
        return InteractionResultHolder.sidedSuccess(s, level.isClientSide);
    }

    @Override
    public void appendHoverText(@NotNull ItemStack stack, @Nullable Level level, @NotNull List<Component> tooltip, @NotNull TooltipFlag flag) {
        Tooltips tips = Tooltips.of(tooltip);
        tips.desc("item.pioneers.village_package.desc");
        for (ItemStack c : contents(stack)) {
            tips.desc(Component.literal(c.getCount() + " × ").append(c.getHoverName()));
        }
    }
}
