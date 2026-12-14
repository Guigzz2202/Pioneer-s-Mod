package fr.pioneers.society.village.job;

import fr.pioneers.society.village.parcel.Parcel;
import fr.pioneers.society.village.parcel.ParcelType;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.Sheep;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.FarmBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

/**
 * 1.1.0 (lot 3) : la Ferme, ses Champs et ses Enclos. Champ : recolte les cultures mures (et replante de leur graine), seme la terre
 * labouree avec les produits coches dont le stock est sous leur « garder N », laboure la terre arrosee (houe en case Outil). Enclos :
 * ramasse ce qui traine (oeufs, laine, plumes), tond les moutons (cisailles du stockage), fait reproduire sous la taille du troupeau
 * (« garder N » du produit troupeau, 6 par defaut) avec la nourriture du stockage, abat le surplus adulte. Une tache sur deux va aux
 * Enclos quand il y en a.
 */
public final class FarmActivity implements Activity {

    static final FarmActivity INSTANCE = new FarmActivity();
    static final int SCAN = 64, HARVEST = 30, SOW = 20, TILL = 30, ANIMAL = 60;

    private FarmActivity() {
    }

    @Override
    public @Nullable Task next(Ctx c) {
        List<Parcel> fields = new ArrayList<>(), pens = new ArrayList<>();
        for (Parcel p : c.works) {
            (p.type() == ParcelType.PEN ? pens : fields).add(p);
        }
        if (fields.isEmpty() && pens.isEmpty()) {
            c.status = "no_work_parcel";
            return null;
        }
        if (!c.tile.canStore(c.level, new ItemStack(Items.WHEAT, 8))) {
            c.status = "storage_full";
            return null;
        }
        boolean pensFirst = !pens.isEmpty() && (c.tile.cursor2++ & 1) == 1;
        Task t = pensFirst ? pen(c, pens) : null;
        if (t == null && !fields.isEmpty()) {
            t = field(c, fields);
        }
        if (t == null && !pensFirst && !pens.isEmpty()) {
            t = pen(c, pens);
        }
        return t;
    }

    // ------------------------------------------------------------------ champs

    @Nullable
    private static Task field(Ctx c, List<Parcel> fields) {
        int total = 0;
        for (Parcel p : fields) {
            total += p.width() * p.depth();
        }
        boolean hoe = c.tile.hasTool();
        JobKind.Product sow = sowable(c);
        for (int i = 0; i < SCAN && total > 0; i++) {
            BlockPos col = LumberActivity.column(fields, Math.floorMod(c.tile.cursor++, total));
            Parcel p = LumberActivity.owner(fields, col);
            for (int y = Math.min(p.y1 - 1, p.base + 2); y >= Math.max(p.y0, p.base - 2); y--) {
                BlockPos at = new BlockPos(col.getX(), y, col.getZ());
                BlockState s = c.level.getBlockState(at);
                if (s.isAir()) {
                    continue;
                }
                if (c.tile.skipped(at, c.now())) {
                    break;
                }
                if (s.getBlock() instanceof CropBlock crop) {
                    if (crop.isMaxAge(s)) {
                        return new Task(at, JobLevels.ticks(HARVEST, c.level()), FarmActivity::harvest);
                    }
                    break;
                }
                if (s.getBlock() instanceof FarmBlock && c.level.getBlockState(at.above()).isAir() && sow != null) {
                    return new Task(at.above(), JobLevels.ticks(SOW, c.level()), x -> sow(x, sow));
                }
                if (hoe && (s.is(Blocks.DIRT) || s.is(Blocks.GRASS_BLOCK)) && c.level.getBlockState(at.above()).isAir() && wet(c.level, at)) {
                    return new Task(at, JobLevels.ticks(TILL, c.level()), FarmActivity::till);
                }
                break;
            }
        }
        if (!hoe) {
            c.status = "no_tool";
        } else {
            c.status = sow == null ? "no_seed" : "nothing";
        }
        return null;
    }

