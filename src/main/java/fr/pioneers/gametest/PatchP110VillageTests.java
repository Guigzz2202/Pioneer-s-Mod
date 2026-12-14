package fr.pioneers.gametest;

import fr.pioneers.society.clan.Clan;
import fr.pioneers.society.habitant.HabitantEntity;
import fr.pioneers.society.habitant.HabitantTypes;
import fr.pioneers.society.village.hall.HallService;
import fr.pioneers.society.village.hall.PlayerVillages;
import fr.pioneers.society.village.hall.VillageAccess;
import fr.pioneers.society.village.hall.VillageRules;
import fr.pioneers.society.village.hall.VillageSettings;
import fr.pioneers.society.village.parcel.Parcel;
import fr.pioneers.society.village.parcel.ParcelData;
import fr.pioneers.society.village.parcel.ParcelLogic;
import fr.pioneers.society.village.parcel.ParcelRules;
import fr.pioneers.society.village.parcel.ParcelType;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/**
 * 1.1.0 (lot 2, refonte des villageois) : regles des chunks d'un village (contigus, l'HDV garde le sien), type d'une parcelle d'apres ses
 * blocs, fondation par l'Hotel de ville (un seul par joueur, droits de clan), arrivee d'un Habitant au village, Maison par ses lits et
 * chevauchement refuse.
 */
@GameTestHolder("pioneers")
@PrefixGameTestTemplate(false)
public final class PatchP110VillageTests {

    private PatchP110VillageTests() {
    }

    @GameTest(template = Gt.SMALL, batch = "pioneers_p110_regles_village", timeoutTicks = 20)
    public static void p110_regles_village(GameTestHelper h) {
        Gt.begin(h);
        LongOpenHashSet c = new LongOpenHashSet();
        long hall = ChunkPos.asLong(0, 0);
        c.add(hall);
        Gt.check(VillageRules.canAdd(c, ChunkPos.asLong(1, 0)), "chunk voisin accepte");
        Gt.check(!VillageRules.canAdd(c, ChunkPos.asLong(2, 0)), "chunk isole refuse");
        Gt.check(!VillageRules.canAdd(c, ChunkPos.asLong(1, 1)), "diagonale refusee");
        c.add(ChunkPos.asLong(1, 0));
        c.add(ChunkPos.asLong(2, 0));
        Gt.check(!VillageRules.canRemove(c, hall, hall), "le chunk de l'HDV reste");
        Gt.check(!VillageRules.canRemove(c, ChunkPos.asLong(1, 0), hall), "le passage reste (le village resterait coupe)");
        Gt.check(VillageRules.canRemove(c, ChunkPos.asLong(2, 0), hall), "le bout se retire");
        VillageSettings s = new VillageSettings();
        Gt.check(s.apply("work_end", 1), "heure de fin reglable");
        Gt.equal(19, s.workEnd, "fin du travail a 19 h");
        VillageSettings r = VillageSettings.load(s.save());
        Gt.equal(19, r.workEnd, "reglages relus");
        Gt.check(s.apply("curfew", 0) && s.curfew != new VillageSettings().curfew, "interrupteur bascule");
        h.succeed();
    }

    @GameTest(template = Gt.SMALL, batch = "pioneers_p110_types_parcelle", timeoutTicks = 20)
    public static void p110_types_parcelle(GameTestHelper h) {
        Gt.begin(h);
        Gt.equal(ParcelType.UNTYPED, ParcelRules.type(List.of(), 0), "vide = libre");
        Gt.equal(ParcelType.HOUSE, ParcelRules.type(List.of(), 2), "lits = maison");
        Gt.equal(ParcelType.BUILDING, ParcelRules.type(List.of("farm"), 1), "bloc metier = batiment (meme avec lits)");
        Gt.equal(ParcelType.FIELD, ParcelRules.type(List.of("zone:field"), 0), "bloc de champ = champ");
        Gt.equal(ParcelType.SHAFT, ParcelRules.type(List.of("zone:shaft"), 0), "bloc de puits = puits");
        Gt.equal(ParcelType.INVALID, ParcelRules.type(List.of("farm", "zone:field"), 0), "deux blocs = invalide");
        Gt.equal("too_small", ParcelRules.sizeFault(2, 8), "2 de large : trop petite");
        Gt.equal("too_big", ParcelRules.sizeFault(65, 8), "65 de large : trop grande");
        Gt.equal(null, ParcelRules.sizeFault(3, 64), "3 x 64 permise");
        Parcel field = new Parcel(1, java.util.UUID.randomUUID(), 0, 60, 0, 9, 72, 9, 64);
        field.blocks.put(BlockPos.ZERO, "zone:field");
        Gt.equal("not_attached", ParcelRules.fault(field, java.util.Map.of(1, field)), "un champ sans ferme est en defaut");
        h.succeed();
    }

    private static Set<Long> chunks(GameTestHelper h) {
        Set<Long> out = new java.util.HashSet<>();
        BlockPos a = h.absolutePos(BlockPos.ZERO), b = h.absolutePos(new BlockPos(Gt.SMALL_SIZE - 1, 0, Gt.SMALL_SIZE - 1));
        for (int x = Math.min(a.getX(), b.getX()) >> 4; x <= Math.max(a.getX(), b.getX()) >> 4; x++) {
            for (int z = Math.min(a.getZ(), b.getZ()) >> 4; z <= Math.max(a.getZ(), b.getZ()) >> 4; z++) {
                out.add(ChunkPos.asLong(x, z));
            }
        }
        return out;
    }

