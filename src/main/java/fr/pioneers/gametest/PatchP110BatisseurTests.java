package fr.pioneers.gametest;

import com.mojang.authlib.GameProfile;
import fr.pioneers.logistics.robotics.works.WorksPlan;
import fr.pioneers.society.village.job.BuildSite;
import fr.pioneers.society.village.job.JobKind;
import fr.pioneers.society.village.job.JobRecords;
import fr.pioneers.society.village.job.JobStatus;
import fr.pioneers.society.village.job.SiteData;
import fr.pioneers.society.village.job.SiteService;
import fr.pioneers.society.village.job.VillageWarehouse;
import fr.pioneers.society.village.parcel.Parcel;
import fr.pioneers.society.village.parcel.ParcelData;
import fr.pioneers.society.village.parcel.ParcelType;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/**
 * 1.1.0 (lot 16, refonte des villageois) : le Chantier et son Batisseur. Il construit un plan (materiaux charges au coffre du Chantier),
 * retire du haut vers le bas et pose du bas vers le haut, dit ce qui lui manque (demande, bulle) puis reprend quand le materiau arrive,
 * repare un batiment fini, trace la Maison d'un plan avec lits, demolit ; les limites d'un plan et le plan confie par le planificateur.
 * Chaque test fixe l'heure (travail a 8 h, Hamlet) et nettoie son village.
 */
@GameTestHolder("pioneers")
@PrefixGameTestTemplate(false)
public final class PatchP110BatisseurTests {

    private PatchP110BatisseurTests() {
    }

    /** Plan qui pose ces blocs (positions relatives au gabarit). */
    private static WorksPlan paste(GameTestHelper h, Map<BlockPos, BlockState> rel) {
        Map<BlockPos, BlockState> abs = new LinkedHashMap<>();
        rel.forEach((p, s) -> abs.put(h.absolutePos(p), s));
        WorksPlan plan = new WorksPlan();
        plan.ops.add(WorksPlan.Op.place(WorksPlan.Kind.PASTE, abs));
        return plan;
    }

    private static void fill(PatchP110MetiersTests.Hamlet m, ItemStack... stacks) {
        for (int i = 0; i < stacks.length; i++) {
            m.chestTile().setItem(i, stacks[i]);
        }
    }

    private static BlockPos site(PatchP110MetiersTests.Hamlet m) {
        return m.tile.getBlockPos();
    }

    @GameTest(template = Gt.BORDER, batch = "pioneers_p110_chantier_construit", timeoutTicks = 1600)
    public static void p110_chantier_construit(GameTestHelper h) {
        Gt.begin(h);
        PatchP110MetiersTests.Hamlet m = new PatchP110MetiersTests.Hamlet(h, Gt.BORDER_SIZE);
        m.job(JobKind.CONSTRUCTION_SITE, 1, 1, 4, 4, new ItemStack(Items.STONE_PICKAXE));
        fill(m, new ItemStack(Items.COBBLESTONE, 9), new ItemStack(Items.OAK_PLANKS, 4));
        Map<BlockPos, BlockState> want = new LinkedHashMap<>();
        for (int x = 10; x <= 12; x++) {
            for (int z = 10; z <= 12; z++) {
                want.put(new BlockPos(x, 2, z), Blocks.COBBLESTONE.defaultBlockState());
            }
        }
        for (int y = 3; y <= 6; y++) {
            want.put(new BlockPos(11, y, 11), Blocks.OAK_PLANKS.defaultBlockState());
        }
        BuildSite s = SiteData.get(m.level).start(m.level, site(m), paste(h, want), "Pilier");
        Gt.equal(13, s.toPlace, "13 blocs a poser au releve");
        Gt.equal(9, (long) s.bill.getOrDefault(Items.COBBLESTONE, 0), "devis : 9 pavés");
        Gt.equal(Items.COBBLESTONE, s.bill.keySet().iterator().next(), "devis dans l'ordre des poses (pavés en bas d'abord)");
        m.spawn(6, 6);
        //jamais une planche posee au-dessus d'une case vide du pilier (poses du bas vers le haut)
        boolean[] bad = new boolean[1];
        h.onEachTick(() -> {
            for (int y = 4; y <= 6; y++) {
                if (h.getBlockState(new BlockPos(11, y, 11)).is(Blocks.OAK_PLANKS) && !h.getBlockState(new BlockPos(11, y - 1, 11)).is(Blocks.OAK_PLANKS)) {
                    bad[0] = true;
                }
            }
        });
        h.succeedWhen(() -> {
            Gt.check(!bad[0], "poses du bas vers le haut");
            for (Map.Entry<BlockPos, BlockState> e : want.entrySet()) {
                Gt.check(h.getBlockState(e.getKey()) == e.getValue(), "bloc pose en " + e.getKey() + " (" + m.why() + ", etape " + s.phase + ")");
            }
            Gt.equal(BuildSite.DONE, s.phase, "chantier fini");
            Gt.equal(0, m.count(x -> x.is(Items.COBBLESTONE) || x.is(Items.OAK_PLANKS)), "materiaux pris au coffre");
            Gt.check(s.placed >= 13, "avancement compte");
            m.clean();
        });
    }

