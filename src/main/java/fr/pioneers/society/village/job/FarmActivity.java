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
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.AttachedStemBlock;
import net.minecraft.world.level.block.ComposterBlock;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.FarmBlock;
import net.minecraft.world.level.block.StemBlock;
import net.minecraft.world.level.block.StemGrownBlock;
import net.minecraft.world.level.block.SweetBerryBushBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 1.1.0 (lot 3) : la Ferme et ses Champs. Champ (lot 10) : seme la culture choisie dans l'ecran du Champ (rangees alternees possibles,
 * jachere), recolte les cultures mures tant que leur stock est sous « garder N » (le Champ garde le reste sur pied), resseme, met la
 * poudre d'os du stockage si le Champ le demande, laboure la terre arrosee (houe en case Outil). Lot 12 : les Enclos ont leur bloc
 * (PenActivity).
 */
public final class FarmActivity implements Activity {

    static final FarmActivity INSTANCE = new FarmActivity();
    static final int SCAN = 64, HARVEST = 30, SOW = 20, TILL = 30, ANIMAL = 60;

    private FarmActivity() {
    }

    @Override
    public @Nullable Task next(Ctx c) {
        List<Parcel> fields = new ArrayList<>();
        for (Parcel p : c.works) {
            if (p.type() == ParcelType.FIELD) {
                fields.add(p);
            }
        }
        if (fields.isEmpty()) {
            c.status = "no_work_parcel";
            return null;
        }
        if (!c.tile.canStore(c.level, new ItemStack(Items.WHEAT, 8))) {
            c.status = "storage_full";
            return null;
        }
        return field(c, fields);
    }

    // ------------------------------------------------------------------ champs

    /**
     * 1.1.0 (lot 10) : culture d'un Champ sans reglage (le joueur la change dans l'ecran du Champ). Lot 17 : se lit comme la graine du mod
     * qui la remplace ({@link #seedOf}).
     */
    public static final String DEFAULT_CROP = "minecraft:wheat_seeds";

    /**
     * 1.1.0 (lot 17) : la graine du mod qui remplace une graine vanilla (le joueur n'a jamais que celle-ci : une graine vanilla est
     * convertie des qu'elle entre dans un inventaire), sinon la graine elle-meme.
     */
    public static Item mod(Item seed) {
        Item r = fr.pioneers.core.vanilla.VanillaReplacements.replacementOf(seed);
        return r != null && isSeed(r) ? r : seed;
    }

    /** 1.1.0 (lot 17) : graine d'un Champ sans reglage : le ble (du mod). */
    public static Item defaultSeed() {
        return mod(Items.WHEAT_SEEDS);
    }
    /** Recolte d'une graine : le premier produit qui n'est pas la graine (ble pour les graines de ble), calcule une fois. */
    private static final Map<Item, Item> PRODUCE = new HashMap<>();

    /**
     * 1.1.0 (lot 12) : ce que pose une graine du Champ : culture (vanilla ou du mod, graines a genes comprises), tige (melon, citrouille :
     * une rangee sur deux reste libre pour les fruits), canne a sucre (sur terre ou sable au bord de l'eau), bambou, baies sucrees.
     */
    public enum Plant {
        CROP, STEM, CANE, BAMBOO, BERRY;

        /** Se plante sur la terre labouree (sinon sur la terre nue, le Fermier ne laboure pas). */
        public boolean tilled() {
            return this == CROP || this == STEM;
        }
    }

    @Nullable
    public static Plant plantOf(Item it) {
        if (!(it instanceof BlockItem bi)) {
            return null;
        }
        Block b = bi.getBlock();
        if (b instanceof CropBlock) {
            return Plant.CROP;
        }
        if (b instanceof StemBlock) {
            return Plant.STEM;
        }
        if (b == Blocks.SUGAR_CANE) {
            return Plant.CANE;
        }
        if (b == Blocks.BAMBOO_SAPLING || b == Blocks.BAMBOO) {
            return Plant.BAMBOO;
        }
        if (b instanceof SweetBerryBushBlock) {
            return Plant.BERRY;
        }
        return null;
    }

    /** Une graine que le Fermier sait semer ({@link Plant}). */
    public static boolean isSeed(Item it) {
        return plantOf(it) != null;
    }

