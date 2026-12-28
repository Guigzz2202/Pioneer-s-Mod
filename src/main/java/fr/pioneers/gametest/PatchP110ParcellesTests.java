package fr.pioneers.gametest;

import fr.pioneers.Pioneers;
import fr.pioneers.society.village.hall.HallBlocks;
import fr.pioneers.society.village.hall.PlayerVillages;
import fr.pioneers.society.village.hall.VillageClaims;
import fr.pioneers.society.village.job.JobBlocks;
import fr.pioneers.society.village.job.JobKind;
import fr.pioneers.society.village.job.JobTile;
import fr.pioneers.society.village.parcel.Parcel;
import fr.pioneers.society.village.parcel.ParcelData;
import fr.pioneers.society.village.parcel.ParcelLogic;
import fr.pioneers.society.village.parcel.ParcelService;
import fr.pioneers.society.village.parcel.ParcelType;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/**
 * 1.1.0 (lot 18, Guillaume : « des fois il me dit que la parcelle n'a pas de stockage. Et l'HDV ne peut jamais avoir une parcelle a lui ») :
 * parcelles tracees d'elles-memes, bloc pose avant le trace, stockage trouve partout ou il sert, parcelle de l'Hotel de ville, village qui
 * s'agrandit.
 */
@GameTestHolder(Pioneers.MODID)
@PrefixGameTestTemplate(false)
public class PatchP110ParcellesTests {

    private static JobTile put(PatchP110MetiersTests.Hamlet m, JobKind k, BlockPos at) {
        m.level.setBlock(at, JobBlocks.JOBS.get(k).getBlock().defaultBlockState(), 3);
        return (JobTile) m.level.getBlockEntity(at);
    }

    @GameTest(template = Gt.BORDER, batch = "pioneers_p110_parcelle_auto", timeoutTicks = 40)
    public static void p110_parcelle_auto(GameTestHelper h) {
        Gt.begin(h);
        PatchP110MetiersTests.Hamlet m = new PatchP110MetiersTests.Hamlet(h, Gt.BORDER_SIZE);
        ServerPlayer p = PatchP110InterfacesTests.founder(m);
        ParcelData d = ParcelData.get(m.level);
        BlockPos farm = h.absolutePos(new BlockPos(5, 2, 5));
        try {
            JobTile t = put(m, JobKind.FARM, farm);
            Gt.check(ParcelLogic.placed(m.level, farm, "farm", p), "bloc accepte");
            Parcel q = d.at(farm);
            Gt.check(q != null && q.type() == ParcelType.BUILDING && q.auto, "sa parcelle se trace seule");
            Gt.equal(9, q.width(), "9 de large");
            Gt.check(t.building(m.level) == q, "le bloc connait sa parcelle");
            Gt.equal(null, ParcelLogic.fault(m.level, q), "en etat");
            Gt.check(!ParcelLogic.placed(m.level, farm.above(), "mill", p), "un deuxieme bloc dans la parcelle est refuse");
            Gt.check(!t.hasStorage(m.level), "pas encore de coffre");
            //coffre juste dehors : nomme, puis la parcelle s'agrandit jusqu'a lui
            BlockPos out = new BlockPos(q.x1 + 2, farm.getY(), farm.getZ());
            m.level.setBlock(out, Blocks.CHEST.defaultBlockState(), 3);
            Gt.equal(out, t.strayStorage(m.level), "coffre trouve juste hors de la parcelle");
            Gt.check(ParcelService.growTo(p, m.level, m.village, q, out), "la parcelle s'agrandit");
            t.rereadStorage();
            Gt.check(t.hasStorage(m.level), "le coffre sert de stockage");
            m.level.setBlock(out, Blocks.AIR.defaultBlockState(), 3);
            //la parcelle agrandie n'est plus « tracee seule » : elle reste, libre, sans son bloc
            m.level.removeBlock(farm, false);
            Gt.check(d.at(farm) == q && q.type() == ParcelType.UNTYPED, "parcelle retouchee : elle reste");
            d.remove(q);
            put(m, JobKind.MILL, farm);
            ParcelLogic.placed(m.level, farm, "mill", p);
            m.level.removeBlock(farm, false);
            Gt.check(d.at(farm) == null, "parcelle tracee seule : elle part avec son bloc");
        } finally {
            d.of(m.village.founder).forEach(d::remove);
            m.clean();
        }
        h.succeed();
    }

