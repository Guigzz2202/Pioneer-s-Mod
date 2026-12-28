package fr.pioneers.client.dev;

import fr.pioneers.Pioneers;
import fr.pioneers.society.habitant.HabitantEntity;
import fr.pioneers.society.habitant.HabitantLook;
import fr.pioneers.society.habitant.HabitantTypes;
import fr.pioneers.society.village.hall.PlayerVillages;
import fr.pioneers.society.village.job.JobBlocks;
import fr.pioneers.society.village.job.JobKind;
import fr.pioneers.society.village.job.JobService;
import fr.pioneers.society.village.job.JobTile;
import fr.pioneers.society.village.parcel.Parcel;
import fr.pioneers.society.village.parcel.ParcelData;
import fr.pioneers.society.village.parcel.ParcelService;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;

/**
 * 1.1.0 (lot 10) : scenes de village pour la GALERIE DES ECRANS ({@link ScreenGallery}, ids {@code village:<ecran>}) : un village du
 * joueur avec une Ferme (coffre garni, houe, un Fermier, un journal), un Champ de 9 x 9 (cultures a tous les stades, eau) et une Maison a
 * deux lits ; puis l'ecran demande : {@code village:farm} (bloc metier), {@code village:field} (parcelle du Champ), {@code village:house}.
 * Outil de developpement : jamais appele en jeu normal.
 */
final class VillageGallery {

    @Nullable
    private static BlockPos farm;
    private static int field = -1, house = -1, groveId = -1;
    @Nullable
    private static BlockPos pen;
    @Nullable
    private static BlockPos carpenter, mine, site;

    private VillageGallery() {
    }

