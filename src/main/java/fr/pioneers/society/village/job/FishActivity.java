package fr.pioneers.society.village.job;

import fr.pioneers.farm.crustacean.PiCrustaceans;
import fr.pioneers.farm.crustacean.TrapBlock;
import fr.pioneers.farm.crustacean.TrapTile;
import fr.pioneers.society.village.parcel.Parcel;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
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
 * des poissons. Lot 12 (ecran de la Pecherie) : il releve aussi les CASIERS et les FILETS du mod poses dans la Pecherie (prises au
 * stockage, casiers reappates avec les appats du stockage), sans canne ; la canne et les pieges se cochent par Pecherie.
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
        if (!c.tile.canStore(c.level, new ItemStack(Items.COD, 4))) {
            c.status = "storage_full";
            return null;
        }
        //1.1.0 (lot 12) : pieges (casiers, filets) de la Pecherie : prises a relever, casiers a reappater
        boolean bait = c.tile.count(c.level, s -> s.is(PiCrustaceans.BAITS)) > 0, needBait = false;
        for (Parcel p : c.works) {
            if (p.settings.getBoolean("no_traps")) {
                continue;
            }
            for (TrapTile t : traps(c.level, p)) {
                if (c.tile.skipped(t.getBlockPos(), c.now())) {
                    continue;
                }
                boolean empty = t.kind() == TrapBlock.Kind.POT && t.bait().getCount() < TrapTile.BAIT_MAX / 2;
                if (t.caught() > 0 && (t.full() || t.caught() >= 3) || empty && bait) {
                    return new Task(t.getBlockPos(), JobLevels.ticks(TRAP, c.level()), FishActivity::tend);
                }
                needBait |= empty;
            }
        }
        boolean rod = false;
        for (Parcel p : c.works) {
            rod |= !p.settings.getBoolean("no_rod");
        }
        if (!rod) {
            c.status = needBait ? "no_bait" : "nothing";
            return null;
        }
        if (!c.tile.hasTool()) {
            c.status = "no_tool";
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
            if (p.settings.getBoolean("no_rod")) {
                continue;
            }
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
        c.status = needBait ? "no_bait" : "no_water";
        return null;
    }

    static final int TRAP = 60;
    /** Poissons du mod (tag), gardes pour la fin comme appat. */
    static final net.minecraft.tags.TagKey<net.minecraft.world.item.Item> FISH = net.minecraft.tags.ItemTags.create(fr.pioneers.Pioneers.rl("fish"));

    /** Casiers et filets du mod poses dans la Pecherie. */
    public static List<TrapTile> traps(ServerLevel level, Parcel p) {
        List<TrapTile> out = new ArrayList<>();
        for (int cx = p.x0 >> 4; cx <= p.x1 >> 4; cx++) {
            for (int cz = p.z0 >> 4; cz <= p.z1 >> 4; cz++) {
                if (!level.hasChunk(cx, cz)) {
                    continue;
                }
                for (Map.Entry<BlockPos, BlockEntity> e : level.getChunk(cx, cz).getBlockEntities().entrySet()) {
                    if (e.getValue() instanceof TrapTile t && p.contains(e.getKey())) {
                        out.add(t);
                    }
                }
            }
        }
        return out;
    }

    /** Releve un piege (prises au stockage) et reappate un casier avec les appats du stockage. */
    static void tend(Ctx c) {
        if (!(c.level.getBlockEntity(c.target) instanceof TrapTile t)) {
            return;
        }
        int got = 0;
        for (ItemStack s : t.takeCatch()) {
            got += s.getCount();
            c.produce(s);
        }
        if (t.kind() == TrapBlock.Kind.POT && t.bait().getCount() < TrapTile.BAIT_MAX) {
            //les appats d'abord (appat, ver de terre, chair), le poisson pris en dernier recours
            java.util.function.Predicate<ItemStack> same = s -> s.is(PiCrustaceans.BAITS) && (t.bait().isEmpty() || ItemStack.isSameItemSameTags(s, t.bait()));
            ItemStack b = c.tile.take(c.level, s -> same.test(s) && !s.is(net.minecraft.tags.ItemTags.FISHES) && !s.is(FISH), TrapTile.BAIT_MAX - t.bait().getCount());
            if (b.isEmpty()) {
                b = c.tile.take(c.level, same, TrapTile.BAIT_MAX - t.bait().getCount());
            }
            if (!b.isEmpty()) {
                c.store(t.addBait(b));
            }
        }
        if (got > 0) {
            c.level.playSound(null, c.target, SoundEvents.FISHING_BOBBER_SPLASH, SoundSource.BLOCKS, 0.5F, 1.1F);
            c.tile.addXp(1);
        }
        c.tile.skip.put(c.target, c.now() + 400);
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
