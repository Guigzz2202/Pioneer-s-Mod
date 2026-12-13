package fr.pioneers.gametest;

import com.mojang.logging.LogUtils;
import fr.pioneers.tech.materials.PiTiers;
import fr.pioneers.world.geology.DepositData;
import fr.pioneers.world.geology.DepositType;
import fr.pioneers.world.geology.DepositTypes;
import fr.pioneers.world.geology.Deposits;
import fr.pioneers.world.geology.ProspectorHammerItem;
import fr.pioneers.world.geology.known.KnownDeposits;
import fr.pioneers.world.geology.known.PacketKnownDeposits;
import fr.pioneers.world.geology.scanner.DepositLocator;
import fr.pioneers.world.geology.scanner.DepositScannerItem;
import fr.pioneers.world.geology.scanner.PiScanners;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.slf4j.Logger;

/**
 * 1.0.7 (Guillaume, 13/12/2026) : gisements dans plus de biomes (poids partout, listes elargies, gisements entames gardes), marteau de
 * prospecteur plus fort (portee, gisements nommes) et scanner de gisements MKI a MKIV (balayage comme /locate).
 */
@GameTestHolder("pioneers")
@PrefixGameTestTemplate(false)
public final class PatchP107GisementsTests {

    private static final Logger LOGGER = LogUtils.getLogger();

    private PatchP107GisementsTests() {
    }

    private static DepositType type(String id) {
        for (DepositType t : DepositTypes.all()) {
            if (t.id().equals(new ResourceLocation("pioneers", id))) {
                return t;
            }
        }
        throw new AssertionError("gisement inconnu : " + id);
    }

    @GameTest(template = Gt.SMALL, batch = "pioneers_p107_biomes", timeoutTicks = 20)
    public static void p107_gisements_partout(GameTestHelper h) {
        Gt.begin(h);
        Holder<Biome> plains = h.getLevel().registryAccess().registryOrThrow(Registries.BIOME).getHolderOrThrow(Biomes.PLAINS);
        int overworld = 0;
        for (DepositType t : DepositTypes.all()) {
            if (t.dimension() == Level.OVERWORLD) {
                overworld++;
                Gt.check(t.anywhere() > 0, t.id() + " : poids partout");
                Gt.check(t.weight(plains) > 0, t.id() + " : en plaine");
                Gt.check(!t.legacy().isEmpty(), t.id() + " : liste d'avant gardee");
            }
        }
        Gt.check(overworld >= 28, "gisements de la surface : " + overworld);
        //la galene (marais, froid) n'etait pas tiree en plaine avant la 1.0.7
        DepositType galena = type("galena");
        Gt.equal(0, galena.legacyWeight(plains), "galene en plaine avant la 1.0.7");
        //la bauxite en savane (le tag « forge:is_savanna » n'existait pas)
        Holder<Biome> savanna = h.getLevel().registryAccess().registryOrThrow(Registries.BIOME).getHolderOrThrow(Biomes.SAVANNA);
        Gt.check(type("bauxite").weight(savanna) >= 6, "bauxite favorite en savane");
        h.succeed();
    }

    @GameTest(template = Gt.SMALL, batch = "pioneers_p107_entames", timeoutTicks = 20)
    public static void p107_gisements_entames(GameTestHelper h) {
        Gt.begin(h);
        ServerLevel level = h.getLevel();
        //monde d'avant la 1.0.7 : une region entamee (sans version) est gardee avec les listes d'avant
        int rx = 40, rz = -12;
        long key = ChunkPos.asLong(rx, rz);
        CompoundTag tag = new CompoundTag();
        ListTag mined = new ListTag();
        CompoundTag c = new CompoundTag();
        c.putLong("r", key);
        c.putInt("n", 500);
        mined.add(c);
        tag.put("mined", mined);
        DepositData data = DepositData.load(tag);
        data.migrate(level);
        boolean had = Deposits.legacyType(level, rx, rz) != null;
        Gt.check(data.legacy().contains(key) == had, "region entamee gardee : " + had);
        CompoundTag saved = data.save(new CompoundTag());
        Gt.equal(DepositData.VERSION, saved.getInt("version"), "version des tirages");
        //un monde neuf n'a rien a garder
        DepositData fresh = DepositData.load(new CompoundTag());
        fresh.migrate(level);
        Gt.check(fresh.legacy().isEmpty(), "monde neuf");
        h.succeed();
    }

