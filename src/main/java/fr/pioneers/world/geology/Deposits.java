package fr.pioneers.world.geology;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import org.jetbrains.annotations.Nullable;

/**
 * Gisements virtuels : le monde est decoupe en regions de 8x8 chunks ; 7 sur 10 cachent un gisement de 3x3 ou 5x5 chunks, dont le type depend
 * du biome a son centre (lu dans la source de biomes, sans charger de chunk). Tout est tire de la graine du monde : meme resultat a chaque
 * appel, en jeu comme a la generation des affleurements.
 * <p>
 * 1.0.7 : les gisements deja entames d'un monde d'avant la 1.0.7 ({@link DepositData}) sont tires avec les listes de biomes d'avant
 * ({@link DepositType#legacyWeight}) : un gisement exploite garde son minerai. Recherches : {@link #nearest}, {@link #nearestTypes} (marteau de
 * prospecteur) et {@link #peek} (balayages larges du scanner de gisements, sans remplir le cache).
 */
public final class Deposits {

    public static final int REGION = 8;
    public static final float CHANCE = 0.7F;

    /** Un gisement : son type, son centre (chunk), son rayon (1 ou 2 chunks), sa region et sa reserve totale. */
    public record Deposit(DepositType type, int centerX, int centerZ, int radius, long region, int reserve) {

        public boolean contains(int chunkX, int chunkZ) {
            return Math.abs(chunkX - centerX) <= radius && Math.abs(chunkZ - centerZ) <= radius;
        }

        public int left(ServerLevel level) {
            return Math.max(0, reserve - DepositData.get(level).mined(region));
        }
    }

    private static final Deposit NONE = new Deposit(null, 0, 0, -1, 0, 0);
    private static final Map<ResourceKey<Level>, Map<Long, Deposit>> CACHE = new ConcurrentHashMap<>();
    /** 1.0.7 : regions entamees avant la 1.0.7, par dimension (tirees avec les listes d'avant). */
    private static final Map<ResourceKey<Level>, LongSet> LEGACY = new ConcurrentHashMap<>();

    private Deposits() {
    }

    static void clearCaches() {
        CACHE.clear();
    }

    /** 1.0.7 : regions tirees avec les listes d'avant la 1.0.7 dans cette dimension (lues par {@link DepositData}). */
    static void legacy(ResourceKey<Level> dimension, LongSet regions) {
        if (regions.isEmpty()) {
            LEGACY.remove(dimension);
        } else {
            LEGACY.put(dimension, new LongOpenHashSet(regions));
        }
        CACHE.remove(dimension);
    }

    static void forget(ResourceKey<Level> dimension) {
        LEGACY.remove(dimension);
        CACHE.remove(dimension);
    }

    private static boolean legacy(ServerLevel level, long key) {
        LongSet set = LEGACY.get(level.dimension());
        return set != null && set.contains(key);
    }

    public static long regionKey(int rx, int rz) {
        return ChunkPos.asLong(rx, rz);
    }

    /** Le gisement sous ce chunk, ou null. */
    @Nullable
    public static Deposit at(ServerLevel level, int chunkX, int chunkZ) {
        Deposit d = region(level, Math.floorDiv(chunkX, REGION), Math.floorDiv(chunkZ, REGION));
        return d != null && d.contains(chunkX, chunkZ) ? d : null;
    }

    @Nullable
    public static Deposit region(ServerLevel level, int rx, int rz) {
        Map<Long, Deposit> map = CACHE.computeIfAbsent(level.dimension(), k -> new ConcurrentHashMap<>());
        long key = regionKey(rx, rz);
        Deposit d = map.get(key);
        if (d == null) {
            d = compute(level, rx, rz, key, legacy(level, key));
            if (map.size() > 20_000) {
                map.clear();
            }
            map.put(key, d);
        }
        return d == NONE ? null : d;
    }

    /** Le gisement de cette region (ou null), lu dans le cache s'il y est, sinon calcule SANS l'y garder (balayages du scanner). */
    @Nullable
    public static Deposit peek(ServerLevel level, int rx, int rz) {
        long key = regionKey(rx, rz);
        Map<Long, Deposit> map = CACHE.get(level.dimension());
        Deposit d = map == null ? null : map.get(key);
        if (d == null) {
            d = compute(level, rx, rz, key, legacy(level, key));
        }
        return d == NONE ? null : d;
    }

    /** Le type qu'avait cette region avant la 1.0.7 (null : aucun gisement). */
    @Nullable
    public static DepositType legacyType(ServerLevel level, int rx, int rz) {
        Deposit d = compute(level, rx, rz, regionKey(rx, rz), true);
        return d == NONE ? null : d.type();
    }