    static void setup(MinecraftServer server, ServerPlayer p, BlockPos pos) {
        ServerLevel level = p.serverLevel();
        PlayerVillages data = PlayerVillages.get(server);
        PlayerVillages.Village v = data.of(p.getUUID());
        if (v == null) {
            v = data.create(p.getUUID(), "Bourg-Galerie", level.dimension(), pos.above(20));
        }
        for (int cx = (pos.getX() >> 4) - 2; cx <= (pos.getX() >> 4) + 3; cx++) {
            for (int cz = (pos.getZ() >> 4) - 2; cz <= (pos.getZ() >> 4) + 3; cz++) {
                if (!v.chunks.contains(ChunkPos.asLong(cx, cz))) {
                    data.addChunk(v, ChunkPos.asLong(cx, cz));
                }
            }
        }
        ParcelData d = ParcelData.get(level);
        int base = pos.getY(), x = pos.getX(), z = pos.getZ();
        //batiment : la Ferme, son coffre, sa houe
        d.add(v.founder, x, base - 4, z, x + 5, base + 16, z + 5, base);
        level.setBlock(pos, JobBlocks.JOBS.get(JobKind.FARM).getBlock().defaultBlockState(), 3);
        ParcelData.register(level, pos, JobKind.FARM.id());
        BlockPos chest = pos.offset(5, 0, 5);
        level.setBlock(chest, Blocks.CHEST.defaultBlockState(), 3);
        if (level.getBlockEntity(chest) instanceof ChestBlockEntity c) {
            c.setItem(0, new ItemStack(Items.WHEAT_SEEDS, 24));
            c.setItem(1, new ItemStack(Items.WHEAT, 37));
            c.setItem(2, new ItemStack(Items.CARROT, 12));
            c.setItem(3, new ItemStack(Items.BONE_MEAL, 9));
        }
        JobTile tile = (JobTile) level.getBlockEntity(pos);
        tile.tool.setStackInSlot(0, new ItemStack(Items.IRON_HOE));
        tile.xp = 420;
        farm = pos.immutable();
        //Champ de 9 x 9 : terre labouree, eau au centre, ble a tous les stades, une rangee de carottes
        int fx = x + 8;
        Parcel f = d.add(v.founder, fx, base - 2, z, fx + 8, base + 8, z + 8, base);
        f.name = "Champ nord";
        for (int i = 0; i <= 8; i++) {
            for (int k = 0; k <= 8; k++) {
                BlockPos g = new BlockPos(fx + i, base - 1, z + k);
                if (i == 4 && k == 4) {
                    level.setBlock(g, Blocks.WATER.defaultBlockState(), 3);
                    continue;
                }
                level.setBlock(g, Blocks.FARMLAND.defaultBlockState(), 3);
                if (k == 8 && i > 5) {
                    continue;
                }
                CropBlock crop = (CropBlock) (k == 7 ? Blocks.CARROTS : Blocks.WHEAT);
                int age = k < 3 ? crop.getMaxAge() : Math.min(crop.getMaxAge(), (8 - k) + i % 2);
                level.setBlock(g.above(), crop.getStateForAge(age), 3);
            }
        }
        level.setBlock(new BlockPos(fx, base, z + 8), JobBlocks.ZONES.get("field").getBlock().defaultBlockState(), 3);
        ParcelData.register(level, new BlockPos(fx, base, z + 8), "zone:field");
        field = f.id;
        //Maison a deux lits
        int hx = x, hz = z + 8;
        Parcel h = d.add(v.founder, hx, base - 4, hz, hx + 5, base + 16, hz + 5, base);
        h.name = "Maison des Aubel";
        for (int i = 0; i < 2; i++) {
            BlockPos foot = new BlockPos(hx + 1 + i * 2, base, hz + 2);
            BlockState bed = Blocks.RED_BED.defaultBlockState().setValue(BedBlock.FACING, net.minecraft.core.Direction.SOUTH);
            level.setBlock(foot, bed.setValue(BedBlock.PART, BedPart.FOOT), 3);
            level.setBlock(foot.south(), bed.setValue(BedBlock.PART, BedPart.HEAD), 3);
        }
        h.beds = 2;
        house = h.id;
        //1.1.0 (lot 14) : de quoi montrer le confort : une lanterne, une chaise, un tapis, un coffre (ni toit ni table)
        level.setBlock(new BlockPos(hx + 5, base, hz + 1), Blocks.LANTERN.defaultBlockState(), 3);
        level.setBlock(new BlockPos(hx + 4, base, hz + 4), net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(
              new net.minecraft.resources.ResourceLocation("pioneers", "oak_chair")).defaultBlockState(), 3);
        level.setBlock(new BlockPos(hx + 2, base, hz + 5), Blocks.RED_CARPET.defaultBlockState(), 3);
        level.setBlock(new BlockPos(hx + 5, base, hz + 5), Blocks.CHEST.defaultBlockState(), 3);
        //un Fermier
        HabitantEntity hab = HabitantTypes.HABITANT.get().create(level);
        if (hab != null) {
            hab.moveTo(x + 3.5, base, z + 2.5, 0, 0);
            level.addFreshEntity(hab);
            tile.assign(hab);
        }
        tile.records.add(level, "level_up", Component.literal("3"));
        tile.records.produce(level, new ItemStack(Items.WHEAT, 31));
        //1.1.0 (lot 11) : de quoi remplir le plan : une Cabane du bucheron sans hache (son ouvrier attend), son Bosquet, deux sans-emploi
        int lx = x + 20;
        d.add(v.founder, lx, base - 4, z, lx + 5, base + 16, z + 5, base);
        BlockPos camp = new BlockPos(lx, base, z);
        level.setBlock(camp, JobBlocks.JOBS.get(JobKind.LUMBER_CAMP).getBlock().defaultBlockState(), 3);
        ParcelData.register(level, camp, JobKind.LUMBER_CAMP.id());
        level.setBlock(new BlockPos(lx + 5, base, z + 5), Blocks.BARREL.defaultBlockState(), 3);
        Parcel grove = d.add(v.founder, lx - 2, base - 4, z + 8, lx + 11, base + 40, z + 21, base);
        grove.name = "Bois de l'est";
        groveId = grove.id;
        level.setBlock(new BlockPos(lx - 2, base, z + 8), JobBlocks.ZONES.get("grove").getBlock().defaultBlockState(), 3);
        ParcelData.register(level, new BlockPos(lx - 2, base, z + 8), "zone:grove");
        for (int i = 0; i < 4; i++) {
            level.setBlock(new BlockPos(lx + 1 + i * 3, base, z + 12 + (i % 2) * 4), Blocks.OAK_SAPLING.defaultBlockState(), 3);
        }
        if (level.getBlockEntity(camp) instanceof JobTile lumber) {
            HabitantEntity w = HabitantTypes.HABITANT.get().create(level);
            if (w != null) {
                w.moveTo(lx + 2.5, base, z + 2.5, 0, 0);
                level.addFreshEntity(w);
                lumber.assign(w);
            }
        }
        //1.1.0 (lot 12) : un Enclos cloture (vaches, moutons, poules) avec son Eleveur
        int px = x - 14;
        Parcel pp = d.add(v.founder, px, base - 2, z, px + 10, base + 8, z + 10, base);
        pp.name = "Pré du bas";
        for (int i = -1; i <= 11; i++) {
            for (int k = -1; k <= 11; k++) {
                if (i == -1 || i == 11 || k == -1 || k == 11) {
                    level.setBlock(new BlockPos(px + i, base, z + k), Blocks.OAK_FENCE.defaultBlockState(), 3);
                }
            }
        }
        BlockPos penBlock = new BlockPos(px + 1, base, z + 1);
        level.setBlock(penBlock, JobBlocks.JOBS.get(JobKind.ANIMAL_PEN).getBlock().defaultBlockState(), 3);
        ParcelData.register(level, penBlock, JobKind.ANIMAL_PEN.id());
        BlockPos penChest = new BlockPos(px + 9, base, z + 9);
        level.setBlock(penChest, Blocks.CHEST.defaultBlockState(), 3);
        if (level.getBlockEntity(penChest) instanceof ChestBlockEntity c) {
            c.setItem(0, new ItemStack(Items.WHEAT, 32));
            c.setItem(1, new ItemStack(Items.SHEARS));
            c.setItem(2, new ItemStack(Items.BUCKET, 3));
        }
        pen = penBlock;
        net.minecraft.world.entity.EntityType<?>[] beasts = {net.minecraft.world.entity.EntityType.COW, net.minecraft.world.entity.EntityType.COW,
              net.minecraft.world.entity.EntityType.SHEEP, net.minecraft.world.entity.EntityType.SHEEP, net.minecraft.world.entity.EntityType.SHEEP,
              net.minecraft.world.entity.EntityType.CHICKEN, net.minecraft.world.entity.EntityType.CHICKEN};
        for (int i = 0; i < beasts.length; i++) {
            net.minecraft.world.entity.Entity e = beasts[i].create(level);
            if (e != null) {
                e.moveTo(px + 2.5 + (i % 4) * 2, base, z + 3.5 + (i / 4) * 3, i * 40F, 0);
                level.addFreshEntity(e);
            }
        }
        if (level.getBlockEntity(penBlock) instanceof JobTile penTile) {
            HabitantEntity w = HabitantTypes.HABITANT.get().create(level);
            if (w != null) {
                w.moveTo(px + 5.5, base, z + 5.5, 0, 0);
                level.addFreshEntity(w);
                penTile.assign(w);
            }
        }
        //1.1.0 (lot 13) : un Atelier du charpentier (dalles et cadres coches, commande de planches), des buches au tonneau du bucheron,
        //une Mine et son Puits (minerai vise : l'or)
        if (level.getBlockEntity(new BlockPos(lx + 5, base, z + 5)) instanceof net.minecraft.world.level.block.entity.BarrelBlockEntity barrel) {
            barrel.setItem(0, new ItemStack(Items.OAK_LOG, 20));
        }
        int cx = x + 30;
        d.add(v.founder, cx, base - 4, z, cx + 5, base + 16, z + 5, base);
        BlockPos shop = new BlockPos(cx, base, z);
        level.setBlock(shop, JobBlocks.JOBS.get(JobKind.CARPENTER_WORKSHOP).getBlock().defaultBlockState(), 3);
        ParcelData.register(level, shop, JobKind.CARPENTER_WORKSHOP.id());
        BlockPos shopChest = new BlockPos(cx + 5, base, z + 5);
        level.setBlock(shopChest, Blocks.CHEST.defaultBlockState(), 3);
        if (level.getBlockEntity(shopChest) instanceof ChestBlockEntity c) {
            c.setItem(0, new ItemStack(Items.OAK_PLANKS, 4));
            c.setItem(1, new ItemStack(Items.STICK, 2));
            c.setItem(2, new ItemStack(Items.OAK_SLAB, 10));
        }
        if (level.getBlockEntity(shop) instanceof JobTile cs) {
            cs.tool.setStackInSlot(1, new ItemStack(net.minecraft.core.registries.BuiltInRegistries.ITEM.get(
                  new net.minecraft.resources.ResourceLocation("pioneers", "iron_saw"))));
            int[] slab = cs.product("pioneers:vanilla/oak_slab");
            slab[0] = 1;
            slab[1] = 16;
            int[] frame = cs.product("pioneers:vanilla/item_frame");
            frame[0] = 1;
            frame[1] = 4;
            cs.make.put("pioneers:bronze/bench/planks_oak", 3);
            cs.xp = 180;
            carpenter = shop;
        }
        //(a l'est du Bosquet, qui s'etend jusqu'a x + 31)
        int mx = x + 34, mz = z + 10;
        d.add(v.founder, mx, base - 4, mz, mx + 9, base + 16, mz + 9, base);
        BlockPos post = new BlockPos(mx, base, mz);
        level.setBlock(post, JobBlocks.JOBS.get(JobKind.MINE).getBlock().defaultBlockState(), 3);
        ParcelData.register(level, post, JobKind.MINE.id());
        level.setBlock(new BlockPos(mx + 9, base, mz + 9), Blocks.CHEST.defaultBlockState(), 3);
        fr.pioneers.society.village.parcel.ParcelType u = fr.pioneers.society.village.parcel.ParcelType.UNTYPED;
        d.add(v.founder, mx + 2, base - u.down, mz + 2, mx + 6, base + u.up, mz + 6, base);
        level.setBlock(new BlockPos(mx + 2, base, mz + 2), JobBlocks.ZONES.get("shaft").getBlock().defaultBlockState(), 3);
        ParcelData.register(level, new BlockPos(mx + 2, base, mz + 2), "zone:shaft");
        if (level.getBlockEntity(post) instanceof JobTile mt) {
            mt.tool.setStackInSlot(0, new ItemStack(Items.IRON_PICKAXE));
            mt.depth = -24;
            mt.settings.putString("ore", "minecraft:raw_gold");
            mine = post;
        }
        for (int i = 0; i < 2; i++) {
            HabitantEntity idle = HabitantTypes.HABITANT.get().create(level);
            if (idle != null) {
                idle.moveTo(x + 10.5 + i * 2, base, z - 4.5, 0, 0);
                level.addFreshEntity(idle);
            }
        }
        //1.1.0 (lot 16) : le Chantier (a l'ouest de la Ferme) et sa Maison de la Bibliotheque, deux couches deja posees
        int sx = x - 24;
        d.add(v.founder, sx, base - 4, z, sx + 4, base + 16, z + 4, base);
        BlockPos sitePos = new BlockPos(sx, base, z);
        level.setBlock(sitePos, JobBlocks.JOBS.get(JobKind.CONSTRUCTION_SITE).getBlock().defaultBlockState(), 3);
        ParcelData.register(level, sitePos, JobKind.CONSTRUCTION_SITE.id());
        BlockPos siteChest = new BlockPos(sx + 4, base, z + 4);
        level.setBlock(siteChest, Blocks.CHEST.defaultBlockState(), 3);
        if (level.getBlockEntity(siteChest) instanceof ChestBlockEntity c) {
            c.setItem(0, new ItemStack(Items.BIRCH_PLANKS, 48));
            c.setItem(1, new ItemStack(Items.SPRUCE_STAIRS, 30));
            c.setItem(2, new ItemStack(Items.GLASS_PANE, 4));
            c.setItem(3, new ItemStack(Items.OAK_LOG, 6));
        }
        if (level.getBlockEntity(sitePos) instanceof JobTile st) {
            st.tool.setStackInSlot(0, new ItemStack(Items.IRON_PICKAXE));
            st.xp = 260;
            fr.pioneers.logistics.robotics.client.Blueprint b = blueprint(level, "village_house");
            if (b != null) {
                BlockPos origin = new BlockPos(x - 15, base - 1, z + 1);
                java.util.Map<BlockPos, BlockState> abs = placed(b, origin);
                int n = 0;
                for (java.util.Map.Entry<BlockPos, BlockState> e : abs.entrySet()) {
                    if (e.getKey().getY() <= origin.getY() + 1 && !e.getValue().isAir()) {
                        level.setBlock(e.getKey(), e.getValue(), 2 | 16);
                        n++;
                    }
                }
                fr.pioneers.logistics.robotics.works.WorksPlan plan = new fr.pioneers.logistics.robotics.works.WorksPlan();
                plan.ops.add(fr.pioneers.logistics.robotics.works.WorksPlan.Op.place(fr.pioneers.logistics.robotics.works.WorksPlan.Kind.PASTE, abs));
                fr.pioneers.society.village.job.BuildSite bs = fr.pioneers.society.village.job.SiteData.get(level).start(level, sitePos, plan,
                      Component.translatable("plan.pioneers.village_house").getString());
                bs.placed = n;
            }
            HabitantEntity builder = HabitantTypes.HABITANT.get().create(level);
            if (builder != null) {
                builder.moveTo(sx + 6.5, base, z + 6.5, 0, 0);
                level.addFreshEntity(builder);
                st.assign(builder);
            }
            site = sitePos;
        }
        p.teleportTo(level, x + 3.5, base, z - 3.5, 0F, 30F);
        Pioneers.LOGGER.info("GALERIE : village pret (ferme {}, champ {}, maison {})", farm, field, house);
    }