    @GameTest(template = Gt.SMALL, batch = "pioneers_p107_marteau", timeoutTicks = 20)
    public static void p107_marteau_plus_fort(GameTestHelper h) {
        Gt.begin(h);
        Gt.equal(192, PiTiers.prospectorRange("copper"), "marteau en cuivre");
        Gt.equal(320, PiTiers.prospectorRange("steel"), "marteau en acier");
        Gt.equal(1024, PiTiers.prospectorRange("osmiridium"), "marteau en osmiridium");
        ServerLevel level = h.getLevel();
        BlockPos at = h.absolutePos(new BlockPos(1, 1, 1));
        List<Deposits.Nearest> near = Deposits.nearestTypes(level, at, 512, ProspectorHammerItem.SHOWN, true);
        Gt.check(!near.isEmpty(), "gisements nommes a 512 blocs");
        for (int i = 0; i < near.size(); i++) {
            Gt.check(near.get(i).distance() <= 512, "dans la portee");
            for (int j = 0; j < i; j++) {
                Gt.check(near.get(i).deposit().type() != near.get(j).deposit().type(), "un par minerai");
                Gt.check(near.get(j).distance() <= near.get(i).distance(), "du plus proche au plus lointain");
            }
        }
        List<Component> lines = ProspectorHammerItem.report(level, at, 512, true);
        Gt.check(lines.size() >= 2, "rapport : " + lines.size() + " lignes");
        h.succeed();
    }

    @GameTest(template = Gt.SMALL, batch = "pioneers_p107_scanner", timeoutTicks = 200)
    public static void p107_scanner_locate(GameTestHelper h) {
        Gt.begin(h);
        Gt.equal(4, PiScanners.SCANNERS.size(), "scanners");
        int[] ranges = {2000, 4000, 8000, 16000};
        for (int i = 0; i < 4; i++) {
            DepositScannerItem s = (DepositScannerItem) PiScanners.SCANNERS.get(i).get();
            Gt.equal(ranges[i], s.range(), "portee MK" + (i + 1));
            Recipe<?> r = h.getLevel().getRecipeManager().byKey(new ResourceLocation("pioneers", "geology/deposit_scanner_mk" + (i + 1))).orElse(null);
            Gt.check(r != null, "recette du scanner MK" + (i + 1));
        }
        ServerLevel level = h.getLevel();
        BlockPos at = h.absolutePos(new BlockPos(1, 1, 1));
        for (String id : List.of("magnetite", "galena", "beryl")) {
            DepositType t = type(id);
            DepositLocator.Found found = DepositLocator.searchNow(new DepositLocator.Search(level, t, at, 2000));
            //recherche exhaustive : toutes les regions a moins de 2000 blocs
            int span = Deposits.REGION * 16;
            Deposits.Nearest best = null;
            for (int rx = Math.floorDiv(at.getX() - 2000, span); rx <= Math.floorDiv(at.getX() + 2000, span); rx++) {
                for (int rz = Math.floorDiv(at.getZ() - 2000, span); rz <= Math.floorDiv(at.getZ() + 2000, span); rz++) {
                    Deposits.Deposit d = Deposits.peek(level, rx, rz);
                    if (d != null && d.type() == t && d.left(level) > 0) {
                        Deposits.Nearest n = Deposits.distance(d, at);
                        if (n.distance() <= 2000 && (best == null || n.distance() < best.distance())) {
                            best = n;
                        }
                    }
                }
            }
            Gt.check((found == null) == (best == null), id + " : trouve comme la recherche exhaustive");
            if (found != null) {
                Gt.check(Math.abs(found.distance() - best.distance()) < 1e-6, id + " : le plus proche (" + found.distance() + " / " + best.distance() + ")");
                LOGGER.info("SCANNER {} : {} blocs", id, Math.round(found.distance()));
            }
            if (!id.equals("beryl")) {
                Gt.check(found != null, id + " : trouve a moins de 2000 blocs");
            }
        }
        h.succeed();
    }

