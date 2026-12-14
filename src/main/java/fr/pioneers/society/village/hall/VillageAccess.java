package fr.pioneers.society.village.hall;

import fr.pioneers.society.clan.Clan;
import fr.pioneers.society.clan.ClanApi;
import fr.pioneers.society.clan.Permission;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;

/**
 * 1.1.0 (lot 2) : DROITS dans un village de joueur (specification, section Nation et village) : le fondateur a tous les droits, le chef du
 * clan (representant) les memes ; les autres membres du clan selon les permissions de leur role {@link Permission#VILLAGE_BUILD} (construire,
 * ouvrir les conteneurs) et {@link Permission#VILLAGE_MANAGE} (regler blocs metier, parcelles, HDV). Hors du clan : rien.
 */
public final class VillageAccess {

    private VillageAccess() {
    }

    @Nullable
    private static Clan clan(MinecraftServer server, PlayerVillages.Village v, UUID player) {
        if (!ClanApi.enabled()) {
            return null;
        }
        Clan c = ClanApi.clanOf(server, v.founder);
        return c != null && c.members.containsKey(player) ? c : null;
    }

    public static boolean manage(MinecraftServer server, UUID player, PlayerVillages.Village v) {
        if (player.equals(v.founder)) {
            return true;
        }
        Clan c = clan(server, v, player);
        return c != null && (player.equals(c.representative) || c.can(player, Permission.VILLAGE_MANAGE));
    }

    public static boolean build(MinecraftServer server, UUID player, PlayerVillages.Village v) {
        if (manage(server, player, v)) {
            return true;
        }
        Clan c = clan(server, v, player);
        return c != null && c.can(player, Permission.VILLAGE_BUILD);
    }

    /**
     * Un joueur peut-il modifier ce bloc (dans un chunk de village) ? Vrai hors des villages ; dans un village : selon {@link #build}. Le
     * reste des regles de la nation (claims, guerres) reste celui de {@code ClanAccess}.
     */
    public static boolean canModify(Player player, Level level, BlockPos pos) {
        if (level.isClientSide || level.getServer() == null) {
            return true;
        }
        PlayerVillages.Village v = PlayerVillages.get(level.getServer()).at(level, pos);
        return v == null || build(level.getServer(), player.getUUID(), v);
    }

    /**
     * Le chunk peut-il appartenir au village de ce fondateur ? Clans actifs : le chunk est reclame par le clan du fondateur, ou il n'est pas
     * reclame et le fondateur n'a pas de clan (Solitaire pas encore fonde) ; clans coupes : toujours.
     */
    public static boolean nationChunk(MinecraftServer server, Level level, UUID founder, long chunk) {
        if (!ClanApi.enabled()) {
            return true;
        }
        BlockPos p = new BlockPos(ChunkPos.getX(chunk) << 4, 64, ChunkPos.getZ(chunk) << 4);
        Clan owner = ClanApi.owner(server, level, p);
        Clan mine = ClanApi.clanOf(server, founder);
        if (owner == null) {
            return mine == null;
        }
        return mine != null && owner.id.equals(mine.id);
    }

    /** Peut-il fonder un village dans sa nation (Solitaire, chef, ou permission de role) ? */
    public static boolean canFound(MinecraftServer server, UUID player) {
        if (!ClanApi.enabled()) {
            return true;
        }
        Clan c = ClanApi.clanOf(server, player);
        return c == null || c.solo || player.equals(c.representative) || c.can(player, Permission.VILLAGE_FOUND);
    }
}
