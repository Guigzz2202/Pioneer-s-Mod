package fr.pioneers.society.village.job;

import fr.pioneers.society.village.parcel.Parcel;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.storage.loot.BuiltInLootTables;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.Vec3;

/**
 * 1.1.0 (lot 3) : la Cabane du pecheur et ses Pecheries. Au bord d'une eau de surface de la pecherie, un geste de 10 s (canne en case
 * Outil) tire une prise de la table de peche vanilla (sans tresor : il ne peche pas en eau libre avec un flotteur) ; arret au « garder N »
 * des poissons.
 */
public final class FishActivity implements Activity {

    static final FishActivity INSTANCE = new FishActivity();
    static final int SCAN = 48, CAST = 200;

    private FishActivity() {
    }

    @Override
    public @Nullable Task next(Ctx c) {
        if (c.works.isEmpty()) {
            c.status = "no_work_parcel";
            return null;
        }
        if (!c.tile.hasTool()) {
            c.status = "no_tool";
            return null;
        }
        if (!c.tile.canStore(c.level, new ItemStack(Items.COD, 4))) {
            c.status = "storage_full";
            return null;
        }
        if (!c.tile.wants(c.level, c.kind.product("fish"))) {
            c.status = "enough";
            return null;
        }
        int total = 0;
        for (Parcel p : c.works) {
            total += p.width() * p.depth();
        }
        for (int i = 0; i < SCAN && total > 0; i++) {
            BlockPos col = LumberActivity.column(c.works, Math.floorMod(c.tile.cursor++, total));
            Parcel p = LumberActivity.owner(c.works, col);
            for (int y = Math.min(p.y1 - 1, p.base + 2); y >= Math.max(p.y0, p.base - 3); y--) {
                BlockPos at = new BlockPos(col.getX(), y, col.getZ());
                if (c.level.getBlockState(at).isAir()) {
                    continue;
                }
                if (c.level.getFluidState(at).is(FluidTags.WATER) && c.level.getFluidState(at).isSource() && c.level.getBlockState(at.above()).isAir()
                    && !c.tile.skipped(at, c.now())) {
                    //on vise la rive : on tient le bloc d'eau pour le geste (le chemin s'arrete a cote)
                    c.tile.cursor += 7;
                    return new Task(at, JobLevels.ticks(CAST, c.level()), FishActivity::fish);
                }
                break;
            }
        }
        c.status = "no_water";
        return null;
    }

    static void fish(Ctx c) {
        ItemStack rod = c.tile.tool.getStackInSlot(0);
        if (rod.isEmpty()) {
            return;
        }
        LootParams params = new LootParams.Builder(c.level).withParameter(LootContextParams.ORIGIN, Vec3.atCenterOf(c.target))
              .withParameter(LootContextParams.TOOL, rod).withLuck(0).create(LootContextParamSets.FISHING);
        LootTable table = c.level.getServer().getLootData().getLootTable(BuiltInLootTables.FISHING);
        for (ItemStack s : table.getRandomItems(params)) {
            c.produce(s);
        }
        c.level.playSound(null, c.target, SoundEvents.FISHING_BOBBER_SPLASH, SoundSource.NEUTRAL, 0.4F, 1.0F);
        c.tile.wear(c.level, c.level.random);
        c.tile.addXp(1);
    }
}
