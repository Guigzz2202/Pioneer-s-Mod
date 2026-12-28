package fr.pioneers.gametest;

import fr.pioneers.society.habitant.HabitantEntity;
import fr.pioneers.society.habitant.HabitantRole;
import fr.pioneers.society.habitant.HabitantTypes;
import fr.pioneers.society.village.hall.PlayerVillages;
import fr.pioneers.society.village.job.JobBlocks;
import fr.pioneers.society.village.job.JobKind;
import fr.pioneers.society.village.job.JobLevels;
import fr.pioneers.society.village.job.JobTile;
import fr.pioneers.society.village.parcel.Parcel;
import fr.pioneers.society.village.parcel.ParcelData;
import fr.pioneers.society.village.parcel.ParcelType;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/**
 * 1.1.0 (lot 3, refonte des villageois) : niveaux des blocs metier, et un habitant de chaque metier primaire qui travaille vraiment : le
 * Bucheron abat un arbre et replante, le Fermier recolte et replante, le Carrier extrait, le Pecheur peche ; un stockage plein arrete
 * l'activite. Chaque test fixe l'heure (travail a 8 h) et nettoie son village et ses parcelles.
 */
@GameTestHolder("pioneers")
@PrefixGameTestTemplate(false)
public final class PatchP110MetiersTests {

    private PatchP110MetiersTests() {
    }

    /** 1.1.0 (lot 17) : graine de ble du mod (celle que le Fermier seme sans reglage, comme le joueur). */
    static net.minecraft.world.item.Item seeds() {
        return fr.pioneers.society.village.job.FarmActivity.defaultSeed();
    }

    /** Un petit monde de test : village (chunks du gabarit), parcelle de batiment avec son bloc metier et un coffre, habitant affecte. */
    static final class Hamlet {
        final GameTestHelper h;
        final ServerLevel level;
        final PlayerVillages.Village village;
        final List<Parcel> parcels = new ArrayList<>();
        JobTile tile;
        HabitantEntity worker;
        BlockPos chest;

        Hamlet(GameTestHelper h, int size) {
            this.h = h;
            this.level = h.getLevel();
            level.setDayTime(2000L);
            PlayerVillages data = PlayerVillages.get(level.getServer());
            BlockPos origin = h.absolutePos(BlockPos.ZERO);
            //1.1.0 (lot 12) : restes d'un test qui a echoue au meme endroit (parcelles, betes, habitants) : retires d'abord
            BlockPos far = h.absolutePos(new BlockPos(size - 1, 0, size - 1));
            net.minecraft.world.phys.AABB area = new net.minecraft.world.phys.AABB(Math.min(origin.getX(), far.getX()) - 2, origin.getY() - 8,
                  Math.min(origin.getZ(), far.getZ()) - 2, Math.max(origin.getX(), far.getX()) + 3, origin.getY() + 48, Math.max(origin.getZ(), far.getZ()) + 3);
            ParcelData pd = ParcelData.get(level);
            for (Parcel old : new ArrayList<>(pd.all())) {
                if (old.box().intersects(area)) {
                    pd.remove(old);
                }
            }
            for (net.minecraft.world.entity.Entity e : level.getEntitiesOfClass(net.minecraft.world.entity.Entity.class, area,
                  e -> e instanceof net.minecraft.world.entity.animal.Animal || e instanceof HabitantEntity
                       || e instanceof net.minecraft.world.entity.item.ItemEntity)) {
                e.discard();
            }
            //1.1.0 (lot 14) : un village de test reste d'un test qui a echoue ici (ses chunks fausseraient la fondation suivante)
            for (PlayerVillages.Village old : new ArrayList<>(data.all())) {
                if ("Gt".equals(old.founderName) && old.dim == level.dimension()) {
                    boolean here = false;
                    for (int cx = (int) Math.floor(area.minX) >> 4; cx <= (int) Math.floor(area.maxX) >> 4 && !here; cx++) {
                        for (int cz = (int) Math.floor(area.minZ) >> 4; cz <= (int) Math.floor(area.maxZ) >> 4 && !here; cz++) {
                            here = old.chunks.contains(ChunkPos.asLong(cx, cz));
                        }
                    }
                    if (here) {
                        data.remove(old);
                    }
                }
            }
            village = data.create(UUID.randomUUID(), "Gt", level.dimension(), origin.above(40));
            BlockPos a = h.absolutePos(BlockPos.ZERO), b = h.absolutePos(new BlockPos(size - 1, 0, size - 1));
            for (int x = Math.min(a.getX(), b.getX()) >> 4; x <= Math.max(a.getX(), b.getX()) >> 4; x++) {
                for (int z = Math.min(a.getZ(), b.getZ()) >> 4; z <= Math.max(a.getZ(), b.getZ()) >> 4; z++) {
                    if (!village.chunks.contains(ChunkPos.asLong(x, z))) {
                        data.addChunk(village, ChunkPos.asLong(x, z));
                    }
                }
            }
        }

