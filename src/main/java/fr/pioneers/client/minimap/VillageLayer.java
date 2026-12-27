package fr.pioneers.client.minimap;

import fr.pioneers.society.village.client.VillageMapData;
import fr.pioneers.society.village.parcel.ParcelType;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.ChunkPos;

/**
 * 1.1.0 (lot 11) : calque VILLAGE de la minimap et de la carte (specification phase 2, Plan du village) : contour des chunks du village,
 * parcelles en aplat de la couleur de leur type (rouge si invalide), blocs metier en pastille de la couleur de leur etat. Donnees : vue
 * legere du village ({@link VillageMapData}), demandee toutes les 10 s au plus tant que le calque est affiche.
 */
final class VillageLayer {

    record Rect(int x0, int z0, int x1, int z1, int fill, int line, Component name) {
    }

    record Edge(int x0, int z0, int x1, int z1) {
    }

    record Job(int x, int z, int state, Component text) {
    }

    /** Couleurs des etats (bon, attention, mauvais, information), comme les ecrans du village. */
    static final int[] STATE = {0xFF6FCF7F, 0xFFE8B84A, 0xFFE3735F, 0xFF6FA8DC};

    static List<Rect> parcels = List.of();
    static List<Edge> edges = List.of();
    static List<Job> jobs = List.of();
    static String dim = "";
    static String name = "";
    private static int seen = -1;

    private VillageLayer() {
    }

    static void refresh() {
        VillageMapData.light();
        if (VillageMapData.version() == seen) {
            return;
        }
        seen = VillageMapData.version();
        CompoundTag t = VillageMapData.view();
        if (t == null) {
            parcels = List.of();
            edges = List.of();
            jobs = List.of();
            dim = "";
            return;
        }
        dim = t.getString("dim");
        name = t.getString("name");
        LongOpenHashSet set = new LongOpenHashSet(t.getLongArray("chunks"));
        List<Edge> e = new ArrayList<>();
        for (long c : set) {
            int cx = ChunkPos.getX(c), cz = ChunkPos.getZ(c);
            int x0 = cx << 4, z0 = cz << 4, x1 = x0 + 16, z1 = z0 + 16;
            if (!set.contains(ChunkPos.asLong(cx, cz - 1))) {
                e.add(new Edge(x0, z0, x1, z0));
            }
            if (!set.contains(ChunkPos.asLong(cx, cz + 1))) {
                e.add(new Edge(x0, z1, x1, z1));
            }
            if (!set.contains(ChunkPos.asLong(cx - 1, cz))) {
                e.add(new Edge(x0, z0, x0, z1));
            }
            if (!set.contains(ChunkPos.asLong(cx + 1, cz))) {
                e.add(new Edge(x1, z0, x1, z1));
            }
        }
        List<Rect> r = new ArrayList<>();
        List<Job> j = new ArrayList<>();
        for (Tag p : t.getList("parcels", Tag.TAG_COMPOUND)) {
            CompoundTag c = (CompoundTag) p;
            int[] b = c.getIntArray("b");
            if (b.length < 4) {
                continue;
            }
            ParcelType type = ParcelType.byId(c.getString("type"));
            int rgb = c.contains("fault") ? 0xE04040 : type.color;
            Component nm = c.getString("name").isEmpty() ? Component.translatable("parcel.pioneers.type." + type.id())
                                                         : Component.literal(c.getString("name"));
            r.add(new Rect(b[0], b[1], b[2] + 1, b[3] + 1, 0x40000000 | rgb, 0xE0000000 | rgb, nm));
            if (c.contains("jp")) {
                BlockPos jp = NbtUtils.readBlockPos(c.getCompound("jp"));
                Component text = Component.translatable("block.pioneers." + c.getString("job")).append(" · ")
                      .append(Component.translatable("village.pioneers.map.level_short", c.getInt("lvl"))).append(" · ")
                      .append(Component.translatable("village.pioneers.map.workers", c.getInt("w"), c.getInt("mw")));
                j.add(new Job(jp.getX(), jp.getZ(), Math.max(0, Math.min(3, c.getByte("st"))), text));
            }
        }
        parcels = r;
        edges = e;
        jobs = j;
    }
}
