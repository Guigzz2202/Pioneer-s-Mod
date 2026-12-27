package fr.pioneers.client.dev;

import fr.pioneers.Pioneers;
import fr.pioneers.society.habitant.HabitantEntity;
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
    private static int field = -1, house = -1;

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
        for (int i = 0; i < 2; i++) {
            HabitantEntity idle = HabitantTypes.HABITANT.get().create(level);
            if (idle != null) {
                idle.moveTo(x + 10.5 + i * 2, base, z - 4.5, 0, 0);
                level.addFreshEntity(idle);
            }
        }
        p.teleportTo(level, x + 3.5, base, z - 3.5, 0F, 30F);
        Pioneers.LOGGER.info("GALERIE : village pret (ferme {}, champ {}, maison {})", farm, field, house);
    }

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
            //1.1.0 (lot 11) : l'ecran de l'hotel de ville (tableau de bord)
            case "hall" -> fr.pioneers.society.village.hall.HallService.open(level, p, p.getUUID());
            default -> Pioneers.LOGGER.info("GALERIE village:{} INCONNU", what);
        }
    }
}