    /** Prochain produit a semer (coche, stock sous « garder N », graine au stockage), en tournant d'un produit a l'autre. */
    @Nullable
    static JobKind.Product sowable(Ctx c) {
        List<JobKind.Product> crops = new ArrayList<>();
        for (JobKind.Product p : c.kind.products) {
            if (p.seed != null && c.tile.wants(c.level, p) && c.tile.count(c.level, s -> s.is(p.seed)) > 0) {
                crops.add(p);
            }
        }
        return crops.isEmpty() ? null : crops.get(Math.floorMod(c.tile.cursor / 16, crops.size()));
    }

    /** De l'eau a 4 blocs (meme regle que la terre labouree). */
    static boolean wet(ServerLevel level, BlockPos at) {
        for (BlockPos q : BlockPos.betweenClosed(at.offset(-4, 0, -4), at.offset(4, 1, 4))) {
            if (level.getFluidState(q).is(FluidTags.WATER)) {
                return true;
            }
        }
        return false;
    }

    static void harvest(Ctx c) {
        BlockState s = c.level.getBlockState(c.target);
        if (!(s.getBlock() instanceof CropBlock crop) || !crop.isMaxAge(s)) {
            return;
        }
        ItemStack seed = crop.getCloneItemStack(c.level, c.target, s);
        boolean replant = false;
        for (ItemStack d : Block.getDrops(s, c.level, c.target, null, c.h, ItemStack.EMPTY)) {
            if (!replant && ItemStack.isSameItem(d, seed)) {
                d.shrink(1);
                replant = true;
            }
            d.setCount(c.bonus(d.getCount()));
            c.store(d);
        }
        if (!replant) {
            //pas de graine dans la recolte : une du stockage
            replant = !c.tile.take(c.level, x -> ItemStack.isSameItem(x, seed), 1).isEmpty();
        }
        c.level.setBlock(c.target, replant ? crop.getStateForAge(0) : Blocks.AIR.defaultBlockState(), 3);
        c.level.levelEvent(2001, c.target, Block.getId(s));
        c.tile.addXp(1);
    }

    static void sow(Ctx c, JobKind.Product p) {
        if (!c.level.getBlockState(c.target).isAir() || !(c.level.getBlockState(c.target.below()).getBlock() instanceof FarmBlock)) {
            return;
        }
        ItemStack seed = c.tile.take(c.level, s -> s.is(p.seed), 1);
        if (seed.getItem() instanceof net.minecraft.world.item.BlockItem bi) {
            c.level.setBlock(c.target, bi.getBlock().defaultBlockState(), 3);
            c.level.playSound(null, c.target, SoundEvents.CROP_PLANTED, SoundSource.BLOCKS, 1, 1);
        } else if (!seed.isEmpty()) {
            c.store(seed);
        }
    }

    static void till(Ctx c) {
        BlockState s = c.level.getBlockState(c.target);
        if ((s.is(Blocks.DIRT) || s.is(Blocks.GRASS_BLOCK)) && c.level.getBlockState(c.target.above()).isAir()) {
            c.level.setBlock(c.target, Blocks.FARMLAND.defaultBlockState(), 3);
            c.level.playSound(null, c.target, SoundEvents.HOE_TILL, SoundSource.BLOCKS, 1, 1);
            c.tile.wear(c.level, c.level.random);
        }
    }

    // ------------------------------------------------------------------ enclos

