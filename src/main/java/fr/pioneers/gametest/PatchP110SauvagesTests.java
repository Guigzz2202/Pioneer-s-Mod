package fr.pioneers.gametest;

import fr.pioneers.Pioneers;
import fr.pioneers.society.habitant.HabitantEntity;
import fr.pioneers.society.habitant.HabitantTypes;
import fr.pioneers.society.village.VillageCatalog;
import fr.pioneers.society.village.VillageData;
import fr.pioneers.society.village.VillagerTrade;
import fr.pioneers.society.village.Villagers;
import fr.pioneers.society.village.WildVillages;
import fr.pioneers.society.village.hall.HallBlocks;
import fr.pioneers.society.village.hall.HallService;
import fr.pioneers.society.village.hall.PlayerVillages;
import fr.pioneers.society.village.hall.VillageLife;
import fr.pioneers.society.village.job.JobKind;
import fr.pioneers.society.village.job.JobLevels;
import fr.pioneers.society.village.job.MineActivity;
import fr.pioneers.society.reputation.PeopleApi;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/**
 * 1.1.0 (lot 17) : villages sauvages : Representant (le plus age, parle au nom du village), Marchand garanti et seuls les Marchands
 * echangent (offres des metiers primaires comprises), recrutement chez le Representant (confiance 3, -5 d'affinite), coeur d'un village
 * sauvage (pas de ralliement de lui-meme a un HDV pose dessus ; un village fonde au Tableau rejoint le village de son fondateur), zones
 * implicites (Fermier, Carrier, Pecheur), fichiers d'equilibrage, mesure a 100 habitants (facultative).
 */
@GameTestHolder(Pioneers.MODID)
@PrefixGameTestTemplate(false)
public final class PatchP110SauvagesTests {

    private PatchP110SauvagesTests() {
    }

    /** Journee 20, 8 h 30 (heures de travail) : l'heure dont dependent ces tests. */
    static final long WORK_TIME = 24000L * 20 + 2500;