    @GameTest(template = Gt.BORDER, batch = "pioneers_p110_tracer_apres_pose", timeoutTicks = 40)
    public static void p110_tracer_apres_pose(GameTestHelper h) {
        Gt.begin(h);
        PatchP110MetiersTests.Hamlet m = new PatchP110MetiersTests.Hamlet(h, Gt.BORDER_SIZE);
        ParcelData d = ParcelData.get(m.level);
        UUID who = m.village.founder;
        BlockPos farm = h.absolutePos(new BlockPos(3, 2, 3)), stake = h.absolutePos(new BlockPos(9, 2, 3));
        try {
            JobTile t = put(m, JobKind.FARM, farm);
            ParcelLogic.Drawn r = ParcelLogic.draw(m.level, m.village, h.absolutePos(new BlockPos(1, 1, 1)), h.absolutePos(new BlockPos(5, 1, 5)), who);
            Gt.equal(null, r.fault(), "trace autour d'un bloc deja pose");
            Gt.equal(ParcelType.BUILDING, r.parcel().type(), "le bloc s'y inscrit");
            Gt.check(t.building(m.level) == r.parcel(), "et la connait");
            //retracer autour du meme bloc : la meme parcelle change de taille
            ParcelLogic.Drawn r2 = ParcelLogic.draw(m.level, m.village, h.absolutePos(new BlockPos(1, 1, 1)), h.absolutePos(new BlockPos(6, 1, 6)), who);
            Gt.check(r2.redrawn() && r2.parcel() == r.parcel() && r2.parcel().width() == 6, "retracee : " + r2.fault());
            Gt.equal("overlap", ParcelLogic.draw(m.level, m.village, h.absolutePos(new BlockPos(5, 1, 5)), h.absolutePos(new BlockPos(9, 1, 9)), who).fault(),
                  "chevauchement refuse");
            //piquet : son Champ, rattache a la Ferme ; un coffre dans le Champ est au stockage de la Ferme ; un coffre double compte une fois
            m.level.setBlock(stake, JobBlocks.ZONES.get("field").getBlock().defaultBlockState(), 3);
            Parcel f = ParcelLogic.auto(m.level, m.village, stake, "zone:field");
            Gt.check(f != null && f.type() == ParcelType.FIELD && f.attached == r.parcel().id, "Champ trace et rattache");
            BlockState c = Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.NORTH);
            BlockPos a = h.absolutePos(new BlockPos(9, 2, 5));
            BlockState left = c.setValue(ChestBlock.TYPE, ChestType.LEFT);
            m.level.setBlock(a, left, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
            m.level.setBlock(a.relative(ChestBlock.getConnectedDirection(left)), c.setValue(ChestBlock.TYPE, ChestType.RIGHT),
                  Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
            ((ChestBlockEntity) m.level.getBlockEntity(a)).setItem(0, new ItemStack(Items.WHEAT, 10));
            t.rereadStorage();
            Gt.equal(10, t.count(m.level, s -> s.is(Items.WHEAT)), "coffre double du Champ compte une fois");
            //coffre vide avant le menage du gabarit : aucun objet au sol pour les tests voisins
            ((ChestBlockEntity) m.level.getBlockEntity(a)).clearContent();
        } finally {
            d.of(m.village.founder).forEach(d::remove);
            m.clean();
        }
        h.succeed();
    }

    @GameTest(template = Gt.BORDER, batch = "pioneers_p110_hdv_parcelle", timeoutTicks = 40)
    public static void p110_hdv_parcelle(GameTestHelper h) {
        Gt.Scope s = Gt.begin(h);
        ServerLevel level = s.level;
        ServerPlayer p = s.player("gtvhdv", "Maire", new BlockPos(1, 2, 1));
        PlayerVillages data = PlayerVillages.get(s.server);
        ParcelData d = ParcelData.get(level);
        BlockPos hall = h.absolutePos(new BlockPos(6, 2, 6));
        PlayerVillages.Village v = null;
        try {
            BlockState st = HallBlocks.TOWN_HALL.getBlock().defaultBlockState();
            level.setBlock(hall, st, 3);
            st.getBlock().setPlacedBy(level, hall, st, p, ItemStack.EMPTY);
            v = data.of(p.getUUID());
            Gt.check(v != null, "village fonde");
            Gt.equal(9, v.chunks.size(), "neuf chunks a la fondation");
            Parcel q = d.at(hall);
            Gt.check(q != null && q.type() == ParcelType.HALL, "l'hotel de ville a sa parcelle");
            Gt.equal(null, ParcelLogic.fault(level, q), "en etat");
            Gt.check(VillageClaims.used(level, v, ChunkPos.asLong(hall.getX() >> 4, hall.getZ() >> 4)), "son chunk est occupe");
            //une parcelle tracee au bord agrandit le village ; trop loin : refusee avec sa raison
            int edge = (hall.getX() >> 4) + 2 << 4;
            BlockPos a = new BlockPos(edge - 3, hall.getY() - 1, hall.getZ()), b = new BlockPos(edge + 3, hall.getY() - 1, hall.getZ() + 4);
            Gt.equal(null, ParcelLogic.draw(level, v, a, b, p.getUUID()).fault(), "parcelle a cheval sur le bord");
            Gt.check(v.chunks.size() > 9, "le village s'est agrandi");
            Gt.equal("claim_far", ParcelLogic.draw(level, v, a.offset(160, 0, 0), b.offset(160, 0, 0), p.getUUID()).fault(), "trop loin");
            level.removeBlock(hall, false);
            Gt.check(d.at(hall) == null && v.hall == null, "l'hotel de ville casse emporte sa parcelle, le village reste");
        } finally {
            if (v != null) {
                d.of(v.founder).forEach(d::remove);
                data.remove(v);
            }
        }
        s.done();
    }
}