    @Nullable
    private static Task pen(Ctx c, List<Parcel> pens) {
        int herd = Math.max(0, c.tile.keep("herd"));
        for (Parcel p : pens) {
            AABB box = p.box();
            //ce qui traine dans l'enclos
            List<ItemEntity> items = c.level.getEntitiesOfClass(ItemEntity.class, box, e -> e.isAlive() && !c.tile.skipped(e.blockPosition(), c.now()));
            if (!items.isEmpty()) {
                return new Task(items.get(0).blockPosition(), 10, x -> gather(x, box));
            }
            List<Animal> animals = c.level.getEntitiesOfClass(Animal.class, box, Animal::isAlive);
            if (animals.isEmpty()) {
                continue;
            }
            //tonte (cisailles du stockage)
            for (Animal a : animals) {
                if (a instanceof Sheep sh && sh.readyForShearing() && c.tile.count(c.level, s -> s.is(Items.SHEARS)) > 0) {
                    return new Task(a.blockPosition(), JobLevels.ticks(ANIMAL, c.level()), x -> shear(x, sh));
                }
            }
            if (!c.tile.on("herd")) {
                continue;
            }
            List<Animal> adults = new ArrayList<>();
            for (Animal a : animals) {
                if (!a.isBaby()) {
                    adults.add(a);
                }
            }
            if (animals.size() > herd && !adults.isEmpty()) {
                Animal victim = adults.get(0);
                return new Task(victim.blockPosition(), JobLevels.ticks(ANIMAL, c.level()), x -> slaughter(x, victim, box));
            }
            if (animals.size() < herd) {
                List<Animal> ready = new ArrayList<>();
                for (Animal a : adults) {
                    if (a.canFallInLove() && a.getAge() == 0 && c.tile.count(c.level, a::isFood) > 0) {
                        ready.add(a);
                    }
                }
                //deux d'une meme espece
                for (int i = 0; i < ready.size(); i++) {
                    for (int j = i + 1; j < ready.size(); j++) {
                        if (ready.get(i).getType() == ready.get(j).getType()) {
                            Animal a = ready.get(i), b = ready.get(j);
                            return new Task(a.blockPosition(), JobLevels.ticks(ANIMAL, c.level()), x -> breed(x, a, b));
                        }
                    }
                }
            }
        }
        return null;
    }

    static void gather(Ctx c, AABB box) {
        for (ItemEntity e : c.level.getEntitiesOfClass(ItemEntity.class, box.intersect(new AABB(c.target).inflate(3)), ItemEntity::isAlive)) {
            ItemStack s = e.getItem();
            ItemStack rest = c.tile.store(c.level, s.copy());
            if (rest.isEmpty()) {
                e.discard();
            } else {
                e.setItem(rest);
                c.tile.skip.put(e.blockPosition(), c.now() + 1200);
            }
        }
    }

    static void shear(Ctx c, Sheep sh) {
        if (!sh.isAlive() || !sh.readyForShearing()) {
            return;
        }
        ItemStack shears = c.tile.take(c.level, s -> s.is(Items.SHEARS), 1);
        if (shears.isEmpty()) {
            return;
        }
        AABB around = sh.getBoundingBox().inflate(2);
        sh.shear(SoundSource.NEUTRAL);
        if (shears.hurt(1, c.level.random, null)) {
            shears = ItemStack.EMPTY;
        }
        c.store(shears);
        for (ItemEntity e : c.level.getEntitiesOfClass(ItemEntity.class, around, ItemEntity::isAlive)) {
            if (e.getItem().is(net.minecraft.tags.ItemTags.WOOL)) {
                c.store(e.getItem().copy());
                e.discard();
            }
        }
        c.tile.addXp(1);
    }

    static void slaughter(Ctx c, Animal a, AABB box) {
        if (!a.isAlive() || !box.contains(a.position())) {
            return;
        }
        AABB around = a.getBoundingBox().inflate(2);
        a.hurt(c.level.damageSources().mobAttack(c.h), Float.MAX_VALUE);
        for (ItemEntity e : c.level.getEntitiesOfClass(ItemEntity.class, around, ItemEntity::isAlive)) {
            ItemStack s = e.getItem().copy();
            s.setCount(c.bonus(s.getCount()));
            c.store(s);
            e.discard();
        }
        c.tile.addXp(1);
    }

    static void breed(Ctx c, Animal a, Animal b) {
        if (!a.isAlive() || !b.isAlive() || !a.canFallInLove() || !b.canFallInLove()) {
            return;
        }
        ItemStack fa = c.tile.take(c.level, a::isFood, 1), fb = c.tile.take(c.level, b::isFood, 1);
        if (fa.isEmpty() || fb.isEmpty()) {
            c.store(fa);
            c.store(fb);
            return;
        }
        a.setInLove(null);
        b.setInLove(null);
    }

    static boolean isCrop(BlockState s) {
        return s.is(BlockTags.CROPS);
    }
}