    @GameTest(template = Gt.BORDER, batch = "pioneers_p110_chantier_demolit", timeoutTicks = 1600)
    public static void p110_chantier_demolit(GameTestHelper h) {
        Gt.begin(h);
        PatchP110MetiersTests.Hamlet m = new PatchP110MetiersTests.Hamlet(h, Gt.BORDER_SIZE);
        m.job(JobKind.CONSTRUCTION_SITE, 1, 1, 4, 4, new ItemStack(Items.STONE_PICKAXE));
        for (BlockPos q : BlockPos.betweenClosed(new BlockPos(10, 2, 10), new BlockPos(12, 3, 12))) {
            h.setBlock(q, Blocks.STONE_BRICKS);
        }
        WorksPlan plan = new WorksPlan();
        plan.ops.add(WorksPlan.Op.clear(h.absolutePos(new BlockPos(10, 2, 10)), h.absolutePos(new BlockPos(12, 3, 12))));
        BuildSite s = SiteData.get(m.level).start(m.level, site(m), plan, "Ruine");
        Gt.equal(18, s.toRemove, "18 blocs a retirer");
        Gt.equal(BuildSite.CLEARING, s.phase, "retraits d'abord");
        m.spawn(6, 6);
        //retraits du haut vers le bas : aucune case du bas videe tant qu'il reste un bloc en haut
        boolean[] bad = new boolean[1];
        h.onEachTick(() -> {
            boolean top = false, holeBelow = false;
            for (BlockPos q : BlockPos.betweenClosed(new BlockPos(10, 2, 10), new BlockPos(12, 2, 12))) {
                top |= h.getBlockState(q.above()).is(Blocks.STONE_BRICKS);
                holeBelow |= h.getBlockState(q).isAir();
            }
            if (top && holeBelow) {
                bad[0] = true;
            }
        });
        h.succeedWhen(() -> {
            Gt.check(!bad[0], "retraits du haut vers le bas");
            for (BlockPos q : BlockPos.betweenClosed(new BlockPos(10, 2, 10), new BlockPos(12, 3, 12))) {
                Gt.check(h.getBlockState(q).isAir(), "case videe " + q + " (" + m.why() + ")");
            }
            Gt.equal(18, m.count(x -> x.is(Items.STONE_BRICKS)), "deblais au coffre");
            Gt.equal(BuildSite.DONE, s.phase, "chantier fini");
            m.clean();
        });
    }

    @GameTest(template = Gt.BORDER, batch = "pioneers_p110_chantier_materiaux", timeoutTicks = 1600)
    public static void p110_chantier_materiaux(GameTestHelper h) {
        Gt.begin(h);
        PatchP110MetiersTests.Hamlet m = new PatchP110MetiersTests.Hamlet(h, Gt.BORDER_SIZE);
        m.job(JobKind.CONSTRUCTION_SITE, 1, 1, 4, 4, new ItemStack(Items.STONE_PICKAXE));
        m.tile.settings.putBoolean("no_fetch", true);
        Map<BlockPos, BlockState> want = new LinkedHashMap<>();
        for (int x = 10; x <= 13; x++) {
            want.put(new BlockPos(x, 2, 11), Blocks.BRICKS.defaultBlockState());
        }
        BuildSite s = SiteData.get(m.level).start(m.level, site(m), paste(h, want), "Muret");
        m.spawn(6, 6);
        //coffre vide : la demande des briques, puis la bulle ; le joueur les depose et le chantier reprend
        Map<net.minecraft.world.item.Item, Integer> def = VillageWarehouse.deficits(m.level, m.tile);
        Gt.equal(4, (long) def.getOrDefault(Items.BRICKS, 0), "demande : 4 briques");
        boolean[] asked = new boolean[1];
        h.onEachTick(() -> {
            if (!asked[0] && "site_materials".equals(m.tile.status)) {
                asked[0] = true;
                Gt.check(JobStatus.need(m.level, m.tile, m.tile.status).is(Items.BRICKS), "bulle : la brique");
                fill(m, new ItemStack(Items.BRICKS, 4));
            }
        });
        h.succeedWhen(() -> {
            Gt.check(asked[0], "attente des materiaux (" + m.why() + ")");
            for (Map.Entry<BlockPos, BlockState> e : want.entrySet()) {
                Gt.check(h.getBlockState(e.getKey()).is(Blocks.BRICKS), "brique posee en " + e.getKey() + " (" + m.why() + ")");
            }
            Gt.equal(BuildSite.DONE, s.phase, "chantier fini");
            m.clean();
        });
    }

