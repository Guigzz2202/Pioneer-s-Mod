package fr.pioneers.society.village.hall;

import fr.pioneers.society.clan.Clan;
import fr.pioneers.society.clan.ClanApi;
import fr.pioneers.society.clan.Permission;
import fr.pioneers.society.clan.core.ClanClock;
import fr.pioneers.society.clan.territory.ClanTerritory;
import fr.pioneers.society.clan.territory.TerritoryRules;
import fr.pioneers.society.village.parcel.Parcel;
import fr.pioneers.society.village.parcel.ParcelData;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;

/**
 * 1.1.0 (lot 18, Guillaume : « le systeme de claim village n'est pas tres clair et assez bugge ») : un SEUL geste pour agrandir un village.
 * Prendre un chunk le reclame aussi pour le clan du fondateur quand il est libre (avant : reclamer pour le clan, puis l'ajouter au village).
 * Une parcelle ou un bloc pose au bord agrandit le village de lui-meme ({@link #cover}). Chaque refus dit sa raison ({@link #reason} : cles
 * {@code parcel.pioneers.fault.claim_*}).
 */
public final class VillageClaims {

    /** Chunks pris a la fondation : un carre de 3 x 3 autour de l'Hotel de ville (ceux qui sont libres). */
    public static final int START_RADIUS = 1;

    private VillageClaims() {
    }

    /**
     * Pourquoi ce chunk ne peut pas rejoindre le village (null : il peut, ou il y est deja), sans regarder s'il touche le village. {@code more} :
     * claims de clan deja prevus avec celui-ci (budget).
     */
    @Nullable
    public static String reason(ServerLevel level, PlayerVillages.Village v, long chunk, UUID actor, int more) {
        if (v.dim != level.dimension()) {
            return "claim_dim";
        }
        PlayerVillages.Village o = PlayerVillages.get(level.getServer()).atChunk(v.dim, chunk);
        if (o != null) {
            return o == v ? null : "claim_village";
        }
        return clanReason(level, v.founder, chunk, actor, more);
    }

    /** Raison venue du territoire des clans : chunk d'un autre clan, ou libre mais impossible a reclamer par celui du fondateur. */
    @Nullable
    static String clanReason(ServerLevel level, UUID founder, long chunk, UUID actor, int more) {
        if (VillageAccess.nationChunk(level.getServer(), level, founder, chunk)) {
            return null;
        }
        if (ClanApi.owner(level.getServer(), level, corner(chunk)) != null) {
            return "claim_clan";
        }
        Clan c = ClanApi.clanOf(level.getServer(), founder);
        if (c == null) {
            return null;
        }
        if (!actor.equals(c.representative) && !ClanTerritory.may(c, actor, Permission.CLAIM)) {
            return "claim_permission";
        }
        long now = ClanClock.now();
        TerritoryRules.Verdict verdict = ClanTerritory.check(level, c, chunk, now);
        if (verdict == TerritoryRules.Verdict.OK && c.claimCount() + more + 1 > ClanTerritory.budget(c, now)) {
            verdict = TerritoryRules.Verdict.BUDGET;
        }
        return switch (verdict) {
            case OK, OWN, OUTPOST -> null;
            case BUDGET -> "claim_budget";
            case NEAR_SPAWN -> "claim_spawn";
            case NEAR_BELL -> "claim_bell";
            case RUIN -> "claim_ruin";
            case TOUCHES_OTHER -> "claim_touches";
            case WAR -> "claim_war";
            default -> "claim_clan";
        };
    }

    static BlockPos corner(long chunk) {
        return new BlockPos(ChunkPos.getX(chunk) << 4, 64, ChunkPos.getZ(chunk) << 4);
    }

    /**
     * Chunks a prendre pour couvrir ce rectangle de blocs, de proche en proche depuis le village. {@code out} les recoit dans l'ordre ; rend la
     * raison d'un refus, ou null.
     */
    @Nullable
    public static String plan(ServerLevel level, PlayerVillages.Village v, int x0, int z0, int x1, int z1, UUID actor, LongList out) {
        LongOpenHashSet miss = new LongOpenHashSet();
        for (int cx = x0 >> 4; cx <= x1 >> 4; cx++) {
            for (int cz = z0 >> 4; cz <= z1 >> 4; cz++) {
                long c = ChunkPos.asLong(cx, cz);
                if (!v.chunks.contains(c)) {
                    miss.add(c);
                }
            }
        }
        if (miss.isEmpty()) {
            return null;
        }
        int clan = 0;
        for (long c : miss) {
            String r = reason(level, v, c, actor, clan);
            if (r != null) {
                return r;
            }
            if (!VillageAccess.nationChunk(level.getServer(), level, v.founder, c)) {
                clan++;
            }
        }
        if (v.chunks.size() + miss.size() > VillageRules.MAX_CHUNKS) {
            return "claim_max";
        }
        LongOpenHashSet all = new LongOpenHashSet(v.chunks);
        boolean moved = true;
        while (!miss.isEmpty() && moved) {
            moved = false;
            for (long c : miss.toLongArray()) {
                if (VillageRules.canAdd(all, c)) {
                    all.add(c);
                    miss.remove(c);
                    out.add(c);
                    moved = true;
                }
            }
        }
        return miss.isEmpty() ? null : "claim_far";
    }