    private static Deposit compute(ServerLevel level, int rx, int rz, long key, boolean legacy) {
        List<DepositType> types = DepositTypes.all();
        if (types.isEmpty()) {
            return NONE;
        }
        long seed = level.getSeed() ^ rx * 341_873_128_712L ^ rz * 132_897_987_541L ^ level.dimension().location().hashCode() * 0x9E3779B97F4A7C15L;
        Random r = new Random(seed);
        if (r.nextFloat() >= CHANCE) {
            return NONE;
        }
        int radius = 1 + r.nextInt(2);
        int cx = rx * REGION + radius + r.nextInt(REGION - 2 * radius);
        int cz = rz * REGION + radius + r.nextInt(REGION - 2 * radius);
        Holder<Biome> biome = level.getChunkSource().getGenerator().getBiomeSource().getNoiseBiome((cx << 2) + 2, 16, (cz << 2) + 2,
              level.getChunkSource().randomState().sampler());
        int total = 0;
        int[] weights = new int[types.size()];
        for (int i = 0; i < types.size(); i++) {
            DepositType t = types.get(i);
            weights[i] = t.dimension() != level.dimension() ? 0 : legacy ? t.legacyWeight(biome) : t.weight(biome);
            total += weights[i];
        }
        if (total == 0) {
            for (int i = 0; i < types.size(); i++) {
                DepositType t = types.get(i);
                weights[i] = t.dimension() == level.dimension() ? t.fallback() : 0;
                total += weights[i];
            }
        }
        if (total == 0) {
            return NONE;
        }
        int pick = r.nextInt(total);
        for (int i = 0; i < types.size(); i++) {
            pick -= weights[i];
            if (pick < 0) {
                DepositType t = types.get(i);
                int reserve = t.reserveMin() + r.nextInt(t.reserveMax() - t.reserveMin() + 1);
                return new Deposit(t, cx, cz, radius, key, reserve);
            }
        }
        return NONE;
    }

    /** Le gisement le plus proche (point le plus proche de ses chunks) dans un rayon de {@code blocks} ; null s'il n'y en a pas. */
    @Nullable
    public static Nearest nearest(ServerLevel level, BlockPos pos, int blocks) {
        List<Nearest> all = nearestTypes(level, pos, blocks, 1, false);
        return all.isEmpty() ? null : all.get(0);
    }

    /**
     * 1.0.7 : les gisements les plus proches dans un rayon de {@code blocks}, du plus proche au plus lointain, un par minerai, au plus
     * {@code count} ; {@code skipHere} ecarte celui qui est sous {@code pos}. Parcours par regions (une region = un gisement au plus).
     */
    public static List<Nearest> nearestTypes(ServerLevel level, BlockPos pos, int blocks, int count, boolean skipHere) {
        int span = REGION * 16;
        int r0x = Math.floorDiv(pos.getX() - blocks, span), r1x = Math.floorDiv(pos.getX() + blocks, span);
        int r0z = Math.floorDiv(pos.getZ() - blocks, span), r1z = Math.floorDiv(pos.getZ() + blocks, span);
        List<Nearest> found = new ArrayList<>();
        for (int rx = r0x; rx <= r1x; rx++) {
            for (int rz = r0z; rz <= r1z; rz++) {
                Deposit d = region(level, rx, rz);
                if (d == null || (skipHere && d.contains(pos.getX() >> 4, pos.getZ() >> 4))) {
                    continue;
                }
                Nearest n = distance(d, pos);
                if (n.distance() <= blocks) {
                    found.add(n);
                }
            }
        }
        found.sort(Comparator.comparingDouble(Nearest::distance));
        List<Nearest> out = new ArrayList<>();
        for (Nearest n : found) {
            if (out.size() >= count) {
                break;
            }
            if (out.stream().noneMatch(o -> o.deposit().type() == n.deposit().type())) {
                out.add(n);
            }
        }
        return out;
    }

    /** Distance de {@code pos} au point le plus proche des chunks du gisement (0 dessus). */
    public static Nearest distance(Deposit d, BlockPos pos) {
        int x0 = (d.centerX() - d.radius()) << 4, x1 = ((d.centerX() + d.radius()) << 4) + 15;
        int z0 = (d.centerZ() - d.radius()) << 4, z1 = ((d.centerZ() + d.radius()) << 4) + 15;
        int nx = Math.max(x0, Math.min(x1, pos.getX())), nz = Math.max(z0, Math.min(z1, pos.getZ()));
        double dx = nx - pos.getX(), dz = nz - pos.getZ();
        return new Nearest(d, nx, nz, Math.sqrt(dx * dx + dz * dz));
    }

    /** Centre du gisement (bloc du milieu de son chunk central). */
    public static BlockPos center(Deposit d, int y) {
        return new BlockPos((d.centerX() << 4) + 8, y, (d.centerZ() << 4) + 8);
    }

    public record Nearest(Deposit deposit, int x, int z, double distance) {
    }
}
