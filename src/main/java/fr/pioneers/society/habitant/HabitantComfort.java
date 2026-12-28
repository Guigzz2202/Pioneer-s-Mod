package fr.pioneers.society.habitant;

import fr.pioneers.society.village.parcel.Parcel;
import fr.pioneers.society.village.parcel.ParcelType;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.BannerBlock;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CandleBlock;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.FlowerPotBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;

/**
 * 1.1.0 (lot 14) : le CONFORT d'un habitant = celui de la Maison ou il dort (sans Maison : 20). Points : des lits (30), de la lumiere (10),
 * un siege (chaise du mod ou marches : 10), une table (5), un rangement (coffre, tonneau, meuble : 5), un toit au-dessus des lits (10), du
 * decor (5 par sorte : tapis, pot de fleurs, banniere, bibliotheque, bougie ; 20 au plus) et de la place (au moins 9 cases de sol par lit :
 * 10). Le releve d'une Maison est garde une heure de jeu ; il passe d'abord par {@link fr.pioneers.core.block.ScanFilter} (regle de
 * performance 7) puis lit les cases de la parcelle, du sol a 6 blocs au-dessus.
 */
public final class HabitantComfort {

    /** Ce qui compte, dans l'ordre de l'ecran de la Maison (cle de langue {@code parcel.pioneers.comfort.<id>}) et ses points. */
    public enum Item {
        BEDS(30), LIGHT(10), SEAT(10), TABLE(5), STORAGE(5), ROOF(10), DECOR(20), SPACE(10);

        public final int points;

        Item(int points) {
            this.points = points;
        }

        public String id() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    /** Releve d'une Maison : score (0..100), points gagnes par sorte (le decor : 5 par sorte presente). */
    public record Report(int score, Map<Item, Integer> got) {
    }

    private record Cached(long at, Report report) {
    }

    public static final int HOMELESS = 20, KEEP = 1000, HEIGHT = 6;
    private static final Map<String, Cached> CACHE = new HashMap<>();

    private HabitantComfort() {
    }

    /** Confort d'un habitant : celui de la Maison de son lit, ou {@link #HOMELESS}. */
    public static int of(ServerLevel level, @Nullable BlockPos bed) {
        if (bed == null) {
            return HOMELESS;
        }
        Parcel p = fr.pioneers.society.village.parcel.ParcelData.get(level).at(bed);
        if (p == null || p.type() != ParcelType.HOUSE) {
            //un lit hors d'une Maison : la moitie des points du lit
            return HOMELESS + Item.BEDS.points / 2;
        }
        return report(level, p).score();
    }

    /** Releve d'une Maison (garde une heure de jeu par parcelle). */
    public static Report report(ServerLevel level, Parcel p) {
        String key = level.dimension().location() + "/" + p.id;
        long now = level.getGameTime();
        Cached c = CACHE.get(key);
        if (c != null && now >= c.at() && now - c.at() < KEEP) {
            return c.report();
        }
        Report r = scan(level, p);
        if (CACHE.size() > 512) {
            CACHE.clear();
        }
        CACHE.put(key, new Cached(now, r));
        return r;
    }

    /** Oublie le releve d'une Maison (meuble pose ou retire : relu tout de suite a l'ouverture de son ecran). */
    public static void forget(ServerLevel level, Parcel p) {
        CACHE.remove(level.dimension().location() + "/" + p.id);
    }