    /** Prend ces chunks (verifies par {@link #plan} ou {@link #reason}) : au clan du fondateur s'ils sont libres, puis au village. */
    public static void take(ServerLevel level, PlayerVillages.Village v, LongList chunks) {
        PlayerVillages data = PlayerVillages.get(level.getServer());
        for (int i = 0; i < chunks.size(); i++) {
            long c = chunks.getLong(i);
            if (!VillageAccess.nationChunk(level.getServer(), level, v.founder, c)) {
                Clan clan = ClanApi.clanOf(level.getServer(), v.founder);
                if (clan != null) {
                    ClanTerritory.put(level.getServer(), clan, ClanApi.dim(level), c, new Clan.Claim());
                }
            }
            data.addChunk(v, c);
        }
    }

    /** Agrandit le village pour couvrir ce rectangle ; rend la raison d'un refus (rien n'est alors pris), ou null. */
    @Nullable
    public static String cover(ServerLevel level, PlayerVillages.Village v, int x0, int z0, int x1, int z1, UUID actor) {
        LongList add = new LongArrayList();
        String r = plan(level, v, x0, z0, x1, z1, actor, add);
        if (r == null) {
            take(level, v, add);
        }
        return r;
    }

    /** Fondation : les huit chunks autour de l'Hotel de ville rejoignent le village quand ils le peuvent (sans rien dire sinon). */
    static void start(ServerLevel level, PlayerVillages.Village v, UUID actor) {
        int cx = v.hall.getX() >> 4, cz = v.hall.getZ() >> 4;
        //les quatre voisins d'abord : les coins les touchent
        for (int pass = 0; pass < 2; pass++) {
            for (int dx = -START_RADIUS; dx <= START_RADIUS; dx++) {
                for (int dz = -START_RADIUS; dz <= START_RADIUS; dz++) {
                    long c = ChunkPos.asLong(cx + dx, cz + dz);
                    if ((dx != 0 && dz != 0) == (pass == 1) && VillageRules.canAdd(v.chunks, c) && reason(level, v, c, actor, 0) == null) {
                        take(level, v, LongList.of(c));
                    }
                }
            }
        }
    }

    /** Une parcelle du village couvre-t-elle ce chunk (on ne le retire pas alors) ? */
    public static boolean used(ServerLevel level, PlayerVillages.Village v, long chunk) {
        int x = ChunkPos.getX(chunk) << 4, z = ChunkPos.getZ(chunk) << 4;
        for (Parcel p : ParcelData.get(level).of(v.founder)) {
            if (p.x0 <= x + 15 && p.x1 >= x && p.z0 <= z + 15 && p.z1 >= z) {
                return true;
            }
        }
        return false;
    }

    /**
     * Village que ce joueur gere et dont il s'agit ici : celui du bloc, sinon le sien, sinon un village gere qui touche ce chunk. Null : aucun
     * (ou celui d'un autre : voir {@link PlayerVillages#at}).
     */
    @Nullable
    public static PlayerVillages.Village here(ServerLevel level, BlockPos pos, UUID player) {
        PlayerVillages data = PlayerVillages.get(level.getServer());
        PlayerVillages.Village v = data.at(level, pos);
        if (v != null) {
            return VillageAccess.manage(level.getServer(), player, v) ? v : null;
        }
        PlayerVillages.Village mine = data.of(player);
        long c = ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4);
        if (mine != null && mine.dim == level.dimension()) {
            return mine;
        }
        for (PlayerVillages.Village o : data.all()) {
            if (o.dim == level.dimension() && VillageRules.canAdd(o.chunks, c) && VillageAccess.manage(level.getServer(), player, o)) {
                return o;
            }
        }
        return null;
    }
}