    /** 1.1.0 (lot 16) : plan du village fourni avec le mod ({@code assets/pioneers/plans}), lu comme la Bibliotheque. */
    @Nullable
    static fr.pioneers.logistics.robotics.client.Blueprint blueprint(ServerLevel level, String id) {
        try {
            var res = net.minecraft.client.Minecraft.getInstance().getResourceManager().getResource(Pioneers.rl("plans/" + id + ".nbt"));
            if (res.isEmpty()) {
                Pioneers.LOGGER.info("GALERIE plan {} INTROUVABLE", id);
                return null;
            }
            try (java.io.InputStream in = res.get().open()) {
                return fr.pioneers.logistics.robotics.client.Blueprint.load(id, net.minecraft.nbt.NbtIo.readCompressed(in),
                      level.holderLookup(net.minecraft.core.registries.Registries.BLOCK));
            }
        } catch (java.io.IOException e) {
            Pioneers.LOGGER.info("GALERIE plan {} ILLISIBLE : {}", id, e.toString());
            return null;
        }
    }

    /** Cases du plan posees a partir de {@code origin} (coin bas). */
    static java.util.Map<BlockPos, BlockState> placed(fr.pioneers.logistics.robotics.client.Blueprint b, BlockPos origin) {
        java.util.Map<BlockPos, BlockState> out = new java.util.LinkedHashMap<>();
        b.blocks().forEach((rel, st) -> out.put(origin.offset(rel), st));
        return out;
    }