    @GameTest(template = Gt.BORDER, batch = "pioneers_p110_chantier_reparation", timeoutTicks = 1200)
    public static void p110_chantier_reparation(GameTestHelper h) {
        Gt.begin(h);
        PatchP110MetiersTests.Hamlet m = new PatchP110MetiersTests.Hamlet(h, Gt.BORDER_SIZE);
        m.job(JobKind.CONSTRUCTION_SITE, 1, 1, 4, 4, new ItemStack(Items.STONE_PICKAXE));
        Map<BlockPos, BlockState> want = new LinkedHashMap<>();
        for (int x = 10; x <= 12; x++) {
            want.put(new BlockPos(x, 2, 11), Blocks.OAK_PLANKS.defaultBlockState());
            h.setBlock(new BlockPos(x, 2, 11), Blocks.OAK_PLANKS);
        }
        BuildSite s = SiteData.get(m.level).start(m.level, site(m), paste(h, want), "Banc");
        Gt.equal(BuildSite.DONE, s.phase, "deja fait : fini des le releve");
        //un bloc casse puis « Reparer » : le Batisseur le repose avec la planche du coffre
        h.setBlock(new BlockPos(11, 2, 11), Blocks.AIR);
        fill(m, new ItemStack(Items.OAK_PLANKS, 1));
        s.resurvey();
        m.spawn(6, 6);
        h.succeedWhen(() -> {
            Gt.check(h.getBlockState(new BlockPos(11, 2, 11)).is(Blocks.OAK_PLANKS), "bloc repose (" + m.why() + ", etape " + s.phase + ")");
            Gt.equal(BuildSite.DONE, s.phase, "chantier fini a nouveau");
            boolean logged = false;
            for (JobRecords.Entry e : m.tile.records.log()) {
                logged |= e.key().equals("site_built") || e.key().equals("site_repaired");
            }
            Gt.check(logged, "journal : reparation finie");
            m.clean();
        });
    }

    @GameTest(template = Gt.BORDER, batch = "pioneers_p110_chantier_maison", timeoutTicks = 2400)
    public static void p110_chantier_maison(GameTestHelper h) {
        Gt.begin(h);
        PatchP110MetiersTests.Hamlet m = new PatchP110MetiersTests.Hamlet(h, Gt.BORDER_SIZE);
        m.job(JobKind.CONSTRUCTION_SITE, 1, 1, 4, 4, new ItemStack(Items.STONE_PICKAXE));
        fill(m, new ItemStack(Items.COBBLESTONE, 12), new ItemStack(Items.RED_BED, 1));
        Map<BlockPos, BlockState> want = new LinkedHashMap<>();
        for (int x = 10; x <= 13; x++) {
            for (int z = 10; z <= 12; z++) {
                want.put(new BlockPos(x, 1, z), Blocks.COBBLESTONE.defaultBlockState());
            }
        }
        BlockState foot = Blocks.RED_BED.defaultBlockState().setValue(BedBlock.FACING, Direction.EAST).setValue(BedBlock.PART, BedPart.FOOT);
        want.put(new BlockPos(11, 2, 11), foot);
        want.put(new BlockPos(12, 2, 11), foot.setValue(BedBlock.PART, BedPart.HEAD));
        BuildSite s = SiteData.get(m.level).start(m.level, site(m), paste(h, want), "Abri");
        Gt.check(s.hasBeds(), "plan avec un lit");
        m.spawn(6, 6);
        boolean[] built = new boolean[1];
        h.succeedWhen(() -> {
            if (!built[0]) {
                Gt.check(h.getBlockState(new BlockPos(11, 2, 11)).getBlock() instanceof BedBlock, "lit pose (" + m.why() + ", etape " + s.phase + ")");
                Gt.equal(BuildSite.DONE, s.phase, "maison finie");
                Parcel p = ParcelData.get(m.level).at(h.absolutePos(new BlockPos(11, 2, 11)));
                Gt.check(p != null && p.type() == ParcelType.HOUSE, "parcelle de la Maison tracee seule");
                Gt.equal(1, p.beds, "un lit compte");
                m.parcels.add(p);
                //« Demolir » : le lit et le sol reviennent au coffre
                BuildSite d = SiteData.get(m.level).start(m.level, site(m), s.demolitionPlan(), "Abri");
                d.demolition = true;
                built[0] = true;
            }
            Gt.check(h.getBlockState(new BlockPos(11, 2, 11)).isAir() && h.getBlockState(new BlockPos(12, 2, 11)).isAir(), "lit retire (" + m.why() + ")");
            Gt.check(h.getBlockState(new BlockPos(10, 1, 10)).isAir(), "sol retire");
            Gt.equal(1, m.count(x -> x.is(Items.RED_BED)), "le lit revient au coffre");
            m.clean();
        });
    }