        /** Parcelle aux coins relatifs (x0, z0)..(x1, z1), sol a la hauteur relative 1 (base 2). */
        Parcel parcel(int x0, int z0, int x1, int z1, ParcelType type) {
            BlockPos a = h.absolutePos(new BlockPos(x0, 2, z0)), b = h.absolutePos(new BlockPos(x1, 2, z1));
            int base = a.getY();
            Parcel p = ParcelData.get(level).add(village.founder, Math.min(a.getX(), b.getX()), base - type.down, Math.min(a.getZ(), b.getZ()),
                  Math.max(a.getX(), b.getX()), base + type.up, Math.max(a.getZ(), b.getZ()), base);
            parcels.add(p);
            return p;
        }

        void job(JobKind k, int x0, int z0, int x1, int z1, ItemStack tool) {
            parcel(x0, z0, x1, z1, ParcelType.BUILDING);
            BlockPos jp = new BlockPos(x0, 2, z0);
            h.setBlock(jp, JobBlocks.JOBS.get(k).getBlock().defaultBlockState());
            ParcelData.register(level, h.absolutePos(jp), k.id());
            chest = new BlockPos(x1, 2, z1);
            h.setBlock(chest, Blocks.CHEST.defaultBlockState());
            tile = (JobTile) level.getBlockEntity(h.absolutePos(jp));
            //lot 20 : un artisan a une case par sorte d'outil
            tile.tool.setStackInSlot(Math.max(0, fr.pioneers.society.village.job.JobTools.slotFor(level, tile, tool)), tool);
        }

        void zone(String zone, int x, int z) {
            BlockPos p = new BlockPos(x, 2, z);
            h.setBlock(p, JobBlocks.ZONES.get(zone).getBlock().defaultBlockState());
            ParcelData.register(level, h.absolutePos(p), "zone:" + zone);
        }

        void spawn(int x, int z) {
            worker = HabitantTypes.HABITANT.get().create(level);
            BlockPos at = Gt.standing(level, h.absolutePos(new BlockPos(x, 2, z)));
            worker.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0, 0);
            level.addFreshEntity(worker);
            Gt.check(tile.assign(worker), "affectation");
        }

        ChestBlockEntity chestTile() {
            return (ChestBlockEntity) level.getBlockEntity(h.absolutePos(chest));
        }

        int count(Predicate<ItemStack> m) {
            ChestBlockEntity c = chestTile();
            int n = 0;
            for (int i = 0; i < c.getContainerSize(); i++) {
                if (m.test(c.getItem(i))) {
                    n += c.getItem(i).getCount();
                }
            }
            return n;
        }

        String why() {
            return "metier " + tile.status + ", habitant " + worker.data().state + " " + worker.data().jobStatus + " a " + worker.blockPosition()
                   + ", parcelles " + parcels.size() + " rattache " + parcels.get(parcels.size() - 1).attached + " type "
                   + parcels.get(parcels.size() - 1).type();
        }

