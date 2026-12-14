package fr.pioneers.society.village.job;

import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemStackHandler;
import net.minecraftforge.items.SlotItemHandler;
import org.jetbrains.annotations.NotNull;

/**
 * 1.1.0 (lot 3) : menu d'un bloc metier : la case Outil du bloc et l'inventaire du joueur. Le reste de l'interface (produits, parcelles,
 * habitants, niveau) passe par les actions {@code JOB_VIEW} / {@code JOB_EDIT} ({@link JobService}).
 */
public class JobMenu extends AbstractContainerMenu {

    public static final int TOOL_X = 196, TOOL_Y = 22, INV_X = 30, INV_Y = 140;
    public final BlockPos pos;
    @Nullable
    private final JobTile tile;

    public JobMenu(int id, Inventory inv, JobTile tile) {
        this(id, inv, tile.getBlockPos(), tile.tool, tile);
    }

    private JobMenu(int id, Inventory inv, BlockPos pos, IItemHandler tool, @Nullable JobTile tile) {
        super(JobBlocks.MENU.get(), id);
        this.pos = pos;
        this.tile = tile;
        addSlot(new SlotItemHandler(tool, 0, TOOL_X, TOOL_Y));
        for (int r = 0; r < 3; r++) {
            for (int c = 0; c < 9; c++) {
                addSlot(new Slot(inv, c + r * 9 + 9, INV_X + c * 18, INV_Y + r * 18));
            }
        }
        for (int c = 0; c < 9; c++) {
            addSlot(new Slot(inv, c, INV_X + c * 18, INV_Y + 58));
        }
    }

    public static JobMenu client(int id, Inventory inv, FriendlyByteBuf buf) {
        BlockPos pos = buf.readBlockPos();
        IItemHandler tool = inv.player.level().getBlockEntity(pos) instanceof JobTile t ? t.tool : new ItemStackHandler(1);
        return new JobMenu(id, inv, pos, tool, null);
    }

    @Override
    public @NotNull ItemStack quickMoveStack(@NotNull Player player, int index) {
        Slot slot = slots.get(index);
        if (!slot.hasItem()) {
            return ItemStack.EMPTY;
        }
        ItemStack s = slot.getItem();
        ItemStack copy = s.copy();
        if (index == 0) {
            if (!moveItemStackTo(s, 1, slots.size(), true)) {
                return ItemStack.EMPTY;
            }
        } else if (!slots.get(0).mayPlace(s) || !moveItemStackTo(s, 0, 1, false)) {
            return ItemStack.EMPTY;
        }
        slot.setChanged();
        return copy;
    }

    @Override
    public boolean stillValid(@NotNull Player player) {
        return tile == null ? player.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) < 64
                            : !tile.isRemoved() && player.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) < 64;
    }
}
