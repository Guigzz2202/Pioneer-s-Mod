package fr.pioneers.society.village.job;

import fr.pioneers.society.village.parcel.Parcel;
import fr.pioneers.society.village.parcel.ParcelType;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.BoneMealItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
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
 * 1.1.0 (lot 3) : la Ferme, ses Champs et ses Enclos. Champ (lot 10) : seme la culture choisie dans l'ecran du Champ (rangees
 * alternees possibles, jachere), recolte les cultures mures tant que leur stock est sous « garder N » (le Champ garde le reste sur pied),
 * resseme, met la poudre d'os du stockage si le Champ le demande, laboure la terre arrosee (houe en case Outil). Enclos :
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

    /** 1.1.0 (lot 10) : culture d'un Champ sans reglage (le joueur la change dans l'ecran du Champ). */
    public static final String DEFAULT_CROP = "minecraft:wheat_seeds";
    /** Recolte d'une graine : le premier produit qui n'est pas la graine (ble pour les graines de ble), calcule une fois. */
    private static final Map<Item, Item> PRODUCE = new HashMap<>();

    /** Une graine que le Fermier sait semer : un objet qui pose une culture (vanilla ou du mod, graines a genes comprises). */
    public static boolean isSeed(Item it) {
        return it instanceof BlockItem bi && bi.getBlock() instanceof CropBlock;
    }

    /** Graine du Champ pour la rangee {@code row} (motif « rangees alternees » : une rangee sur deux prend la seconde culture). */
    public static Item seedOf(Parcel field, int row) {
        String id = field.settings.contains("crop") ? field.settings.getString("crop") : DEFAULT_CROP;
        if ("rows".equals(field.settings.getString("pattern")) && field.settings.contains("crop2") && (row & 1) == 1) {
            id = field.settings.getString("crop2");
        }
        Item it = BuiltInRegistries.ITEM.get(ResourceLocation.tryParse(id));
        return isSeed(it) ? it : Items.WHEAT_SEEDS;
    }

    public static String cropId(Item seed) {
        return "crop:" + BuiltInRegistries.ITEM.getKey(seed);
    }

    /** Ce que donne la recolte d'une graine (le premier objet qui n'est pas la graine). */
    public static Item produceOf(ServerLevel level, Item seed) {
        return PRODUCE.computeIfAbsent(seed, s -> {
            if (!(s instanceof BlockItem bi) || !(bi.getBlock() instanceof CropBlock crop)) {
                return s;
            }
            try {
                for (ItemStack d : Block.getDrops(crop.getStateForAge(crop.getMaxAge()), level, BlockPos.ZERO, null)) {
                    if (!d.isEmpty() && d.getItem() != s) {
                        return d.getItem();
                    }
                }
            } catch (RuntimeException ignored) {
                //table de butin qui veut un bloc-entite : la graine compte pour elle-meme
            }
            return s;
        });
    }

    /** Cultures des Champs de la Ferme (sans les Champs en jachere), dans l'ordre des parcelles. */
    public static List<Item> crops(ServerLevel level, JobTile t) {
        List<Item> out = new ArrayList<>();
        Parcel b = t.building(level);
        if (b == null) {
            return out;
        }
        for (Parcel p : t.works(level, b)) {
            if (p.type() != ParcelType.FIELD || p.settings.getBoolean("fallow")) {
                continue;
            }
            for (int row = 0; row < 2; row++) {
                Item seed = seedOf(p, row);
                if (!out.contains(seed)) {
                    out.add(seed);
                }
            }
        }
        return out;
    }

    /** Premiere graine d'un Champ qui manque au stockage (bulle de l'habitant), ou null. */
    @Nullable
    public static Item missingSeed(ServerLevel level, JobTile t) {
        for (Item seed : crops(level, t)) {
            if (t.count(level, s -> s.is(seed)) == 0) {
                return seed;
            }
        }
        return null;
    }

    @Nullable
    private static Task field(Ctx c, List<Parcel> fields) {
        int total = 0;
        for (Parcel p : fields) {
            total += p.width() * p.depth();
        }
        boolean hoe = c.tile.hasTool();
        Map<Item, Boolean> harvest = new HashMap<>(), seeds = new HashMap<>();
        boolean bonemeal = false, wantsSeed = false;
        BlockPos grow = null;
        for (int i = 0; i < SCAN && total > 0; i++) {
            BlockPos col = LumberActivity.column(fields, Math.floorMod(c.tile.cursor++, total));
            Parcel p = LumberActivity.owner(fields, col);
            boolean fallow = p.settings.getBoolean("fallow");
            Item want = seedOf(p, col.getZ() - p.z0);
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
                        Item mine = crop.getCloneItemStack(c.level, at, s).getItem();
                        //une autre culture que celle du Champ part toujours (le Champ change de culture)
                        if (mine != want || harvest.computeIfAbsent(want, w -> allowed(c, w))) {
                            Item replant = fallow ? null : want;
                            return new Task(at, JobLevels.ticks(HARVEST, c.level()), x -> harvest(x, replant));
                        }
                    } else if (grow == null && p.settings.getBoolean("fertilize")) {
                        grow = at;
                    }
                    break;
                }
                if (s.getBlock() instanceof FarmBlock && c.level.getBlockState(at.above()).isAir() && !fallow) {
                    if (seeds.computeIfAbsent(want, w -> c.tile.count(c.level, x -> x.is(w)) > 0)) {
                        return new Task(at.above(), JobLevels.ticks(SOW, c.level()), x -> plant(x, x.target, want));
                    }
                    wantsSeed = true;
                    break;
                }
                if (hoe && !fallow && (s.is(Blocks.DIRT) || s.is(Blocks.GRASS_BLOCK)) && c.level.getBlockState(at.above()).isAir() && wet(c.level, at)) {
                    return new Task(at, JobLevels.ticks(TILL, c.level()), FarmActivity::till);
                }
                break;
            }
        }
        if (grow != null && c.tile.count(c.level, s -> s.is(Items.BONE_MEAL)) > 0) {
            return new Task(grow, JobLevels.ticks(SOW, c.level()), FarmActivity::fertilize);
        }
        if (wantsSeed) {
            c.status = "no_seed";
        } else if (!hoe) {
            c.status = "no_tool";
        } else {
            c.status = "nothing";
        }
        return null;
    }

    /** La culture est-elle a recolter : cochee, et son stock sous son « garder N » (0 = sans limite). */
    private static boolean allowed(Ctx c, Item seed) {
        String id = cropId(seed);
        if (!c.tile.on(id)) {
            return false;
        }
        int keep = c.tile.keep(id);
        if (keep <= 0) {
            return true;
        }
        Item prod = produceOf(c.level, seed);
        return c.tile.count(c.level, s -> s.is(prod)) < keep;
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

    /** Recolte (drops du bloc-entite compris : cultures a genes du mod), puis resemis de la culture du Champ ({@code replant}). */
    static void harvest(Ctx c, @Nullable Item replant) {
        BlockState s = c.level.getBlockState(c.target);
        if (!(s.getBlock() instanceof CropBlock crop) || !crop.isMaxAge(s)) {
            return;
        }
        for (ItemStack d : Block.getDrops(s, c.level, c.target, c.level.getBlockEntity(c.target), c.h, ItemStack.EMPTY)) {
            d.setCount(c.bonus(d.getCount()));
            c.produce(d);
        }
        c.level.setBlock(c.target, Blocks.AIR.defaultBlockState(), 3);
        c.level.levelEvent(2001, c.target, Block.getId(s));
        c.tile.addXp(1);
        if (replant != null) {
            plant(c, c.target, replant);
        }
    }

    /**
     * Seme une graine du stockage sur la terre labouree, comme un joueur (l'objet pose sa culture : les graines a genes gardent leurs
     * genes). Faux si rien n'a ete seme (la graine revient au stockage).
     */
    static boolean plant(Ctx c, BlockPos at, Item seed) {
        if (!c.level.getBlockState(at).isAir() || !(c.level.getBlockState(at.below()).getBlock() instanceof FarmBlock)) {
            return false;
        }
        ItemStack s = c.tile.take(c.level, x -> x.is(seed), 1);
        if (!(s.getItem() instanceof BlockItem bi)) {
            c.store(s);
            return false;
        }
        net.minecraftforge.common.util.FakePlayer fp = fr.pioneers.logistics.robotics.RoboticsWorld.fakePlayer(c.level);
        fp.setItemInHand(InteractionHand.MAIN_HAND, s);
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(at.below()).add(0, 0.5, 0), Direction.UP, at.below(), false);
        boolean ok = bi.place(new BlockPlaceContext(new UseOnContext(fp, InteractionHand.MAIN_HAND, hit))).consumesAction();
        ItemStack left = fp.getMainHandItem();
        fp.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        c.store(left);
        if (ok) {
            c.level.playSound(null, at, SoundEvents.CROP_PLANTED, SoundSource.BLOCKS, 1, 1);
        }
        return ok;
    }

    /** Poudre d'os du stockage sur une culture qui pousse (Champ avec « engrais »). */
    static void fertilize(Ctx c) {
        BlockState s = c.level.getBlockState(c.target);
        if (!(s.getBlock() instanceof CropBlock crop) || crop.isMaxAge(s)) {
            return;
        }
        ItemStack bm = c.tile.take(c.level, x -> x.is(Items.BONE_MEAL), 1);
        if (bm.isEmpty()) {
            return;
        }
        if (BoneMealItem.applyBonemeal(bm, c.level, c.target, fr.pioneers.logistics.robotics.RoboticsWorld.fakePlayer(c.level))) {
            c.level.levelEvent(1505, c.target, 0);
        }
        c.store(bm);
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
                c.produce(e.getItem().copy());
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
            c.produce(s);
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