    /** Graine du Champ pour la rangee {@code row} (motif « rangees alternees » : une rangee sur deux prend la seconde culture). */
    public static Item seedOf(Parcel field, int row) {
        String id = field.settings.contains("crop") ? field.settings.getString("crop") : DEFAULT_CROP;
        if ("rows".equals(field.settings.getString("pattern")) && field.settings.contains("crop2") && (row & 1) == 1) {
            id = field.settings.getString("crop2");
        }
        Item it = mod(BuiltInRegistries.ITEM.get(ResourceLocation.tryParse(id)));
        return isSeed(it) ? it : defaultSeed();
    }

    public static String cropId(Item seed) {
        return "crop:" + BuiltInRegistries.ITEM.getKey(seed);
    }

    /** Ce que donne la recolte d'une graine (le premier objet qui n'est pas la graine). */
    public static Item produceOf(ServerLevel level, Item seed) {
        return PRODUCE.computeIfAbsent(seed, s -> {
            Plant plant = plantOf(s);
            if (plant == Plant.STEM && s instanceof BlockItem si && si.getBlock() instanceof StemBlock stem) {
                //1.1.0 (lot 12) : le fruit de la tige (tranche de pasteque, citrouille)
                for (ItemStack d : Block.getDrops(stem.getFruit().defaultBlockState(), level, BlockPos.ZERO, null)) {
                    if (!d.isEmpty()) {
                        return d.getItem();
                    }
                }
                return stem.getFruit().asItem();
            }
            if (plant != Plant.CROP || !(s instanceof BlockItem bi) || !(bi.getBlock() instanceof CropBlock crop)) {
                return s;
            }
            //1.1.0 (lot 17) : culture du mod (sans table de butin : sa recolte vient de sa fiche, ble pour le ble)
            if (crop instanceof fr.pioneers.farm.crop.FarmCropBlock fc) {
                Item p = BuiltInRegistries.ITEM.get(ResourceLocation.tryParse(fc.def().produce()));
                if (p != Items.AIR) {
                    return p;
                }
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
        boolean wantsSeed = false, dry = false;
        BlockPos grow = null;
        for (int i = 0; i < SCAN && total > 0; i++) {
            BlockPos col = LumberActivity.column(fields, Math.floorMod(c.tile.cursor++, total));
            Parcel p = LumberActivity.owner(fields, col);
            boolean fallow = p.settings.getBoolean("fallow");
            int row = col.getZ() - p.z0;
            Item want = seedOf(p, row);
            Plant plant = plantOf(want);
            for (int y = Math.min(p.y1 - 1, p.base + 3); y >= Math.max(p.y0, p.base - 2); y--) {
                BlockPos at = new BlockPos(col.getX(), y, col.getZ());
                BlockState s = c.level.getBlockState(at);
                if (s.isAir()) {
                    continue;
                }
                if (c.tile.skipped(at, c.now())) {
                    break;
                }
                Block b = s.getBlock();
                if (b instanceof CropBlock crop) {
                    if (crop.isMaxAge(s)) {
                        //1.1.0 (lot 17) : une culture vanilla compte comme celle du mod qui la remplace (ble vanilla = ble du Champ)
                        Item mine = mod(crop.getCloneItemStack(c.level, at, s).getItem());
                        //une autre culture que celle du Champ part toujours (le Champ change de culture)
                        if (mine != want || harvest.computeIfAbsent(want, w -> allowed(c, w))) {
                            Item replant = fallow || mine != want && plant != Plant.CROP ? null : want;
                            return new Task(at, JobLevels.ticks(HARVEST, c.level()), x -> harvest(x, replant));
                        }
                    } else if (grow == null && p.settings.getBoolean("fertilize")) {
                        grow = at;
                    }
                    break;
                }
                //1.1.0 (lot 12) : fruits des tiges, canne a sucre, bambou, baies
                if (b instanceof StemGrownBlock) {
                    if (harvest.computeIfAbsent(want, w -> allowed(c, w)) || plant != Plant.STEM) {
                        return new Task(at, JobLevels.ticks(HARVEST, c.level()), FarmActivity::pick);
                    }
                    break;
                }
                if (b instanceof StemBlock || b instanceof AttachedStemBlock) {
                    if (grow == null && p.settings.getBoolean("fertilize") && b instanceof StemBlock) {
                        grow = at;
                    }
                    break;
                }
                if (b == Blocks.SUGAR_CANE || b == Blocks.BAMBOO) {
                    BlockPos bottom = at;
                    while (c.level.getBlockState(bottom.below()).is(b)) {
                        bottom = bottom.below();
                    }
                    int height = at.getY() - bottom.getY() + 1;
                    if (height >= (b == Blocks.BAMBOO ? 3 : 2) && harvest.computeIfAbsent(want, w -> allowed(c, w))) {
                        BlockPos base = bottom;
                        return new Task(base, JobLevels.ticks(HARVEST, c.level()), x -> cut(x, base));
                    }
                    break;
                }
                if (b == Blocks.BAMBOO_SAPLING) {
                    break;
                }
                if (b instanceof SweetBerryBushBlock) {
                    int age = s.getValue(SweetBerryBushBlock.AGE);
                    if (age >= 2 && harvest.computeIfAbsent(want, w -> allowed(c, w))) {
                        return new Task(at, JobLevels.ticks(HARVEST, c.level()), FarmActivity::berries);
                    } else if (age < 2 && grow == null && p.settings.getBoolean("fertilize")) {
                        grow = at;
                    }
                    break;
                }
                if (fallow || plant == null) {
                    break;
                }
                boolean free = c.level.getBlockState(at.above()).isAir();
                //tiges : une rangee sur deux reste libre (le fruit pousse a cote)
                boolean sow = plant != Plant.STEM || (row & 1) == 0;
                if (b instanceof FarmBlock && free) {
                    if (!plant.tilled()) {
                        //le Champ est passe a une plante de terre nue : la terre labouree redevient de la terre
                        return new Task(at, JobLevels.ticks(TILL, c.level()), FarmActivity::untill);
                    }
                    if (sow && seeds.computeIfAbsent(want, w -> c.tile.count(c.level, x -> x.is(w)) > 0)) {
                        return new Task(at.above(), JobLevels.ticks(SOW, c.level()), x -> plant(x, x.target, want));
                    }
                    wantsSeed |= sow;
                    break;
                }
                if ((s.is(BlockTags.DIRT) || s.is(BlockTags.SAND) && plant == Plant.CANE) && free) {
                    if (plant.tilled()) {
                        if (s.is(Blocks.DIRT) || s.is(Blocks.GRASS_BLOCK)) {
                            if (wet(c.level, at)) {
                                if (hoe) {
                                    return new Task(at, JobLevels.ticks(TILL, c.level()), FarmActivity::till);
                                }
                            } else if (!p.settings.getBoolean("dry")) {
                                //terre seche : un seau d'eau du stockage sur la grille de 9 (reglage « ne pas arroser » : rien)
                                BlockPos spot = waterSpot(c.level, p, at);
                                if (spot != null && c.tile.count(c.level, x -> x.is(Items.WATER_BUCKET)) > 0) {
                                    return new Task(spot, JobLevels.ticks(TILL, c.level()), FarmActivity::irrigate);
                                }
                                dry = true;
                            }
                        }
                    } else if (Block.byItem(want).defaultBlockState().canSurvive(c.level, at.above())) {
                        if (seeds.computeIfAbsent(want, w -> c.tile.count(c.level, x -> x.is(w)) > 0)) {
                            return new Task(at.above(), JobLevels.ticks(SOW, c.level()), x -> plant(x, x.target, want));
                        }
                        wantsSeed = true;
                    }
                }
                break;
            }
        }
        if (grow != null && c.tile.count(c.level, s -> s.is(Items.BONE_MEAL)) > 0) {
            return new Task(grow, JobLevels.ticks(SOW, c.level()), FarmActivity::fertilize);
        }
        //1.1.0 (lot 12) : composteur du Champ ou de la Ferme : surplus composte, poudre d'os reprise
        Task compost = compost(c, fields);
        if (compost != null) {
            return compost;
        }
        if (wantsSeed) {
            c.status = "no_seed";
        } else if (dry) {
            c.status = "dry_field";
        } else if (!hoe) {
            c.status = "no_tool";
        } else {
            c.status = "nothing";
        }
        return null;
    }

    /**
     * Case d'eau d'un Champ pour la terre seche {@code at} : le point de la grille de 9 (une case d'eau arrose 4 cases autour) le plus proche,
     * dans le Champ, sur de la terre (ou deja de l'eau : null).
     */
    @Nullable
    static BlockPos waterSpot(ServerLevel level, Parcel p, BlockPos at) {
        int gx = p.x0 + 4 + Math.floorDiv(at.getX() - p.x0, 9) * 9, gz = p.z0 + 4 + Math.floorDiv(at.getZ() - p.z0, 9) * 9;
        gx = Math.min(gx, p.x1 - 1);
        gz = Math.min(gz, p.z1 - 1);
        BlockPos g = new BlockPos(gx, at.getY(), gz);
        BlockState s = level.getBlockState(g);
        if (level.getFluidState(g).is(FluidTags.WATER) || !(s.is(Blocks.DIRT) || s.is(Blocks.GRASS_BLOCK) || s.getBlock() instanceof FarmBlock)
            || !level.getBlockState(g.above()).isAir()) {
            return null;
        }
        return g;
    }

    /** Verse un seau d'eau du stockage dans la case (le seau vide revient au stockage). */
    static void irrigate(Ctx c) {
        BlockState s = c.level.getBlockState(c.target);
        if (!(s.is(Blocks.DIRT) || s.is(Blocks.GRASS_BLOCK) || s.getBlock() instanceof FarmBlock) || !c.level.getBlockState(c.target.above()).isAir()) {
            return;
        }
        ItemStack bucket = c.tile.take(c.level, x -> x.is(Items.WATER_BUCKET), 1);
        if (bucket.isEmpty()) {
            return;
        }
        c.level.setBlock(c.target, Blocks.WATER.defaultBlockState(), 3);
        c.level.playSound(null, c.target, SoundEvents.BUCKET_EMPTY, SoundSource.BLOCKS, 1, 1);
        c.store(new ItemStack(Items.BUCKET));
        c.tile.addXp(1);
    }

    static void untill(Ctx c) {
        if (c.level.getBlockState(c.target).getBlock() instanceof FarmBlock && c.level.getBlockState(c.target.above()).isAir()) {
            c.level.setBlock(c.target, Blocks.DIRT.defaultBlockState(), 3);
        }
    }

    /** Fruit d'une tige (pasteque, citrouille) : cueilli entier, la tige reste. */
    static void pick(Ctx c) {
        BlockState s = c.level.getBlockState(c.target);
        if (!(s.getBlock() instanceof StemGrownBlock)) {
            return;
        }
        for (ItemStack d : Block.getDrops(s, c.level, c.target, null, c.h, c.tile.tool.getStackInSlot(0))) {
            d.setCount(c.bonus(d.getCount()));
            c.produce(d);
        }
        c.level.setBlock(c.target, Blocks.AIR.defaultBlockState(), 3);
        c.level.levelEvent(2001, c.target, Block.getId(s));
        c.tile.addXp(1);
    }

    /** Canne a sucre, bambou : coupe tout au-dessus du pied (le pied repousse). */
    static void cut(Ctx c, BlockPos bottom) {
        BlockState base = c.level.getBlockState(bottom);
        if (!base.is(Blocks.SUGAR_CANE) && !base.is(Blocks.BAMBOO)) {
            return;
        }
        BlockPos at = bottom.above();
        int n = 0;
        while (c.level.getBlockState(at).is(base.getBlock()) && n < 24) {
            at = at.above();
            n++;
        }
        for (int i = n; i >= 1; i--) {
            BlockPos q = bottom.above(i);
            BlockState s = c.level.getBlockState(q);
            for (ItemStack d : Block.getDrops(s, c.level, q, null)) {
                c.produce(d);
            }
            c.level.setBlock(q, Blocks.AIR.defaultBlockState(), 2);
        }
        if (n > 0) {
            c.level.levelEvent(2001, bottom.above(), Block.getId(base));
            c.tile.addXp(1);
        }
    }

    /** Baies sucrees : cueillies comme un joueur (le buisson repart a l'age 1). */
    static void berries(Ctx c) {
        BlockState s = c.level.getBlockState(c.target);
        if (!(s.getBlock() instanceof SweetBerryBushBlock) || s.getValue(SweetBerryBushBlock.AGE) < 2) {
            return;
        }
        int age = s.getValue(SweetBerryBushBlock.AGE);
        int n = 1 + c.level.random.nextInt(2) + (age == 3 ? 1 : 0);
        c.produce(new ItemStack(Items.SWEET_BERRIES, c.bonus(n)));
        c.level.setBlock(c.target, s.setValue(SweetBerryBushBlock.AGE, 1), 2);
        c.level.playSound(null, c.target, SoundEvents.SWEET_BERRY_BUSH_PICK_BERRIES, SoundSource.BLOCKS, 1, 0.8F + c.level.random.nextFloat() * 0.4F);
        c.tile.addXp(1);
    }

    /** Surplus composte : au-dela de 64 objets compostables d'une sorte (jamais la poudre d'os), 8 par geste. */
    static final int COMPOST_KEEP = 64, COMPOST_BATCH = 8;

    /** Composteur d'un Champ (reglage « composter ») ou de la Ferme : poudre d'os prete a reprendre, ou surplus a mettre. */
    @Nullable
    private static Task compost(Ctx c, List<Parcel> fields) {
        boolean any = false;
        for (Parcel p : fields) {
            any |= p.settings.getBoolean("compost");
        }
        if (!any) {
            return null;
        }
        List<Parcel> where = new ArrayList<>();
        where.add(c.building);
        for (Parcel p : fields) {
            if (p.settings.getBoolean("compost")) {
                where.add(p);
            }
        }
        Item surplus = surplus(c);
        for (Parcel p : where) {
            for (BlockPos q : BlockPos.betweenClosed(p.x0, Math.max(p.y0, p.base - 1), p.z0, p.x1, Math.min(p.y1, p.base + 2), p.z1)) {
                BlockState s = c.level.getBlockState(q);
                if (!s.is(Blocks.COMPOSTER) || c.tile.skipped(q, c.now())) {
                    continue;
                }
                int lvl = s.getValue(ComposterBlock.LEVEL);
                if (lvl == ComposterBlock.READY || lvl < ComposterBlock.MAX_LEVEL && surplus != null) {
                    BlockPos at = q.immutable();
                    return new Task(at, JobLevels.ticks(SOW, c.level()), FarmActivity::composter);
                }
            }
        }
        return null;
    }

    /** Une sorte compostable en trop au stockage (plus de 64), ou null. */
    @Nullable
    static Item surplus(Ctx c) {
        Map<Item, Integer> n = new HashMap<>();
        for (net.minecraftforge.items.IItemHandler h : c.tile.handlers(c.level)) {
            for (int i = 0; i < h.getSlots(); i++) {
                ItemStack s = h.getStackInSlot(i);
                if (!s.isEmpty() && !s.is(Items.BONE_MEAL) && ComposterBlock.COMPOSTABLES.containsKey(s.getItem())) {
                    n.merge(s.getItem(), s.getCount(), Integer::sum);
                }
            }
        }
        for (Map.Entry<Item, Integer> e : n.entrySet()) {
            if (e.getValue() > COMPOST_KEEP) {
                return e.getKey();
            }
        }
        return null;
    }

    static void composter(Ctx c) {
        BlockState s = c.level.getBlockState(c.target);
        if (!s.is(Blocks.COMPOSTER)) {
            return;
        }
        if (s.getValue(ComposterBlock.LEVEL) == ComposterBlock.READY) {
            c.level.setBlock(c.target, s.setValue(ComposterBlock.LEVEL, 0), 3);
            c.level.playSound(null, c.target, SoundEvents.COMPOSTER_EMPTY, SoundSource.BLOCKS, 1, 1);
            c.produce(new ItemStack(Items.BONE_MEAL));
            c.tile.addXp(1);
            return;
        }
        Item surplus = surplus(c);
        if (surplus == null) {
            return;
        }
        ItemStack batch = c.tile.take(c.level, x -> x.is(surplus), COMPOST_BATCH);
        for (int i = 0; i < batch.getCount(); i++) {
            BlockState cur = c.level.getBlockState(c.target);
            if (!cur.is(Blocks.COMPOSTER) || cur.getValue(ComposterBlock.LEVEL) >= ComposterBlock.MAX_LEVEL) {
                c.store(batch.copyWithCount(batch.getCount() - i));
                return;
            }
            ComposterBlock.insertItem(c.h, cur, c.level, batch.copyWithCount(1), c.target);
        }
        c.tile.skip.put(c.target, c.now() + 200);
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
        if (!c.level.getBlockState(at).isAir()) {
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
        if (!(s.getBlock() instanceof net.minecraft.world.level.block.BonemealableBlock bb) || !bb.isValidBonemealTarget(c.level, c.target, s, false)) {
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

    static boolean isCrop(BlockState s) {
        return s.is(BlockTags.CROPS);
    }
}