    @GameTest(template = Gt.SMALL, batch = "pioneers_p107_filons", timeoutTicks = 60)
    public static void p107_filons_connus(GameTestHelper h) {
        Gt.Scope s = Gt.begin(h);
        ServerPlayer p = s.player("gtfilon", "Prospecteur", new BlockPos(1, 2, 1));
        ServerLevel level = s.level;
        BlockPos at = h.absolutePos(new BlockPos(1, 1, 1));
        List<Deposits.Nearest> near = Deposits.nearestTypes(level, at, 1024, 3, false);
        Gt.check(near.size() >= 2, "deux filons a moins de 1 024 blocs");
        Deposits.Deposit a = near.get(0).deposit(), b = near.get(1).deposit();
        Gt.equal(2, KnownDeposits.discover(p, level, List.of(a, b, a)), "deux filons nouveaux (doublon ecarte)");
        Gt.equal(0, KnownDeposits.discover(p, level, List.of(a)), "filon deja connu");
        List<PacketKnownDeposits.Entry> entries = KnownDeposits.entries(p);
        Gt.equal(2, entries.size(), "filons connus");
        PacketKnownDeposits.Entry e = entries.get(0);
        Gt.equal(a.type().id(), e.type(), "minerai du filon");
        Gt.equal(a.reserve(), e.reserve(), "reserve du filon");
        Gt.check(e.x0() <= near.get(0).x() && near.get(0).x() < e.x1() && e.z0() <= near.get(0).z() && near.get(0).z() < e.z1(), "etendue du filon");
        KnownDeposits.forget(p, a.region());
        Gt.check(!KnownDeposits.knows(p, a.region()) && KnownDeposits.knows(p, b.region()), "filon oublie");
        KnownDeposits.forget(p, b.region());
        s.done();
        h.succeed();
    }

    @GameTest(template = Gt.SMALL, batch = "pioneers_p107_fluides", timeoutTicks = 60)
    public static void p107_scanner_fluides(GameTestHelper h) {
        Gt.Scope s = Gt.begin(h);
        ServerLevel level = s.level;
        BlockPos at = h.absolutePos(new BlockPos(1, 1, 1));
        //monde plat (plaine) : nappe d'eau souterraine oui, petrole non (deserts et oceans seulement, biomes inchanges)
        fr.pioneers.world.geology.fluid.FluidDepositType aquifer = null, crude = null;
        for (fr.pioneers.world.geology.fluid.FluidDepositType t : fr.pioneers.world.geology.fluid.FluidDepositTypes.all()) {
            if (t.id().getPath().equals("aquifer")) {
                aquifer = t;
            } else if (t.id().getPath().equals("light_crude")) {
                crude = t;
            }
        }
        Gt.check(aquifer != null && crude != null, "gisements fluides : eau et petrole");
        Gt.equal("water", aquifer.category(), "categorie de la nappe");
        Gt.check(fr.pioneers.tech.industry.IndustryMachine.valueOf("PUMPJACK").wells.contains("water"), "le chevalet pompe l'eau");
        DepositLocator.Found water = DepositLocator.searchNow(new DepositLocator.Search(level, aquifer, at, 2000));
        Gt.check(water != null && water.deposit() instanceof fr.pioneers.world.geology.fluid.FluidDeposits.Deposit, "nappe trouvee a moins de 2 000 blocs");
        Gt.check(DepositLocator.searchNow(new DepositLocator.Search(level, crude, at, 2000)) == null, "pas de petrole en plaine");
        //gisements fluides connus (calque Fluides)
        ServerPlayer p = s.player("gtfluide", "Foreur", new BlockPos(1, 2, 1));
        fr.pioneers.world.geology.fluid.FluidDeposits.Deposit d = (fr.pioneers.world.geology.fluid.FluidDeposits.Deposit) water.deposit();
        Gt.equal(1, KnownDeposits.discoverFluids(p, level, List.of(d, d)), "un gisement fluide nouveau");
        List<PacketKnownDeposits.Entry> fluids = KnownDeposits.fluidEntries(p);
        Gt.equal(1, fluids.size(), "gisements fluides connus");
        Gt.check(fluids.get(0).fluid() && fluids.get(0).pressure() == 100, "fluide neuf a pleine pression");
        Gt.check(KnownDeposits.entries(p).isEmpty(), "aucun filon de minerai");
        KnownDeposits.forget(p, d.region(), true);
        Gt.check(!KnownDeposits.knows(p, d.region(), true), "gisement fluide oublie");
        s.done();
        h.succeed();
    }
}