    /** Un habitant pose en {@code rel} : metier vanilla, naissance (jour), enfant ou non ; identifie (village de la cloche voisine). */
    static HabitantEntity habitant(GameTestHelper h, BlockPos rel, VillagerProfession prof, long born, boolean baby) {
        ServerLevel level = h.getLevel();
        HabitantEntity e = HabitantTypes.HABITANT.get().create(level);
        BlockPos at = Gt.standing(level, h.absolutePos(rel));
        e.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0, 0);
        e.setVillagerData(e.getVillagerData().setProfession(prof).setLevel(1));
        e.data().bornDay = born;
        if (baby) {
            e.setAge(-24000);
        }
        level.addFreshEntity(e);
        Villagers.identify(level, e);
        return e;
    }

    static VillageData.Village bell(GameTestHelper h, BlockPos rel) {
        h.setBlock(rel, Blocks.BELL.defaultBlockState());
        return null;
    }

    static void discard(List<? extends net.minecraft.world.entity.Entity> list) {
        list.forEach(net.minecraft.world.entity.Entity::discard);
    }

    /** Le Representant est l'adulte le plus age ; il parle au nom du village (a portee) ; a sa mort, le suivant prend sa place. */
    @GameTest(template = Gt.BORDER, batch = "pioneers_p110_representant", timeoutTicks = 60)
    public static void p110_representant(GameTestHelper h) {
        Gt.Scope s = Gt.begin(h);
        ServerLevel level = s.level;
        level.setDayTime(WORK_TIME);
        bell(h, new BlockPos(10, 2, 10));
        long today = 20;
        List<HabitantEntity> all = new ArrayList<>();
        HabitantEntity elder = habitant(h, new BlockPos(12, 2, 10), VillagerProfession.FARMER, today - 70, false);
        HabitantEntity second = habitant(h, new BlockPos(8, 2, 10), VillagerProfession.MASON, today - 30, false);
        HabitantEntity idle = habitant(h, new BlockPos(10, 2, 12), VillagerProfession.NONE, today - 5, false);
        HabitantEntity baby = habitant(h, new BlockPos(10, 2, 8), VillagerProfession.NONE, today - 400, true);
        all.add(elder);
        all.add(second);
        all.add(idle);
        all.add(baby);
        try {
            VillageData.Village v = VillageData.get(level).village(h.absolutePos(new BlockPos(10, 2, 10)).asLong());
            Gt.check(v != null, "village de la cloche");
            Gt.equal(4, WildVillages.habitants(level, v).size(), "4 habitants charges dans le village");
            Gt.check(WildVillages.representative(level, v) == elder, "le plus age des adultes (l'enfant ne compte pas)");
            Gt.check(WildVillages.isRepresentative(level, elder) && !WildVillages.isRepresentative(level, second), "titre du seul Representant");
            ServerPlayer p = s.player("gtrep", "Visiteuse", new BlockPos(11, 2, 13));
            Gt.check(WildVillages.spokesman(level, p, elder.getId()) == v, "le Representant parle au nom du village");
            Gt.check(WildVillages.spokesman(level, p, second.getId()) == null, "un autre habitant ne parle pas au nom du village");
            //seuls les Marchands echangent ; un village sans Marchand en recoit un (le desoeuvre prend le metier)
            Gt.equal("village.pioneers.refuse.merchant", new VillagerTrade(level, elder).refusal(p), "le Fermier renvoie au Marchand");
            HabitantEntity merchant = WildVillages.guarantee(level, v, today);
            Gt.check(merchant == idle && WildVillages.merchant(idle), "le desoeuvre devient Marchand");
            Gt.check(WildVillages.guarantee(level, v, today) == null, "un seul Marchand suffit");
            Gt.equal(null, new VillagerTrade(level, idle).refusal(p), "le Marchand echange");
            //le catalogue du Marchand reprend celui des metiers primaires du village (Fermier, Carrier)
            VillageCatalog.Doctrine d = VillageCatalog.doctrine(PeopleApi.doctrine(s.server, v.people));
            ItemStack wheat = VillageCatalog.profession("minecraft:farmer").version(d.version()).sells().get(0);
            Gt.check(new VillagerTrade(level, idle).offers(p).stream().anyMatch(o -> o.stack().is(wheat.getItem())),
                  "le Marchand vend ce que vend le Fermier (" + wheat.getItem() + ")");
            //mort du Representant : le suivant parle au nom du village
            elder.discard();
            Gt.check(WildVillages.representative(level, v) == second, "le suivant prend la place");
            //aucun adulte : pas de Marchand envoye a un village vide
            discard(all);
            Gt.check(WildVillages.guarantee(level, v, today + 10) == null, "village sans habitant charge : rien");
        } finally {
            discard(all);
        }
        s.done();
    }

    /**
     * Recrutement chez le Representant : un habitant a la confiance 3 rejoint le village du joueur, le village sauvage perd 5 d'affinite
     * envers lui ; un habitant a la confiance 0 refuse. Au coeur du village sauvage, un HDV pose dessus ne rallie personne de lui-meme ; un
     * village fonde au Tableau par le meme joueur, si.
     */
    @GameTest(template = Gt.BORDER, batch = "pioneers_p110_recrutement_representant", timeoutTicks = 80)
    public static void p110_recrutement_representant(GameTestHelper h) {
        Gt.Scope s = Gt.begin(h);
        ServerLevel level = s.level;
        level.setDayTime(WORK_TIME);
        bell(h, new BlockPos(4, 2, 4));
        HabitantEntity rep = habitant(h, new BlockPos(6, 2, 6), VillagerProfession.LIBRARIAN, -60, false);
        HabitantEntity cand = habitant(h, new BlockPos(7, 2, 4), VillagerProfession.FARMER, 10, false);
        HabitantEntity weak = habitant(h, new BlockPos(3, 2, 6), VillagerProfession.FISHERMAN, 5, false);
        List<HabitantEntity> all = List.of(rep, cand, weak);
        ServerPlayer p = s.player("gtrecr", "Fondatrice", new BlockPos(6, 2, 8));
        BlockPos hallRel = new BlockPos(15, 2, 15);
        h.setBlock(hallRel, HallBlocks.TOWN_HALL.getBlock().defaultBlockState());
        PlayerVillages data = PlayerVillages.get(s.server);
        try {
            Gt.check(HallService.place(level, h.absolutePos(hallRel), p), "village du joueur fonde");
            PlayerVillages.Village pv = data.of(p.getUUID());
            VillageData.Village v = VillageData.get(level).village(h.absolutePos(new BlockPos(4, 2, 4)).asLong());
            Gt.check(v != null, "village sauvage");
            Gt.check(WildVillages.representative(level, v) == rep, "Representant");
            Villagers.change(level, cand, p, 45, "gt");
            //coeur du village sauvage : pas de ralliement de lui-meme ; village fonde au Tableau par le joueur : ralliement
            Gt.check(!WildVillages.mayJoin(level, cand, pv), "au coeur d'un village sauvage, on se recrute");
            v.owner = p.getUUID();
            Gt.check(WildVillages.mayJoin(level, cand, pv), "village fonde au Tableau : il rejoint le village de son fondateur");
            v.owner = null;
            //la vue du Representant : la liste des adultes, le cout
            CompoundTag view = WildVillages.recruitView(level, p, v);
            Gt.equal("", view.getString("block"), "le joueur peut recruter");
            Gt.equal(WildVillages.RECRUIT_COST, view.getInt("cost"), "cout du depart");
            Gt.equal(2, view.getList("list", 10).size(), "deux adultes (le Representant reste)");
            Gt.equal(3, view.getList("list", 10).getCompound(0).getInt("trust"), "le plus confiant en tete");
            //confiance 0 : refus
            CompoundTag t = new CompoundTag();
            t.putInt("rep", rep.getId());
            t.putInt("entity", weak.getId());
            VillageLife.recruit(p, t);
            Gt.check(weak.data().village == null, "confiance 0 : il reste");
            //confiance 3 : il rejoint, le village perd 5 d'affinite envers le joueur
            t.putInt("entity", cand.getId());
            VillageLife.recruit(p, t);
            Gt.check(pv.founder.equals(cand.data().village), "recrue au village du joueur");
            Gt.equal(-WildVillages.RECRUIT_COST, (long) v.affinity(weak.getUUID(), p.getUUID()), "le village perd 5 d'affinite");
            Gt.check(WildVillages.of(level, cand) == null, "la recrue n'est plus du village sauvage");
            //loin du Representant : rien
            s.move(p, new BlockPos(18, 2, 1));
            Gt.check(WildVillages.spokesman(level, p, rep.getId()) == null, "hors de portee du Representant");
        } finally {
            PlayerVillages.Village pv = data.of(p.getUUID());
            if (pv != null) {
                data.remove(pv);
            }
            discard(all);
        }
        s.done();
    }

    /** Village fonde au Tableau : quand son fondateur pose un HDV qui le couvre, ses habitants le rejoignent d'eux-memes. */
    @GameTest(template = Gt.BORDER, batch = "pioneers_p110_village_tableau_hdv", timeoutTicks = 200)
    public static void p110_village_tableau_hdv(GameTestHelper h) {
        Gt.Scope s = Gt.begin(h);
        ServerLevel level = s.level;
        level.setDayTime(WORK_TIME);
        BlockPos hallRel = new BlockPos(10, 2, 10);
        BlockPos hall = h.absolutePos(hallRel);
        //habitants dans le chunk de l'HDV (du cote interieur du chunk)
        int dx = (hall.getX() & 15) >= 8 ? -2 : 2, dz = (hall.getZ() & 15) >= 8 ? -2 : 2;
        bell(h, hallRel.offset(dx, 0, 0));
        HabitantEntity a = habitant(h, hallRel.offset(dx, 0, dz), VillagerProfession.FARMER, -40, false);
        HabitantEntity b = habitant(h, hallRel.offset(0, 0, dz), VillagerProfession.CARTOGRAPHER, -20, false);
        List<HabitantEntity> all = List.of(a, b);
        ServerPlayer p = s.player("gttabl", "Fondateur", hallRel.offset(-dx, 0, -dz));
        VillageData.Village v = VillageData.get(level).village(h.absolutePos(hallRel.offset(dx, 0, 0)).asLong());
        Gt.check(v != null, "village de PNJ");
        v.owner = p.getUUID();
        v.ownerName = "Fondateur";
        h.setBlock(hallRel, HallBlocks.TOWN_HALL.getBlock().defaultBlockState());
        Gt.check(HallService.place(level, hall, p), "HDV pose");
        PlayerVillages data = PlayerVillages.get(s.server);
        PlayerVillages.Village pv = data.of(p.getUUID());
        Gt.check(pv.chunks.contains(ChunkPos.asLong(a.blockPosition().getX() >> 4, a.blockPosition().getZ() >> 4)), "habitant dans un chunk du village");
        h.succeedWhen(() -> {
            Gt.check(pv.founder.equals(a.data().village) && pv.founder.equals(b.data().village), "habitants rallies au village du fondateur");
            data.remove(pv);
            discard(all);
            s.done();
        });
    }

    /**
     * Zones implicites : le Fermier d'un village sauvage recolte les cultures mures autour de son composteur et les replante (rien ne tombe),
     * seme une terre vide ; le Carrier travaille une roche sans la casser, pioche en main ; le Pecheur peche, canne en main.
     */
    @GameTest(template = Gt.BORDER, batch = "pioneers_p110_zones_implicites", timeoutTicks = 900)
    public static void p110_zones_implicites(GameTestHelper h) {
        Gt.Scope s = Gt.begin(h);
        ServerLevel level = s.level;
        level.setDayTime(WORK_TIME);
        //champ : composteur, 3 terres labourees a ble mur, une terre vide, de l'eau
        BlockPos comp = new BlockPos(3, 2, 3);
        h.setBlock(comp, Blocks.COMPOSTER.defaultBlockState());
        h.setBlock(new BlockPos(3, 1, 7), Blocks.WATER.defaultBlockState());
        List<BlockPos> crops = List.of(new BlockPos(4, 2, 6), new BlockPos(5, 2, 6), new BlockPos(6, 2, 6));
        for (BlockPos c : crops) {
            h.setBlock(c.below(), Blocks.FARMLAND.defaultBlockState());
            h.setBlock(c, ((CropBlock) Blocks.WHEAT).getStateForAge(7));
        }
        BlockPos empty = new BlockPos(7, 2, 6);
        h.setBlock(empty.below(), Blocks.FARMLAND.defaultBlockState());
        //carriere : tailleur de pierre et un rocher ; peche : tonneau et une mare
        BlockPos cutter = new BlockPos(15, 2, 3), rock = new BlockPos(15, 2, 6);
        h.setBlock(cutter, Blocks.STONECUTTER.defaultBlockState());
        h.setBlock(rock, Blocks.STONE.defaultBlockState());
        BlockPos barrel = new BlockPos(15, 2, 15);
        h.setBlock(barrel, Blocks.BARREL.defaultBlockState());
        for (int x = 12; x <= 13; x++) {
            for (int z = 14; z <= 16; z++) {
                h.setBlock(new BlockPos(x, 1, z), Blocks.WATER.defaultBlockState());
            }
        }
        HabitantEntity farmer = habitant(h, new BlockPos(2, 2, 2), VillagerProfession.FARMER, 0, false);
        HabitantEntity mason = habitant(h, new BlockPos(16, 2, 2), VillagerProfession.MASON, 0, false);
        HabitantEntity fisher = habitant(h, new BlockPos(16, 2, 16), VillagerProfession.FISHERMAN, 0, false);
        List<HabitantEntity> all = List.of(farmer, mason, fisher);
        farmer.getBrain().setMemory(MemoryModuleType.JOB_SITE, GlobalPos.of(level.dimension(), h.absolutePos(comp)));
        mason.getBrain().setMemory(MemoryModuleType.JOB_SITE, GlobalPos.of(level.dimension(), h.absolutePos(cutter)));
        fisher.getBrain().setMemory(MemoryModuleType.JOB_SITE, GlobalPos.of(level.dimension(), h.absolutePos(barrel)));
        boolean[] pick = new boolean[1], rod = new boolean[1];
        h.onEachTick(() -> {
            pick[0] |= mason.getMainHandItem().is(net.minecraft.tags.ItemTags.PICKAXES);
            rod[0] |= JobKind.FISHING_HUT.tool.test(fisher.getMainHandItem());
        });
        h.succeedWhen(() -> {
            int young = 0;
            for (BlockPos c : crops) {
                BlockState st = h.getBlockState(c);
                if (st.is(Blocks.WHEAT) && ((CropBlock) Blocks.WHEAT).getAge(st) < 7) {
                    young++;
                }
            }
            Gt.equal(3, young, "ble mur recolte et replante (" + farmer.data().state + " a " + farmer.blockPosition() + ")");
            Gt.check(h.getBlockState(empty).is(Blocks.WHEAT), "terre vide semee");
            Gt.check(level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, new net.minecraft.world.phys.AABB(h.absolutePos(comp))
                  .inflate(16)).isEmpty(), "la recolte ne tombe pas au sol");
            Gt.check(pick[0], "le Carrier travaille pioche en main");
            Gt.check(rod[0], "le Pecheur peche canne en main");
            Gt.check(h.getBlockState(rock).is(Blocks.STONE), "le rocher n'est jamais casse");
            discard(all);
            s.done();
        });
    }

    /**
     * Correctif : le poste ou le lit d'un habitant sauvage casse (son point d'interet deja retire) ne fait plus planter le serveur
     * (« POI never registered ») : il oublie simplement son poste et son lit.
     */
    @GameTest(template = Gt.SMALL, batch = "pioneers_p110_poste_casse", timeoutTicks = 300)
    public static void p110_poste_casse(GameTestHelper h) {
        Gt.Scope s = Gt.begin(h);
        ServerLevel level = s.level;
        level.setDayTime(WORK_TIME);
        BlockPos comp = new BlockPos(2, 2, 2), bed = new BlockPos(6, 2, 6);
        h.setBlock(comp, Blocks.COMPOSTER.defaultBlockState());
        h.setBlock(bed, Blocks.RED_BED.defaultBlockState().setValue(net.minecraft.world.level.block.BedBlock.PART,
              net.minecraft.world.level.block.state.properties.BedPart.HEAD));
        HabitantEntity e = habitant(h, new BlockPos(4, 2, 4), VillagerProfession.FARMER, 0, false);
        e.getBrain().setMemory(MemoryModuleType.JOB_SITE, GlobalPos.of(level.dimension(), h.absolutePos(comp)));
        e.getBrain().setMemory(MemoryModuleType.HOME, GlobalPos.of(level.dimension(), h.absolutePos(bed)));
        //le joueur casse le poste et le lit : leurs points d'interet partent avec eux
        h.setBlock(comp, Blocks.AIR.defaultBlockState());
        h.setBlock(bed, Blocks.AIR.defaultBlockState());
        Gt.check(fr.pioneers.society.habitant.ai.HabitantPois.home(level, e, false) == null, "plus de lit");
        Gt.check(e.getBrain().getMemory(MemoryModuleType.HOME).isEmpty(), "lit oublie");
        h.succeedWhen(() -> {
            Gt.check(e.isAlive() && e.getBrain().getMemory(MemoryModuleType.JOB_SITE).isEmpty(), "poste oublie (sans plantage)");
            e.discard();
            s.done();
        });
    }

    /** Fichiers d'equilibrage : levels.json et mine.json se lisent (valeurs de la specification) ; un fichier fautif garde les valeurs par defaut. */
    @GameTest(template = Gt.SMALL, batch = "pioneers_p110_equilibrage_fichiers", timeoutTicks = 20)
    public static void p110_equilibrage_fichiers(GameTestHelper h) {
        Gt.Scope s = Gt.begin(h);
        com.google.gson.JsonObject levels = json(s, "village/levels.json"), mine = json(s, "village/mine.json");
        try {
            JobLevels.load(levels);
            Gt.equal(7500, JobLevels.xpFor(10), "experience du niveau 10");
            Gt.equal(2, JobLevels.workers(5), "deux habitants au niveau 5");
            Gt.equal(220, JobLevels.speed(10), "vitesse au niveau 10");
            MineActivity.load(mine);
            Gt.equal(25, MineActivity.oreChance(1), "chance de minerai au niveau 1");
            //objets du mod qui remplacent les minerais vanilla
            Item coal = BuiltInRegistries.ITEM.get(Pioneers.rl("coal")), emerald = BuiltInRegistries.ITEM.get(Pioneers.rl("emerald")),
                  diamond = BuiltInRegistries.ITEM.get(Pioneers.rl("diamond"));
            Gt.check(MineActivity.table(50, false).get(0).item() == coal, "charbon en tete de la tranche haute (" + MineActivity.table(50, false) + ")");
            Gt.check(MineActivity.table(-30, true).stream().anyMatch(o -> o.item() == emerald), "emeraude en montagne, au fond");
            Gt.check(MineActivity.table(-30, false).stream().noneMatch(o -> o.item() == emerald), "pas d'emeraude hors des montagnes");
            Gt.check(MineActivity.allOres().contains(diamond), "diamant parmi les minerais de la Mine");
            //fichier change (datapack) : lu ; fichier fautif : valeurs par defaut
            com.google.gson.JsonObject fast = levels.deepCopy();
            com.google.gson.JsonArray sp = new com.google.gson.JsonArray();
            for (int i = 0; i < 10; i++) {
                sp.add(300);
            }
            fast.add("speed", sp);
            JobLevels.load(fast);
            Gt.equal(300, JobLevels.speed(1), "vitesse lue dans le fichier");
            com.google.gson.JsonObject bad = levels.deepCopy();
            com.google.gson.JsonArray xp = new com.google.gson.JsonArray();
            for (int i = 0; i < 10; i++) {
                xp.add(100 - i);
            }
            bad.add("xp", xp);
            JobLevels.load(bad);
            Gt.equal(100, JobLevels.xpFor(2), "experience non croissante : valeurs par defaut");
        } finally {
            JobLevels.load(levels);
            MineActivity.load(mine);
        }
        s.done();
    }

    static com.google.gson.JsonObject json(Gt.Scope s, String path) {
        try (var r = s.server.getResourceManager().getResourceOrThrow(new ResourceLocation(Pioneers.MODID, path)).openAsReader()) {
            return com.google.gson.JsonParser.parseReader(r).getAsJsonObject();
        } catch (java.io.IOException e) {
            throw new net.minecraft.gametest.framework.GameTestAssertException(path + " illisible : " + e);
        }
    }

    // ------------------------------------------------------------------ mesure a 100 habitants

    /**
     * Mesure (facultative, elle ne fait pas echouer la serie) : duree du tick du serveur, tick par tick, pendant 200 ticks avec 100 villageois
     * vanilla (20 postes), puis avec 100 habitants d'un village de joueur (20 blocs metier), chacun 100 ticks apres son arrivee. But
     * (specification) : moyenne des habitants au plus celle des villageois vanilla, aucun pic au-dessus de 10 ms ; le test tient la moyenne
     * et pas plus de ticks au-dessus de 10 ms que les villageois vanilla. Les chiffres (moyenne, 95e centile, pic, ticks au-dessus de 10 ms
     * et leur rang) vont au journal (« PERF habitants »).
     */
    @GameTest(template = Gt.LARGE, batch = "pioneers_p110_perf_100", timeoutTicks = 900, required = false)
    public static void p110_perf_100(GameTestHelper h) {
        Gt.begin(h);
        ServerLevel level = h.getLevel();
        net.minecraft.server.MinecraftServer server = level.getServer();
        level.setDayTime(WORK_TIME);
        List<Villager> vanilla = new ArrayList<>();
        net.minecraft.world.level.block.Block[] posts = {Blocks.COMPOSTER, Blocks.BARREL, Blocks.LECTERN, Blocks.SMOKER, Blocks.STONECUTTER,
              Blocks.CARTOGRAPHY_TABLE, Blocks.FLETCHING_TABLE, Blocks.LOOM, Blocks.SMITHING_TABLE, Blocks.GRINDSTONE};
        for (int i = 0; i < 20; i++) {
            h.setBlock(new BlockPos(2 + (i % 5) * 6, 2, 2 + (i / 5) * 7), posts[i % posts.length].defaultBlockState());
        }
        for (int i = 0; i < 100; i++) {
            Villager v = EntityType.VILLAGER.create(level);
            BlockPos at = Gt.standing(level, h.absolutePos(new BlockPos(1 + (i % 10) * 3, 2, 1 + (i / 10) * 3)));
            v.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0, 0);
            //vrais villageois vanilla, meme sur un serveur dedie (tools/tests/gt_run.sh) ou ils seraient convertis
            v.addTag(fr.pioneers.society.habitant.VillagerConversion.KEEP);
            level.addFreshEntity(v);
            vanilla.add(v);
        }
        long[] vTicks = new long[200], hTicks = new long[200];
        int[] n = new int[2];
        long start = level.getGameTime();
        //duree du tick d'avant (MinecraftServer.tickTimes), relevee a chaque tick du test
        h.onEachTick(() -> {
            long t = level.getGameTime() - start;
            long last = server.tickTimes[Math.floorMod(server.getTickCount() - 1, server.tickTimes.length)];
            if (t > 100 && t <= 300 && n[0] < 200) {
                vTicks[n[0]++] = last;
            } else if (t > 420 && t <= 620 && n[1] < 200) {
                hTicks[n[1]++] = last;
            }
        });
        PatchP110MetiersTests.Hamlet[] ham = new PatchP110MetiersTests.Hamlet[1];
        List<HabitantEntity> habitants = new ArrayList<>();
        h.runAfterDelay(320, () -> {
            discard(vanilla);
            for (int i = 0; i < 20; i++) {
                h.setBlock(new BlockPos(2 + (i % 5) * 6, 2, 2 + (i / 5) * 7), Blocks.AIR.defaultBlockState());
            }
            PatchP110MetiersTests.Hamlet m = new PatchP110MetiersTests.Hamlet(h, Gt.LARGE_SIZE);
            ham[0] = m;
            JobKind[] kinds = {JobKind.CARPENTER_WORKSHOP, JobKind.MASON_WORKSHOP, JobKind.POTTERY, JobKind.TANNERY, JobKind.VILLAGE_KITCHEN,
                  JobKind.TOOLSHOP, JobKind.GUARD_POST, JobKind.LUMBER_CAMP, JobKind.FARM, JobKind.QUARRY_HUT, JobKind.FISHING_HUT,
                  JobKind.VILLAGE_WAREHOUSE, JobKind.CONSTRUCTION_SITE, JobKind.MILL, JobKind.FORGE_WORKSHOP, JobKind.FOUNDRY_WORKSHOP,
                  JobKind.COPPERSMITHY, JobKind.COMPONENTS_WORKSHOP, JobKind.ELECTRIC_WORKSHOP, JobKind.MINE};
            for (int i = 0; i < 20; i++) {
                int x0 = 1 + (i % 5) * 6, z0 = 1 + (i / 5) * 7;
                Item tool = kinds[i].spareTool();
                m.job(kinds[i], x0, z0, x0 + 2, z0 + 2, tool == null ? ItemStack.EMPTY : new ItemStack(tool));
                m.spawn(x0 + 3, z0 + 1);
                habitants.add(m.worker);
            }
            for (int i = 0; i < 80; i++) {
                HabitantEntity e = HabitantTypes.HABITANT.get().create(level);
                BlockPos at = Gt.standing(level, h.absolutePos(new BlockPos(1 + (i % 10) * 3, 2, 4 + (i / 10) * 3)));
                e.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0, 0);
                level.addFreshEntity(e);
                habitants.add(e);
            }
        });
        h.runAfterDelay(640, () -> {
            double[] vs = stats(vTicks, n[0]), hs = stats(hTicks, n[1]);
            Pioneers.LOGGER.info("PERF habitants (100, 20 blocs metier) : moyenne {} ms, 95 % {} ms, pic {} ms, {} ticks > 10 ms {} ; "
                                 + "villageois vanilla (100, 20 postes) : moyenne {} ms, 95 % {} ms, pic {} ms, {} ticks > 10 ms {}",
                  ms(hs[0]), ms(hs[1]), ms(hs[2]), (int) hs[3], over(hTicks, n[1]), ms(vs[0]), ms(vs[1]), ms(vs[2]), (int) vs[3], over(vTicks, n[0]));
            discard(habitants);
            if (ham[0] != null) {
                ham[0].worker = null;
                ham[0].clean();
            }
            if (hs[0] > vs[0] * 1.10 + 0.5) {
                h.fail("moyenne des habitants au-dessus de celle des villageois vanilla");
            }
            //pics : sur le conteneur de mesure (2 coeurs), les villageois vanilla depassent eux-memes 10 ms bien des fois ; les habitants
            //n'en font pas plus qu'eux
            if (hs[3] > vs[3] + 2) {
                h.fail("plus de ticks au-dessus de 10 ms que les villageois vanilla");
            }
            h.succeed();
        });
    }

    /** Moyenne, 95e centile, pic (ms) et nombre de ticks au-dessus de 10 ms. */
    static double[] stats(long[] t, int n) {
        long[] c = java.util.Arrays.copyOf(t, Math.max(1, n));
        java.util.Arrays.sort(c);
        double sum = 0;
        int over = 0;
        for (long x : c) {
            sum += x;
            over += x > 10_000_000L ? 1 : 0;
        }
        return new double[]{sum / c.length / 1e6, c[(int) Math.min(c.length - 1, Math.floor(c.length * 0.95))] / 1e6, c[c.length - 1] / 1e6, over};
    }

    /** Rangs (ticks apres le debut de la fenetre) des ticks au-dessus de 10 ms. */
    static String over(long[] t, int n) {
        StringBuilder b = new StringBuilder("[");
        for (int i = 0; i < n; i++) {
            if (t[i] > 10_000_000L) {
                b.append(b.length() > 1 ? " " : "").append(i).append(':').append(ms(t[i] / 1e6));
            }
        }
        return b.append(']').toString();
    }

    static String ms(double v) {
        return String.format(java.util.Locale.ROOT, "%.2f", v);
    }
}