        void clean() {
            if (worker != null) {
                worker.discard();
            }
            ParcelData d = ParcelData.get(level);
            for (Parcel p : parcels) {
                d.remove(p);
            }
            PlayerVillages.get(level.getServer()).remove(village);
        }
    }

    @GameTest(template = Gt.SMALL, batch = "pioneers_p110_niveaux_metier", timeoutTicks = 20)
    public static void p110_niveaux_metier(GameTestHelper h) {
        Gt.begin(h);
        Gt.equal(1, JobLevels.level(0), "niveau 1 a 0");
        Gt.equal(2, JobLevels.level(100), "niveau 2 a 100");
        Gt.equal(10, JobLevels.level(99999), "niveau 10 au plus");
        Gt.equal(1, JobLevels.workers(4), "un habitant avant le niveau 5");
        Gt.equal(2, JobLevels.workers(5), "deux au niveau 5");
        Gt.equal(3, JobLevels.workers(10), "trois au niveau 10");
        Gt.equal(54, JobLevels.ticks(120, 10), "geste de 6 s en 2,7 s au niveau 10");
        Gt.check(JobLevels.ticks(120, 10) < JobLevels.ticks(120, 1), "plus rapide au niveau 10");
        Gt.equal(0, JobLevels.yieldBonus(5), "pas de rendement avant le niveau 6");
        Gt.equal(20, JobLevels.yieldBonus(9), "rendement +20 au niveau 9");
        Gt.equal(HabitantRole.LUMBERJACK, JobKind.LUMBER_CAMP.role, "la cabane fait un bucheron");
        h.succeed();
    }

    @GameTest(template = Gt.BORDER, batch = "pioneers_p110_bucheron", timeoutTicks = 900)
    public static void p110_bucheron(GameTestHelper h) {
        Gt.begin(h);
        Hamlet m = new Hamlet(h, Gt.BORDER_SIZE);
        m.job(JobKind.LUMBER_CAMP, 1, 1, 4, 4, new ItemStack(Items.STONE_AXE));
        m.parcel(7, 1, 14, 8, ParcelType.UNTYPED);
        m.zone("grove", 7, 1);
        Gt.equal(ParcelType.GROVE, m.parcels.get(1).type(), "parcelle de bosquet");
        Gt.equal(m.parcels.get(0).id, m.parcels.get(1).attached, "bosquet rattache a la cabane");
        //un arbre : terre, tronc de 5, feuillage naturel
        h.setBlock(new BlockPos(10, 1, 5), Blocks.DIRT);
        for (int y = 2; y <= 6; y++) {
            h.setBlock(new BlockPos(10, y, 5), Blocks.OAK_LOG);
        }
        for (BlockPos q : BlockPos.betweenClosed(new BlockPos(9, 6, 4), new BlockPos(11, 7, 6))) {
            if (!(q.getX() == 10 && q.getZ() == 5 && q.getY() == 6)) {
                h.setBlock(q, Blocks.OAK_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT, false));
            }
        }
        m.chestTile().setItem(0, new ItemStack(Items.OAK_SAPLING, 2));
        m.spawn(5, 5);
        h.succeedWhen(() -> {
            Gt.check(m.count(s -> s.is(ItemTags.LOGS)) >= 5, "5 buches au coffre");
            h.assertBlockPresent(Blocks.OAK_SAPLING, new BlockPos(10, 2, 5));
            Gt.check(m.tile.xp >= 5, "experience gagnee");
            m.clean();
        });
    }

    @GameTest(template = Gt.BORDER, batch = "pioneers_p110_fermier", timeoutTicks = 600)
    public static void p110_fermier(GameTestHelper h) {
        Gt.begin(h);
        Hamlet m = new Hamlet(h, Gt.BORDER_SIZE);
        m.job(JobKind.FARM, 1, 1, 4, 4, new ItemStack(Items.STONE_HOE));
        m.parcel(7, 1, 11, 5, ParcelType.UNTYPED);
        m.zone("field", 7, 1);
        h.setBlock(new BlockPos(9, 1, 3), Blocks.WATER);
        h.setBlock(new BlockPos(10, 1, 3), Blocks.FARMLAND);
        h.setBlock(new BlockPos(10, 2, 3), ((CropBlock) Blocks.WHEAT).getStateForAge(7));
        m.spawn(5, 5);
        m.chestTile().setItem(0, new ItemStack(seeds(), 4));
        h.succeedWhen(() -> {
            Gt.check(m.count(s -> s.is(Items.WHEAT)) >= 1, "ble au coffre (" + m.why() + ")");
            //1.1.0 (lot 17) : replante avec la graine de ble du mod (celle du joueur)
            net.minecraft.world.level.block.state.BlockState st = h.getBlockState(new BlockPos(10, 2, 3));
            Gt.check(st.getBlock() instanceof CropBlock crop && !crop.isMaxAge(st), "ble replante (" + st + ")");
            m.clean();
        });
    }

    @GameTest(template = Gt.BORDER, batch = "pioneers_p110_carrier", timeoutTicks = 600)
    public static void p110_carrier(GameTestHelper h) {
        Gt.begin(h);
        Hamlet m = new Hamlet(h, Gt.BORDER_SIZE);
        m.job(JobKind.QUARRY_HUT, 1, 1, 4, 4, new ItemStack(Items.STONE_PICKAXE));
        m.parcel(7, 1, 12, 6, ParcelType.UNTYPED);
        m.zone("quarry", 7, 1);
        for (BlockPos q : BlockPos.betweenClosed(new BlockPos(8, 2, 2), new BlockPos(11, 2, 5))) {
            h.setBlock(q, Blocks.STONE);
        }
        m.spawn(5, 5);
        h.succeedWhen(() -> {
            Gt.check(m.count(s -> s.is(Items.COBBLESTONE)) >= 2, "pierre au coffre (" + m.why() + ")");
            m.clean();
        });
    }

    @GameTest(template = Gt.BORDER, batch = "pioneers_p110_pecheur", timeoutTicks = 900)
    public static void p110_pecheur(GameTestHelper h) {
        Gt.begin(h);
        Hamlet m = new Hamlet(h, Gt.BORDER_SIZE);
        m.job(JobKind.FISHING_HUT, 1, 1, 4, 4, new ItemStack(Items.FISHING_ROD));
        m.parcel(7, 1, 12, 6, ParcelType.UNTYPED);
        m.zone("fishery", 7, 1);
        for (BlockPos q : BlockPos.betweenClosed(new BlockPos(9, 1, 3), new BlockPos(11, 1, 5))) {
            h.setBlock(q, Blocks.WATER);
        }
        m.spawn(5, 5);
        h.succeedWhen(() -> {
            int n = 0;
            ChestBlockEntity c = m.chestTile();
            for (int i = 0; i < c.getContainerSize(); i++) {
                n += c.getItem(i).getCount();
            }
            Gt.check(n >= 1, "une prise au coffre (" + m.why() + ")");
            m.clean();
        });
    }

    @GameTest(template = Gt.BORDER, batch = "pioneers_p110_stockage_plein", timeoutTicks = 200)
    public static void p110_stockage_plein(GameTestHelper h) {
        Gt.begin(h);
        Hamlet m = new Hamlet(h, Gt.BORDER_SIZE);
        m.job(JobKind.QUARRY_HUT, 1, 1, 4, 4, new ItemStack(Items.STONE_PICKAXE));
        m.parcel(7, 1, 12, 6, ParcelType.UNTYPED);
        m.zone("quarry", 7, 1);
        h.setBlock(new BlockPos(9, 2, 3), Blocks.STONE);
        ChestBlockEntity c = m.chestTile();
        for (int i = 0; i < c.getContainerSize(); i++) {
            c.setItem(i, new ItemStack(Items.DIRT, 64));
        }
        m.spawn(5, 5);
        h.runAfterDelay(120, () -> {
            try {
                h.assertBlockPresent(Blocks.STONE, new BlockPos(9, 2, 3));
                Gt.equal("storage_full", m.tile.status, "etat Stockage plein");
            } finally {
                m.clean();
            }
            h.succeed();
        });
    }

    /** 1.1.0 (lot 4) : le Mineur descend par l'echelle, creuse et boise trois couches de son puits, puis exploite le fond. */
    @GameTest(template = Gt.BORDER, batch = "pioneers_p110_mineur", timeoutTicks = 3000)
    public static void p110_mineur(GameTestHelper h) {
        Gt.begin(h);
        Hamlet m = new Hamlet(h, Gt.BORDER_SIZE);
        m.job(JobKind.MINE, 1, 1, 12, 12, new ItemStack(Items.IRON_PICKAXE));
        m.parcel(4, 4, 8, 8, ParcelType.UNTYPED);
        m.zone("shaft", 4, 4);
        Parcel shaft = m.parcels.get(1);
        Gt.equal(ParcelType.SHAFT, shaft.type(), "parcelle de puits");
        Gt.equal(m.parcels.get(0).id, shaft.attached, "puits rattache a la mine");
        Gt.equal(null, fr.pioneers.society.village.parcel.ParcelLogic.fault(m.level, shaft), "puits dans la mine");
        m.tile.depth = shaft.base - 4;
        ChestBlockEntity c = m.chestTile();
        c.setItem(0, new ItemStack(Items.LADDER, 8));
        c.setItem(1, new ItemStack(Items.OAK_FENCE, 8));
        c.setItem(2, new ItemStack(Items.LANTERN, 2));
        c.setItem(3, new ItemStack(Items.COBBLESTONE, 32));
        m.spawn(10, 3);
        int y0 = shaft.base - 1;
        h.succeedWhen(() -> {
            Gt.check(m.tile.cursor >= 3, "trois couches creusees (" + m.tile.cursor + " ; " + m.why() + ")");
            BlockPos ladder = new BlockPos(shaft.x0 + 2, y0 - 1, shaft.z0 + 1);
            Gt.check(m.level.getBlockState(ladder).is(Blocks.LADDER), "echelle posee");
            Gt.check(m.level.getBlockState(new BlockPos(shaft.x0 + 1, y0, shaft.z0 + 1)).is(net.minecraft.tags.BlockTags.WOODEN_FENCES), "etai pose");
            Gt.check(m.level.getBlockState(new BlockPos(shaft.x0 + 3, y0, shaft.z0 + 1)).is(Blocks.LANTERN), "lanterne posee");
            Gt.check(m.tile.xp >= 20, "experience du creusement et de l'exploitation");
            Gt.check(!m.worker.isNoGravity() || m.worker.climbing, "jamais pendu sans raison");
            m.clean();
        });
    }

    /**
     * 1.1.0 (lot 5) : le Coursier ramasse les produits d'un bloc metier (buches de la cabane du bucheron, pas sa hache de rechange) et les
     * depose dans l'interface d'entree de l'entrepot ; les demandes du village (hache de rechange) deviennent une regle « garder N » de
     * l'interface de sortie ; le colis postal rend son contenu.
     */
    @GameTest(template = Gt.LARGE, batch = "pioneers_p110_coursier", timeoutTicks = 1200)
    public static void p110_coursier(GameTestHelper h) {
        Gt.begin(h);
        Hamlet m = new Hamlet(h, Gt.LARGE_SIZE);
        m.job(JobKind.LUMBER_CAMP, 1, 1, 6, 6, new ItemStack(Items.STONE_AXE));
        JobTile lumber = m.tile;
        BlockPos lumberChest = m.chest;
        m.chestTile().setItem(0, new ItemStack(Items.OAK_LOG, 40));
        //entrepot : bloc metier, interfaces d'entree et de sortie du mod dans sa parcelle
        m.job(JobKind.VILLAGE_WAREHOUSE, 12, 1, 18, 7, ItemStack.EMPTY);
        h.setBlock(new BlockPos(14, 2, 3), fr.pioneers.logistics.warehouse.PiWarehouse.INLET.getBlock().defaultBlockState());
        h.setBlock(new BlockPos(16, 2, 3), fr.pioneers.logistics.warehouse.PiWarehouse.OUTLET.getBlock().defaultBlockState());
        m.spawn(10, 8);
        fr.pioneers.logistics.warehouse.CounterTile inlet = (fr.pioneers.logistics.warehouse.CounterTile) m.level.getBlockEntity(h.absolutePos(new BlockPos(14, 2, 3)));
        fr.pioneers.logistics.warehouse.CounterTile outlet = (fr.pioneers.logistics.warehouse.CounterTile) m.level.getBlockEntity(h.absolutePos(new BlockPos(16, 2, 3)));
        Gt.equal(1L, (long) fr.pioneers.society.village.job.VillageWarehouse.deficits(m.level, lumber).getOrDefault(JobKind.LUMBER_CAMP.spareTool(), 0), "hache de rechange demandee");
        ItemStack pack = fr.pioneers.society.village.job.PackageItem.make(List.of(new ItemStack(Items.BREAD, 3)), m.village.founder);
        Gt.check(pack.hasTag() && pack.getTag().getList("contents", 10).size() == 1, "colis : son contenu");
        h.succeedWhen(() -> {
            int logs = 0;
            for (fr.pioneers.core.inventory.ItemSlot sl : inlet.outputs()) {
                if (sl.getStack().is(Items.OAK_LOG)) {
                    logs += sl.getStack().getCount();
                }
            }
            Gt.check(logs >= 32, "buches deposees a l'entree (" + logs + " ; " + m.why() + ")");
            boolean axe = false;
            for (fr.pioneers.logistics.warehouse.CounterUnit.Keep k : outlet.counter().keeps()) {
                axe |= k.proto.is(JobKind.LUMBER_CAMP.spareTool());
            }
            Gt.check(axe, "regle garder N de la hache a la sortie");
            m.clean();
        });
    }

    /** 1.1.0 (lot 6) : le Charpentier fabrique une recette cochee de l'etabli du charpentier, avec les entrees et l'outil du stockage. */
    @GameTest(template = Gt.BORDER, batch = "pioneers_p110_charpentier", timeoutTicks = 600)
    public static void p110_charpentier(GameTestHelper h) {
        Gt.begin(h);
        Hamlet m = new Hamlet(h, Gt.BORDER_SIZE);
        m.job(JobKind.CARPENTER_WORKSHOP, 1, 1, 8, 8, ItemStack.EMPTY);
        List<fr.pioneers.tech.bronze.bench.BenchRecipe> rs = fr.pioneers.society.village.job.CraftActivity.recipes(m.level, JobKind.CARPENTER_WORKSHOP);
        Gt.check(rs.size() > 50, "recettes de l'etabli du charpentier");
        //une recette simple (2 sortes d'entrees au plus, chacune donnee par son premier objet)
        fr.pioneers.tech.bronze.bench.BenchRecipe pick = null;
        for (fr.pioneers.tech.bronze.bench.BenchRecipe r : rs) {
            if (r.ingredients().size() <= 2 && r.ingredients().stream().allMatch(c -> c.ingredient().getItems().length > 0) && r.result().getMaxStackSize() > 1) {
                pick = r;
                break;
            }
        }
        Gt.check(pick != null, "une recette simple");
        final fr.pioneers.tech.bronze.bench.BenchRecipe r = pick;
        ChestBlockEntity c = m.chestTile();
        int slot = 0;
        for (fr.pioneers.tech.bronze.bench.BenchRecipe.Counted in : r.ingredients()) {
            c.setItem(slot++, in.ingredient().getItems()[0].copyWithCount(Math.min(64, in.count() * 2)));
        }
        if (!r.tools().isEmpty() && r.tools().get(0).getItems().length > 0) {
            for (net.minecraft.world.item.crafting.Ingredient i : r.tools()) {
                ItemStack tool = i.getItems()[0].copy();
                m.tile.tool.setStackInSlot(fr.pioneers.society.village.job.JobTools.slotFor(m.level, m.tile, tool), tool);
            }
        }
        m.tile.product(r.getId().toString())[0] = 1;
        m.spawn(5, 5);
        h.succeedWhen(() -> {
            Gt.check(m.count(s -> ItemStack.isSameItemSameTags(s, r.result())) >= r.result().getCount(), "produit au coffre (" + r.getId() + " ; " + m.why() + ")");
            Gt.check(m.tile.xp >= 2, "experience de fabrication");
            m.clean();
        });
    }

    /** 1.1.0 (lot 6) : un habitant prend son repas a la Cuisine du village (besoin Nourriture plein). */
    @GameTest(template = Gt.BORDER, batch = "pioneers_p110_repas", timeoutTicks = 100)
    public static void p110_repas(GameTestHelper h) {
        Gt.begin(h);
        Hamlet m = new Hamlet(h, Gt.BORDER_SIZE);
        m.job(JobKind.VILLAGE_KITCHEN, 1, 1, 6, 6, ItemStack.EMPTY);
        m.chestTile().setItem(0, new ItemStack(Items.BREAD, 4));
        //1.1.0 (lot 14) : 14 h : le repas de rattrapage (celui de midi se prend assis, p110_repas_assis)
        m.level.setDayTime(8000L);
        HabitantEntity e = HabitantTypes.HABITANT.get().create(m.level);
        BlockPos at = Gt.standing(m.level, h.absolutePos(new BlockPos(10, 2, 10)));
        e.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0, 0);
        m.level.addFreshEntity(e);
        m.worker = e;
        h.succeedWhen(() -> {
            Gt.check(e.data().village != null, "habitant du village");
            Gt.check(e.data().ateDay >= 0, "repas pris");
            Gt.check(m.count(s -> s.is(Items.BREAD)) == 3, "un pain mange");
            m.clean();
        });
    }

    /** 1.1.0 (lot 7) : sans foyer allume contre elle, la Forge du village ne fabrique rien (etat « Pas d'energie »). */
    @GameTest(template = Gt.BORDER, batch = "pioneers_p110_forge_sans_feu", timeoutTicks = 200)
    public static void p110_forge_sans_feu(GameTestHelper h) {
        Gt.begin(h);
        Hamlet m = new Hamlet(h, Gt.BORDER_SIZE);
        m.job(JobKind.FORGE_WORKSHOP, 1, 1, 8, 8, ItemStack.EMPTY);
        List<fr.pioneers.tech.bronze.bench.BenchRecipe> rs = fr.pioneers.society.village.job.CraftActivity.recipes(m.level, JobKind.FORGE_WORKSHOP);
        Gt.check(!rs.isEmpty(), "recettes du metallier");
        m.tile.product(rs.get(0).getId().toString())[0] = 1;
        Gt.check(!fr.pioneers.society.village.job.JobEnergy.has(m.level, m.tile.getBlockPos(), fr.pioneers.society.village.job.JobEnergy.HEAT), "pas de chaleur");
        Gt.check(fr.pioneers.society.village.job.CraftActivity.recipes(m.level, JobKind.MILL).size() > 0, "recettes du moulin (au mortier)");
        m.spawn(5, 5);
        h.runAfterDelay(120, () -> {
            try {
                Gt.equal("no_energy_heat", m.tile.status, "etat Pas d'energie");
            } finally {
                m.clean();
            }
            h.succeed();
        });
    }

    /** 1.1.0 (lot 7) : le Garde attaque un monstre a portee de son poste et le tue avec l'arme de la case Outil. */
    @GameTest(template = Gt.BORDER, batch = "pioneers_p110_garde", timeoutTicks = 600)
    public static void p110_garde(GameTestHelper h) {
        Gt.begin(h);
        Hamlet m = new Hamlet(h, Gt.BORDER_SIZE);
        m.job(JobKind.GUARD_POST, 1, 1, 8, 8, new ItemStack(Items.IRON_SWORD));
        net.minecraft.world.entity.monster.Husk husk = net.minecraft.world.entity.EntityType.HUSK.create(m.level);
        BlockPos at = Gt.standing(m.level, h.absolutePos(new BlockPos(14, 2, 14)));
        husk.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0, 0);
        husk.setNoAi(true);
        husk.setPersistenceRequired();
        m.level.addFreshEntity(husk);
        m.spawn(4, 4);
        h.succeedWhen(() -> {
            Gt.check(!husk.isAlive(), "monstre tue (" + m.why() + ")");
            Gt.check(m.tile.xp >= 2, "le garde l'a tue");
            Gt.check(m.worker.isAlive(), "le garde vit");
            m.clean();
        });
    }

    /** 1.1.0 (lot 8) : recrutement d'un habitant sauvage (confiance 3) et voyageur accueilli a l'hotel de ville. */
    @GameTest(template = Gt.BORDER, batch = "pioneers_p110_recrue_voyageur", timeoutTicks = 60)
    public static void p110_recrue_voyageur(GameTestHelper h) {
        Gt.Scope s = Gt.begin(h);
        ServerLevel level = s.level;
        ServerPlayer founder = s.player("gtvlife", "Fondateur", new BlockPos(1, 2, 1));
        BlockPos hall = h.absolutePos(new BlockPos(10, 2, 10));
        h.setBlock(new BlockPos(10, 2, 10), fr.pioneers.society.village.hall.HallBlocks.TOWN_HALL.getBlock().defaultBlockState());
        Gt.check(fr.pioneers.society.village.hall.HallService.place(level, hall, founder), "village fonde");
        PlayerVillages data = PlayerVillages.get(s.server);
        PlayerVillages.Village v = data.of(founder.getUUID());
        HabitantEntity wild = HabitantTypes.HABITANT.get().create(level);
        BlockPos far = Gt.standing(level, h.absolutePos(new BlockPos(2, 2, 18)));
        wild.moveTo(far.getX() + 0.5, far.getY(), far.getZ() + 0.5, 0, 0);
        level.addFreshEntity(wild);
        try {
            Gt.check(!fr.pioneers.society.village.hall.VillageLife.eligible(level, founder, wild, 2), "confiance 2 : refuse");
            Gt.check(fr.pioneers.society.village.hall.VillageLife.eligible(level, founder, wild, 3), "confiance 3 : accepte");
            int before = v.journal.size();
            fr.pioneers.society.village.hall.VillageLife.arrive(level, data, v, 5);
            Gt.check(v.journal.size() == before + 1, "voyageur inscrit au journal");
            Gt.equal(5L, v.lastTraveler, "jour du voyageur");
            List<HabitantEntity> arrived = level.getEntitiesOfClass(HabitantEntity.class, new net.minecraft.world.phys.AABB(hall).inflate(4),
                  e -> v.founder.equals(e.data().village));
            Gt.check(!arrived.isEmpty(), "le voyageur est a l'hotel de ville");
            arrived.forEach(HabitantEntity::discard);
        } finally {
            wild.discard();
            data.remove(v);
        }
        s.done();
    }
}