    static Report scan(ServerLevel level, Parcel p) {
        Map<Item, Integer> got = new java.util.EnumMap<>(Item.class);
        int y0 = Math.max(p.y0, p.base - 1), y1 = Math.min(p.y1, p.base + HEIGHT);
        BlockPos a = new BlockPos(p.x0, y0, p.z0), b = new BlockPos(p.x1, y1, p.z1);
        List<BlockPos> beds = new ArrayList<>();
        boolean light = false, seat = false, table = false, storage = false;
        java.util.Set<String> decor = new java.util.HashSet<>();
        if (fr.pioneers.core.block.ScanFilter.mayContain(level, a, b, HabitantComfort::interesting)) {
            for (BlockPos q : BlockPos.betweenClosed(a, b)) {
                BlockState s = level.getBlockState(q);
                if (s.isAir()) {
                    continue;
                }
                Block k = s.getBlock();
                if (k instanceof BedBlock && s.getValue(BedBlock.PART) == BedPart.HEAD) {
                    beds.add(q.immutable());
                } else if (s.getLightEmission(level, q) >= 10) {
                    light = true;
                }
                if (k instanceof fr.pioneers.building.home.furniture.ChairBlock || k instanceof StairBlock) {
                    seat = true;
                }
                String path = BuiltInRegistries.BLOCK.getKey(k).getPath();
                if (path.endsWith("_table") && !path.contains("crafting") && !path.contains("smithing") && !path.contains("fletching")
                    && !path.contains("cartography")) {
                    table = true;
                }
                if (k instanceof ChestBlock || k instanceof BarrelBlock || path.endsWith("_cabinet")) {
                    storage = true;
                }
                String d = decor(s);
                if (d != null) {
                    decor.add(d);
                }
            }
        }
        int beds_ = Math.max(beds.size(), p.beds);
        if (beds_ > 0) {
            got.put(Item.BEDS, Item.BEDS.points);
        }
        if (light) {
            got.put(Item.LIGHT, Item.LIGHT.points);
        }
        if (seat) {
            got.put(Item.SEAT, Item.SEAT.points);
        }
        if (table) {
            got.put(Item.TABLE, Item.TABLE.points);
        }
        if (storage) {
            got.put(Item.STORAGE, Item.STORAGE.points);
        }
        if (!beds.isEmpty() && roofed(level, beds)) {
            got.put(Item.ROOF, Item.ROOF.points);
        }
        if (!decor.isEmpty()) {
            got.put(Item.DECOR, Math.min(Item.DECOR.points, 5 * decor.size()));
        }
        if (beds_ > 0 && p.width() * p.depth() / beds_ >= 9) {
            got.put(Item.SPACE, Item.SPACE.points);
        }
        int score = 0;
        for (int v : got.values()) {
            score += v;
        }
        return new Report(Math.min(100, Math.max(HOMELESS, score)), got);
    }

    /** Un etat qui peut compter (premier tri par palette, {@code ScanFilter}). */
    static boolean interesting(BlockState s) {
        Block k = s.getBlock();
        return k instanceof BedBlock || k instanceof fr.pioneers.building.home.furniture.ChairBlock || k instanceof StairBlock
               || k instanceof ChestBlock || k instanceof BarrelBlock || decor(s) != null || s.getLightEmission() >= 10
               || BuiltInRegistries.BLOCK.getKey(k).getPath().endsWith("_table") || BuiltInRegistries.BLOCK.getKey(k).getPath().endsWith("_cabinet");
    }

    /** Sorte de decor d'un bloc, ou null. */
    @Nullable
    static String decor(BlockState s) {
        Block k = s.getBlock();
        if (s.is(BlockTags.WOOL_CARPETS)) {
            return "carpet";
        }
        if (k instanceof FlowerPotBlock && k != Blocks.FLOWER_POT) {
            return "flowers";
        }
        if (k instanceof BannerBlock || s.is(BlockTags.BANNERS)) {
            return "banner";
        }
        if (k == Blocks.BOOKSHELF || k == Blocks.CHISELED_BOOKSHELF) {
            return "books";
        }
        if (k instanceof CandleBlock) {
            return "candle";
        }
        return null;
    }

    /** Chaque lit a un toit : un bloc plein entre 1 et 5 blocs au-dessus de sa tete. */
    static boolean roofed(ServerLevel level, List<BlockPos> beds) {
        for (BlockPos bed : beds) {
            boolean roof = false;
            for (int dy = 1; dy <= 5 && !roof; dy++) {
                BlockPos q = bed.above(dy);
                roof = level.getBlockState(q).isFaceSturdy(level, q, net.minecraft.core.Direction.DOWN);
            }
            if (!roof) {
                return false;
            }
        }
        return true;
    }
}