    @GameTest(template = Gt.BORDER, batch = "pioneers_p110_chantier_plan", timeoutTicks = 40)
    public static void p110_chantier_plan(GameTestHelper h) {
        Gt.begin(h);
        PatchP110MetiersTests.Hamlet m = new PatchP110MetiersTests.Hamlet(h, Gt.BORDER_SIZE);
        m.job(JobKind.CONSTRUCTION_SITE, 1, 1, 4, 4, new ItemStack(Items.STONE_PICKAXE));
        BlockPos pos = site(m);
        //limites : vide, trop loin, trop grand ; un petit plan convient
        Gt.equal("empty", BuildSite.fault(new WorksPlan(), pos), "plan vide refuse");
        WorksPlan far = new WorksPlan();
        far.ops.add(WorksPlan.Op.place(WorksPlan.Kind.PASTE, Map.of(pos.offset(120, 0, 0), Blocks.STONE.defaultBlockState())));
        Gt.equal("too_far", BuildSite.fault(far, pos), "plan trop loin refuse");
        WorksPlan big = new WorksPlan();
        big.ops.add(WorksPlan.Op.clear(pos.offset(2, 0, 2), pos.offset(2 + BuildSite.MAX_SPAN + 4, 3, 6)));
        Gt.equal("too_big", BuildSite.fault(big, pos), "plan trop grand refuse");
        Map<BlockPos, BlockState> want = Map.of(new BlockPos(10, 2, 10), Blocks.STONE.defaultBlockState());
        WorksPlan ok = paste(h, want);
        Gt.equal(null, BuildSite.fault(ok, pos), "petit plan accepte");
        //plan confie par le planificateur : le maire oui, un passant non
        FakePlayer stranger = FakePlayerFactory.get(h.getLevel(), new GameProfile(java.util.UUID.randomUUID(), "gt_passant"));
        stranger.setPos(h.absolutePos(new BlockPos(30, 2, 30)).getCenter());
        SiteService.submit(stranger, pos, ok, "Borne");
        Gt.check(SiteData.get(m.level).site(pos) == null, "un passant ne confie pas de plan");
        FakePlayer mayor = FakePlayerFactory.get(h.getLevel(), new GameProfile(m.village.founder, "gt_maire"));
        SiteService.submit(mayor, pos, far, "Loin");
        Gt.check(SiteData.get(m.level).site(pos) == null, "plan trop loin refuse a l'envoi");
        SiteService.submit(mayor, pos, ok, "Borne");
        BuildSite s = SiteData.get(m.level).site(pos);
        Gt.check(s != null && "Borne".equals(s.name) && s.toPlace == 1, "plan confie au Chantier");
        //sauvegarde : le chantier revient (et refait son releve)
        SiteData copy = SiteData.read(m.level, SiteData.get(m.level).save(new net.minecraft.nbt.CompoundTag()));
        BuildSite back = copy.site(pos);
        Gt.check(back != null && "Borne".equals(back.name) && back.phase == BuildSite.SURVEYING, "chantier sauve");
        //le bloc casse : le plan part avec lui
        h.setBlock(new BlockPos(1, 2, 1), Blocks.AIR);
        Gt.check(SiteData.get(m.level).site(pos) == null, "plan oublie avec le bloc");
        m.clean();
        h.succeed();
    }
}