    /**
     * 1.1.0 (lot 16) : un plan du village bati d'un coup (apercu dans le monde, {@code plan:<id>}) ; le joueur vole et le regarde depuis le
     * sud-est, a bonne distance. Rend vrai si le plan a ete trouve.
     */
    static boolean plan(ServerPlayer p, BlockPos pos, String id) {
        ServerLevel level = p.serverLevel();
        fr.pioneers.logistics.robotics.client.Blueprint b = blueprint(level, id);
        if (b == null) {
            return false;
        }
        //au sol (le joueur vole apres le premier plan : sa hauteur ne dit plus ou est le sol)
        int ground = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, pos.getX(), pos.getZ());
        BlockPos origin = new BlockPos(pos.getX(), ground - 1, pos.getZ());
        placed(b, origin).forEach((at, st) -> level.setBlock(at, st, 2 | 16));
        double cx = origin.getX() + b.sx() / 2.0, cz = origin.getZ() + b.sz() / 2.0, cy = origin.getY() + b.sy() * 0.45;
        double reach = Math.max(b.sx(), Math.max(b.sz(), b.sy())) * 1.1 + 3;
        double ex = cx + reach * 0.62, ez = cz + reach * 0.78, ey = cy + reach * 0.55;
        float yaw = (float) Math.toDegrees(Math.atan2(-(cx - ex), cz - ez));
        float pitch = (float) Math.toDegrees(Math.atan2(ey - cy, Math.hypot(cx - ex, cz - ez)));
        p.getAbilities().flying = true;
        p.onUpdateAbilities();
        p.teleportTo(level, ex, ey, ez, yaw, pitch);
        return true;
    }

    /** 1.1.0 (lot 17) : habitants du village sauvage de la galerie (crees une fois), le premier est le Representant. */
    private static final java.util.List<HabitantEntity> WILD = new java.util.ArrayList<>();
    private static BlockPos wildBell = BlockPos.ZERO;

    /**
     * 1.1.0 (lot 17) : la cloche d'un village sauvage a 96 blocs, posee a la mise en place : son point d'interet s'inscrit a une tache
     * suivante du serveur, avant que les habitants n'arrivent (sinon ils ne trouveraient pas leur village).
     */
    static void wildBell(ServerPlayer p) {
        if (!WILD.isEmpty() && WILD.get(0).isAlive()) {
            return;
        }
        ServerLevel level = p.serverLevel();
        BlockPos at = p.blockPosition().offset(96, 0, 0);
        level.getChunkAt(at);
        wildBell = level.getHeightmapPos(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, at);
        level.setBlock(wildBell, Blocks.BELL.defaultBlockState(), 3);
        //tronçons gardes charges : les habitants restent la d'une capture a l'autre (le joueur s'eloigne avec les scenes suivantes)
        for (int cx = -1; cx <= 1; cx++) {
            for (int cz = -1; cz <= 1; cz++) {
                level.setChunkForced((wildBell.getX() >> 4) + cx, (wildBell.getZ() >> 4) + cz, true);
            }
        }
    }

    /**
     * 1.1.0 (lot 17) : le village sauvage : six habitants immobiles autour de la cloche (un Bibliothecaire de 75 jours, le Representant ;
     * Fermier, Carrier, Pecheur, Forgeron d'armes, un desoeuvre), trois qui apprecient le joueur ; le joueur devant le Representant.
     */
    static HabitantEntity wild(ServerPlayer p) {
        ServerLevel level = p.serverLevel();
        if (WILD.isEmpty() || !WILD.get(0).isAlive()) {
            WILD.clear();
            BlockPos c = wildBell;
            long today = fr.pioneers.society.habitant.HabitantSchedule.day(level.getDayTime());
            net.minecraft.world.entity.npc.VillagerProfession[] profs = {net.minecraft.world.entity.npc.VillagerProfession.LIBRARIAN,
                  net.minecraft.world.entity.npc.VillagerProfession.FARMER, net.minecraft.world.entity.npc.VillagerProfession.MASON,
                  net.minecraft.world.entity.npc.VillagerProfession.FISHERMAN, net.minecraft.world.entity.npc.VillagerProfession.WEAPONSMITH,
                  net.minecraft.world.entity.npc.VillagerProfession.NONE};
            int[] ages = {75, 40, 30, 22, 12, 5}, affinity = {20, 65, 45, 10, 0, 0};
            for (int i = 0; i < profs.length; i++) {
                HabitantEntity e = HabitantTypes.HABITANT.get().create(level);
                double ang = i * Math.PI * 2 / profs.length;
                BlockPos q = level.getHeightmapPos(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                      c.offset((int) Math.round(Math.cos(ang) * 3), 0, (int) Math.round(Math.sin(ang) * 3)));
                e.moveTo(q.getX() + 0.5, q.getY(), q.getZ() + 0.5, (float) Math.toDegrees(ang) + 90, 0);
                e.setVillagerData(e.getVillagerData().setProfession(profs[i]).setLevel(2));
                e.data().bornDay = today - ages[i];
                e.setNoAi(true);
                level.addFreshEntity(e);
                fr.pioneers.society.village.Villagers.identify(level, e);
                WILD.add(e);
            }
            for (int i = 0; i < WILD.size(); i++) {
                if (affinity[i] != 0) {
                    fr.pioneers.society.village.Villagers.change(level, WILD.get(i), p, affinity[i], "gallery");
                }
            }
        }
        HabitantEntity rep = WILD.get(0);
        var wv = fr.pioneers.society.village.WildVillages.of(level, rep);
        //le vrai Representant (un habitant plus age de la scene voisine peut l'etre)
        HabitantEntity speaker = wv == null ? null : fr.pioneers.society.village.WildVillages.representative(level, wv);
        if (speaker != null) {
            rep = speaker;
        }
        Pioneers.LOGGER.info("GALERIE village sauvage {} : Representant {}", wv == null ? null : wv.center, rep);
        p.teleportTo(level, rep.getX(), rep.getY(), rep.getZ() - 2.5, 0F, 10F);
        return rep;
    }

    private static HabitantEntity smith;

    static void open(ServerPlayer p, String what) {
        ServerLevel level = p.serverLevel();
        switch (what) {
            case "farm" -> {
                if (farm != null) {
                    JobService.open(p, level, farm);
                }
            }
            case "field", "house" -> {
                Parcel q = ParcelData.get(level).get("field".equals(what) ? field : house);
                if (q != null) {
                    ParcelService.open(p, level, q);
                }
            }
            //1.1.0 (lot 12) : l'Enclos (reglages de l'elevage), l'ecran du Bosquet
            case "pen" -> {
                if (pen != null) {
                    JobService.open(p, level, pen);
                }
            }
            case "grove" -> {
                Parcel q = ParcelData.get(level).get(groveId);
                if (q != null) {
                    ParcelService.open(p, level, q);
                }
            }
            //1.1.0 (lot 13) : l'Atelier du charpentier (recettes et commandes ; onglet Stock : provenance des manques), la Mine (minerai vise)
            case "craft", "stock" -> {
                if (carpenter != null) {
                    fr.pioneers.society.village.client.JobScreen.openTab = "stock".equals(what) ? "stock" : null;
                    JobService.open(p, level, carpenter);
                }
            }
            //1.1.0 (lot 20) : les cases Outil d'un forgeron (marteau pose, lime manquante), le choix de l'outil, la fiche de son ouvrier
            case "tools", "pick", "card" -> {
                BlockPos forge = carpenter.offset(0, 0, -8);
                if (!(level.getBlockEntity(forge) instanceof JobTile)) {
                    ParcelData.get(level).add(PlayerVillages.get(level.getServer()).at(level, carpenter).founder, forge.getX(), forge.getY() - 4, forge.getZ(),
                          forge.getX() + 5, forge.getY() + 16, forge.getZ() + 5, forge.getY());
                    level.setBlock(forge, JobBlocks.JOBS.get(JobKind.FORGE_WORKSHOP).getBlock().defaultBlockState(), 3);
                    ParcelData.register(level, forge, JobKind.FORGE_WORKSHOP.id());
                    level.setBlock(forge.offset(5, 0, 5), Blocks.CHEST.defaultBlockState(), 3);
                    JobTile t = (JobTile) level.getBlockEntity(forge);
                    t.tool.setStackInSlot(0, fr.pioneers.society.village.job.JobTools.FAMILIES.get(0).icon());
                    int n = 0;
                    for (var r : fr.pioneers.society.village.job.CraftActivity.recipes(level, JobKind.FORGE_WORKSHOP)) {
                        if (r.tools().size() > 1 && n++ < 3) {
                            t.product(r.getId().toString())[0] = 1;
                        }
                    }
                    HabitantEntity w = HabitantTypes.HABITANT.get().create(level);
                    w.moveTo(forge.getX() + 2.5, forge.getY(), forge.getZ() + 2.5, 0, 0);
                    level.addFreshEntity(w);
                    t.assign(w);
                    smith = w;
                    int s = 9;
                    for (String id : new String[]{"copper_file", "bronze_file", "steel_file"}) {
                        var it = net.minecraft.core.registries.BuiltInRegistries.ITEM.get(Pioneers.rl(id));
                        if (it != Items.AIR) {
                            p.getInventory().setItem(s++, new ItemStack(it));
                        }
                    }
                }
                if ("card".equals(what)) {
                    fr.pioneers.society.village.Villagers.refresh(level, p, smith);
                } else {
                    fr.pioneers.society.village.client.JobScreen.openPick = "pick".equals(what) ? 3 : -1;
                    JobService.open(p, level, forge);
                }
            }
            case "mine" -> {
                if (mine != null) {
                    JobService.open(p, level, mine);
                }
            }
            //1.1.0 (lot 16) : le Chantier (plan, avancement, devis)
            case "site" -> {
                if (site != null) {
                    JobService.open(p, level, site);
                }
            }
            //1.1.0 (lot 11) : l'ecran de l'hotel de ville (tableau de bord)
            case "people" -> {
                //1.1.0 (lot 19) : les huit tenues des sans-emploi, de face (vue du monde)
                p.getInventory().clearContent();
                BlockPos c = p.blockPosition().offset(-30, 0, 40);
                p.getAbilities().flying = false;
                p.onUpdateAbilities();
                for (int i = 0; i < 10; i++) {
                    HabitantEntity v = fr.pioneers.society.habitant.HabitantTypes.HABITANT.get().create(level);
                    java.util.UUID id = java.util.UUID.randomUUID();
                    while (i < 8 && (HabitantLook.of(id, false).female() != i >= 4 || HabitantLook.of(id, false).outfit() != i % 4)) {
                        id = java.util.UUID.randomUUID();
                    }
                    v.setUUID(id);
                    int row = i >= 8 ? 1 : 0;
                    v.moveTo(c.getX() + 0.5 + (row == 1 ? i - 6 : i % 8) * 1.25 - 4.4, c.getY(), c.getZ() + row * 1.6, 180, 0);
                    v.setYHeadRot(180);
                    v.setYBodyRot(180);
                    if (row == 1) {
                        v.setAge(-24000);
                    }
                    v.setNoAi(true);
                    level.addFreshEntity(v);
                }
                p.teleportTo(level, c.getX() + 0.5, c.getY(), c.getZ() - 4.2, 0F, 6F);
            }
            case "chunks" -> {
                //1.1.0 (lot 18) : la carte des chunks
                fr.pioneers.society.village.client.HallScreen.openTab = "chunks";
                fr.pioneers.society.village.hall.HallService.open(level, p, p.getUUID());
            }
            case "stray" -> {
                //1.1.0 (lot 18) : le coffre de la Ferme est juste hors de sa parcelle
                if (farm != null) {
                    level.removeBlock(farm.offset(5, 0, 5), false);
                    level.setBlock(farm.offset(-3, 0, 2), Blocks.CHEST.defaultBlockState(), 3);
                    JobService.open(p, level, farm);
                }
            }
            case "cord" -> {
                //1.1.0 (lot 18) : le Cordeau en main, un trace en cours au bord du village (vue du monde)
                ItemStack cord = new ItemStack(fr.pioneers.society.village.hall.HallBlocks.SURVEYOR_CORD.get());
                BlockPos a = p.blockPosition().offset(-5, -1, -14);
                cord.getOrCreateTag().put("corner", net.minecraft.nbt.NbtUtils.writeBlockPos(a));
                p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, cord);
                p.getAbilities().flying = true;
                p.onUpdateAbilities();
                p.teleportTo(level, a.getX() - 4.5, a.getY() + 9, a.getZ() - 7.5, -52F, 24F);
            }
            case "hall" -> fr.pioneers.society.village.hall.HallService.open(level, p, p.getUUID());
            //1.1.0 (lot 17) : un village sauvage : la fiche de son Representant, sa vue (onglet Recrutement)
            case "rep" -> fr.pioneers.society.village.Villagers.refresh(level, p, wild(p));
            case "wild" -> {
                HabitantEntity rep = wild(p);
                net.minecraft.nbt.CompoundTag t = new net.minecraft.nbt.CompoundTag();
                t.putInt("rep", rep.getId());
                fr.pioneers.society.village.Villages.boardRequest(p, t, null);
            }
            default -> Pioneers.LOGGER.info("GALERIE village:{} INCONNU", what);
        }
    }
}