    @GameTest(template = Gt.SMALL, batch = "pioneers_p110_fondation", timeoutTicks = 120)
    public static void p110_fondation(GameTestHelper h) {
        Gt.Scope s = Gt.begin(h);
        ServerLevel level = s.level;
        ServerPlayer founder = s.player("gtvfond", "Fondatrice", new BlockPos(1, 2, 1));
        ServerPlayer stranger = s.player("gtvetr", "Etranger", new BlockPos(1, 2, 2));
        PlayerVillages data = PlayerVillages.get(s.server);
        BlockPos hall = h.absolutePos(new BlockPos(2, 2, 2));
        Gt.check(HallService.place(level, hall, founder), "fondation acceptee (sans clan)");
        PlayerVillages.Village v = data.of(founder.getUUID());
        Gt.check(v != null && v.chunks.contains(ChunkPos.asLong(hall.getX() >> 4, hall.getZ() >> 4)), "le chunk de l'HDV est au village");
        Gt.check(!HallService.place(level, h.absolutePos(new BlockPos(4, 2, 2)), founder), "un seul hotel de ville par joueur");
        Gt.check(!HallService.place(level, h.absolutePos(new BlockPos(4, 2, 4)), stranger), "pas de village dans le village d'un autre");
        for (long c : chunks(h)) {
            if (!v.chunks.contains(c)) {
                data.addChunk(v, c);
            }
        }
        BlockPos inside = h.absolutePos(new BlockPos(5, 2, 5));
        Gt.check(VillageAccess.canModify(founder, level, inside), "le fondateur batit chez lui");
        Gt.check(!VillageAccess.canModify(stranger, level, inside), "un etranger ne batit pas au village");
        //maison : parcelle 5 x 5 avec un lit
        h.setBlock(new BlockPos(6, 2, 6), Blocks.RED_BED.defaultBlockState().setValue(BedBlock.FACING, Direction.NORTH).setValue(BedBlock.PART, BedPart.FOOT));
        h.setBlock(new BlockPos(6, 2, 5), Blocks.RED_BED.defaultBlockState().setValue(BedBlock.FACING, Direction.NORTH).setValue(BedBlock.PART, BedPart.HEAD));
        BlockPos p0 = h.absolutePos(new BlockPos(4, 1, 4)), p1 = h.absolutePos(new BlockPos(8, 1, 8));
        ParcelData pd = ParcelData.get(level);
        int base = p0.getY() + 1;
        Parcel house = pd.add(v.founder, Math.min(p0.getX(), p1.getX()), base - 4, Math.min(p0.getZ(), p1.getZ()), Math.max(p0.getX(), p1.getX()),
              base + 16, Math.max(p0.getZ(), p1.getZ()), base);
        house.beds = ParcelData.countBeds(level, house);
        Gt.equal(1, house.beds, "un lit compte dans la parcelle");
        Gt.equal(ParcelType.HOUSE, house.type(), "parcelle a lit = maison");
        Gt.equal(null, ParcelLogic.fault(level, house), "maison en etat");
        Parcel over = new Parcel(-1, v.founder, house.x0 + 2, house.y0, house.z0 + 2, house.x1 + 2, house.y1, house.z1 + 2, base);
        Gt.equal("overlap", ParcelLogic.createFault(level, v, over), "chevauchement refuse");
        //un Habitant pose au village s'y installe
        HabitantEntity e = HabitantTypes.HABITANT.get().create(level);
        BlockPos at = Gt.standing(level, h.absolutePos(new BlockPos(3, 2, 6)));
        e.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0, 0);
        level.addFreshEntity(e);
        h.runAfterDelay(10, () -> {
            try {
                Gt.equal(v.founder, e.data().village, "l'habitant appartient au village");
                Gt.check(v.habitants.containsKey(e.getUUID()), "l'habitant figure au registre du village");
                Gt.check(e.villageSettings() == v.settings, "l'habitant suit les reglages du village");
                //un membre de clan au role Membre peut fonder (permission village_found par defaut)
                ServerPlayer rep = s.player("gtvrep", "Representant", new BlockPos(1, 2, 3));
                ServerPlayer member = s.player("gtvmem", "Membre", new BlockPos(1, 2, 3));
                Clan c = s.clan("GtVillage" + Integer.toHexString(h.absolutePos(BlockPos.ZERO).hashCode() & 0xfff), rep, member);
                s.role(c, member, "member");
                Gt.check(VillageAccess.canFound(s.server, member.getUUID()), "le role Membre fonde un village");
                s.role(c, member, "recruit");
                Gt.check(!fr.pioneers.society.clan.ClanApi.enabled() || !VillageAccess.canFound(s.server, member.getUUID()), "la Recrue ne fonde pas");
            } finally {
                e.discard();
                pd.remove(house);
                data.remove(v);
            }
            s.done();
        });
    }
}
