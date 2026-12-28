package fr.pioneers.society.village.hall;

import fr.pioneers.core.profile.RpActions;
import fr.pioneers.core.profile.RpNet;
import fr.pioneers.society.habitant.HabitantSchedule;
import fr.pioneers.society.village.parcel.Parcel;
import fr.pioneers.society.village.parcel.ParcelData;
import fr.pioneers.society.village.parcel.ParcelLogic;
import fr.pioneers.society.village.parcel.SurveyorCordItem;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;

/**
 * 1.1.0 (lot 2) : l'HOTEL DE VILLE cote serveur : fondation a la pose, suspension au retrait, ecran (vue complete envoyee au client) et
 * reglages (comportements par defaut, chunks du village, nom). Chaque demande du client est reverifiee ({@link VillageAccess}).
 */
public final class HallService {

    /** Rayon de la carte des chunks de l'ecran (15 x 15 chunks, centree sur le village). */
    public static final int GRID = 7;

    private HallService() {
    }

    public static void init() {
        RpNet.onServer(RpActions.HALL_EDIT, HallService::edit);
        RpNet.onServer(RpActions.PARCEL_REQUEST, (p, t) -> {
            if (p.level() instanceof ServerLevel sl) {
                SurveyorCordItem.push(sl, p);
            }
        });
    }

    private static void say(ServerPlayer p, String key, Object... args) {
        p.displayClientMessage(Component.translatable(key, args), false);
    }

    /** Pose de l'HDV : fonde le village (ou y rattache l'HDV d'un village suspendu). Faux = refus (le bloc est rendu). */
    public static boolean place(ServerLevel level, BlockPos pos, ServerPlayer player) {
        PlayerVillages data = PlayerVillages.get(level.getServer());
        long chunk = ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4);
        PlayerVillages.Village here = data.at(level, pos);
        PlayerVillages.Village mine = data.of(player.getUUID());
        if (here != null && here != mine) {
            say(player, "hall.pioneers.msg.other_village", here.displayName());
            return false;
        }
        if (mine != null) {
            if (mine.hall != null) {
                say(player, "hall.pioneers.msg.one_hall");
                return false;
            }
            //1.1.0 (lot 18) : juste a cote du village, il s'agrandit pour lui faire place
            if (mine.dim != level.dimension()
                || here == null && VillageClaims.cover(level, mine, pos.getX(), pos.getZ(), pos.getX(), pos.getZ(), player.getUUID()) != null) {
                say(player, "hall.pioneers.msg.inside_village");
                return false;
            }
            mine.hall = pos.immutable();
            data.setDirty();
            say(player, "hall.pioneers.msg.reopened", mine.displayName());
            return true;
        }
        if (!VillageAccess.canFound(level.getServer(), player.getUUID())) {
            say(player, "hall.pioneers.msg.no_right");
            return false;
        }
        //1.1.0 (lot 18) : un chunk libre est reclame pour le clan en meme temps ; un refus dit pourquoi
        String claim = VillageClaims.clanReason(level, player.getUUID(), chunk, player.getUUID(), 0);
        if (claim != null) {
            say(player, "parcel.pioneers.msg.refused", Component.translatable("parcel.pioneers.fault." + claim));
            return false;
        }
        boolean claimIt = !VillageAccess.nationChunk(level.getServer(), level, player.getUUID(), chunk);
        PlayerVillages.Village v = data.create(player.getUUID(), player.getGameProfile().getName(), level.dimension(), pos);
        if (claimIt) {
            VillageClaims.take(level, v, it.unimi.dsi.fastutil.longs.LongList.of(chunk));
        }
        VillageClaims.start(level, v, player.getUUID());
        v.log(HabitantSchedule.day(level.getDayTime()), "hall.pioneers.log.founded", player.getGameProfile().getName());
        say(player, "hall.pioneers.msg.founded", v.displayName(), v.chunks.size());
        return true;
    }

    public static void removed(ServerLevel level, BlockPos pos, UUID founder) {
        PlayerVillages data = PlayerVillages.get(level.getServer());
        PlayerVillages.Village v = data.of(founder);
        if (v != null && pos.equals(v.hall)) {
            v.hall = null;
            data.setDirty();
        }
    }

    /** Ouvre l'ecran du village pour ce joueur. */
    public static void open(ServerLevel level, ServerPlayer player, UUID founder) {
        PlayerVillages.Village v = PlayerVillages.get(level.getServer()).of(founder);
        if (v != null) {
            ParcelLogic.ensureHall(level, v);
            RpNet.send(player, RpActions.HALL_VIEW, view(level, player, v));
        }
    }

    static CompoundTag view(ServerLevel level, ServerPlayer player, PlayerVillages.Village v) {
        CompoundTag t = new CompoundTag();
        t.putUUID("founder", v.founder);
        t.putString("name", v.displayName());
        t.putString("founderName", v.founderName);
        t.putBoolean("manage", VillageAccess.manage(level.getServer(), player.getUUID(), v));
        t.putInt("chunks", v.chunks.size());
        t.put("settings", v.settings.save());
        //1.1.0 (lot 15) : rassemblement, alerte en cours
        t.putBoolean("gather", v.gatherUntil > level.getGameTime());
        t.putBoolean("alert", v.alertUntil > level.getGameTime());
        ListTag hs = new ListTag();
        int mood = 0;
        for (Map.Entry<UUID, CompoundTag> e : v.habitants.entrySet()) {
            hs.add(e.getValue().copy());
            mood += e.getValue().getInt("mood");
        }
        t.put("habitants", hs);
        t.putInt("mood", v.habitants.isEmpty() ? 0 : Math.round(mood / (float) v.habitants.size()));
        ListTag ps = new ListTag();
        for (Parcel p : ParcelData.get(level).of(v.founder)) {
            CompoundTag c = new CompoundTag();
            c.putInt("id", p.id);
            c.putString("type", p.type().id());
            c.putInt("w", p.width());
            c.putInt("d", p.depth());
            c.putInt("x", p.center().getX());
            c.putInt("z", p.center().getZ());
            String job = p.jobId();
            if (job != null) {
                c.putString("job", job);
            }
            String f = ParcelLogic.fault(level, p);
            if (f != null) {
                c.putString("fault", f);
            }
            ps.add(c);
        }
        t.put("parcels", ps);
        chunkMap(level, player, v, t);
        t.put("journal", v.journal.copy());
        //1.1.0 (lot 5) : Entrepot : stock du reseau (par une interface de sortie du village), demandes, commandes
        fr.pioneers.society.village.job.JobTile wh = fr.pioneers.society.village.job.VillageWarehouse.of(level, v.founder);
        if (wh != null) {
            CompoundTag w = new CompoundTag();
            Parcel b = wh.building(level);
            java.util.List<fr.pioneers.logistics.warehouse.CounterTile> outs = b == null ? java.util.List.of()
                  : fr.pioneers.society.village.job.VillageWarehouse.interfaces(level, b, fr.pioneers.logistics.warehouse.CounterTile.Role.OUTLET);
            ListTag stock = new ListTag();
            if (!outs.isEmpty()) {
                java.util.List<Map.Entry<net.minecraft.world.item.ItemStack, Long>> list = new java.util.ArrayList<>(outs.get(0).counter().contents().entrySet());
                list.sort((a, c2) -> Long.compare(c2.getValue(), a.getValue()));
                for (int i = 0; i < list.size() && i < 40; i++) {
                    CompoundTag e = list.get(i).getKey().copyWithCount(1).save(new CompoundTag());
                    e.putLong("n", list.get(i).getValue());
                    stock.add(e);
                }
            }
            w.put("stock", stock);
            ListTag ds = new ListTag();
            for (Map.Entry<net.minecraft.world.item.Item, Integer> e : fr.pioneers.society.village.job.VillageWarehouse.demands(level, v.founder).entrySet()) {
                CompoundTag d = new net.minecraft.world.item.ItemStack(e.getKey()).save(new CompoundTag());
                d.putInt("n", e.getValue());
                ds.add(d);
            }
            w.put("demands", ds);
            w.putInt("orders", wh.orders.size());
            w.putBoolean("linked", !outs.isEmpty());
            t.put("warehouse", w);
        }
        return t;
    }

    /**
     * 1.1.0 (lot 18) : carte des chunks, centree sur le village. {@code grid} : 0 = impossible (raison dans {@code why} : rang -> cle), 1 = a
     * prendre d'un clic, 2 = ce village, 3 = autre village, 4 = l'Hotel de ville, 5 = trop loin (libre, ne touche pas le village), 6 = ce village,
     * tenu par une parcelle ou l'Hotel de ville (ne se retire pas). {@code center} : chunk du milieu.
     */
    static void chunkMap(ServerLevel level, ServerPlayer player, PlayerVillages.Village v, CompoundTag t) {
        int cx = player.chunkPosition().x, cz = player.chunkPosition().z;
        if (!v.chunks.isEmpty()) {
            int x0 = Integer.MAX_VALUE, z0 = Integer.MAX_VALUE, x1 = Integer.MIN_VALUE, z1 = Integer.MIN_VALUE;
            for (long c : v.chunks) {
                x0 = Math.min(x0, ChunkPos.getX(c));
                z0 = Math.min(z0, ChunkPos.getZ(c));
                x1 = Math.max(x1, ChunkPos.getX(c));
                z1 = Math.max(z1, ChunkPos.getZ(c));
            }
            cx = Math.floorDiv(x0 + x1, 2);
            cz = Math.floorDiv(z0 + z1, 2);
        }
        int n = GRID * 2 + 1;
        byte[] grid = new byte[n * n];
        CompoundTag why = new CompoundTag();
        PlayerVillages data = PlayerVillages.get(level.getServer());
        long hall = v.hall == null ? Long.MIN_VALUE : ChunkPos.asLong(v.hall.getX() >> 4, v.hall.getZ() >> 4);
        for (int i = 0; i < grid.length; i++) {
            long ch = ChunkPos.asLong(cx + i % n - GRID, cz + i / n - GRID);
            PlayerVillages.Village o = data.atChunk(v.dim, ch);
            if (o == v) {
                grid[i] = (byte) (ch == hall ? 4 : VillageClaims.used(level, v, ch) ? 6 : 2);
            } else if (o != null) {
                grid[i] = 3;
                why.putString(String.valueOf(i), "claim_village");
            } else if (!VillageRules.canAdd(v.chunks, ch)) {
                grid[i] = 5;
            } else {
                String r = VillageClaims.reason(level, v, ch, player.getUUID(), 0);
                grid[i] = (byte) (r == null ? 1 : 0);
                if (r != null) {
                    why.putString(String.valueOf(i), r);
                }
            }
        }
        t.putByteArray("grid", grid);
        t.put("why", why);
        t.putInt("cx", cx);
        t.putInt("cz", cz);
        t.putInt("px", player.chunkPosition().x);
        t.putInt("pz", player.chunkPosition().z);
        t.putInt("maxChunks", VillageRules.MAX_CHUNKS);
    }

    /** Reglages venus de l'ecran : {@code op} = setting (key, delta), chunk (cx, cz), name (name). */
    static void edit(ServerPlayer player, CompoundTag t) {
        if (!(player.level() instanceof ServerLevel level) || !t.hasUUID("founder")) {
            return;
        }
        PlayerVillages data = PlayerVillages.get(level.getServer());
        PlayerVillages.Village v = data.of(t.getUUID("founder"));
        if (v != null && "open".equals(t.getString("op")) && VillageAccess.build(level.getServer(), player.getUUID(), v)) {
            open(level, player, v.founder);
            return;
        }
        if (v == null || v.dim != level.dimension() || !VillageAccess.manage(level.getServer(), player.getUUID(), v)) {
            return;
        }
        switch (t.getString("op")) {
            case "setting" -> {
                if (v.settings.apply(t.getString("key"), Math.max(-1, Math.min(1, t.getInt("delta"))))) {
                    data.setDirty();
                }
            }
            case "chunk" -> {
                long ch = ChunkPos.asLong(t.getInt("cx"), t.getInt("cz"));
                long hallChunk = v.hall == null ? Long.MIN_VALUE : ChunkPos.asLong(v.hall.getX() >> 4, v.hall.getZ() >> 4);
                if (v.chunks.contains(ch)) {
                    if (VillageClaims.used(level, v, ch)) {
                        say(player, "hall.pioneers.msg.chunk_parcel");
                    } else if (VillageRules.canRemove(v.chunks, ch, hallChunk)) {
                        data.removeChunk(v, ch);
                    } else {
                        say(player, "hall.pioneers.msg.chunk_keep");
                    }
                } else {
                    String r = VillageClaims.reason(level, v, ch, player.getUUID(), 0);
                    if (r == null && !VillageRules.canAdd(v.chunks, ch)) {
                        r = v.chunks.size() >= VillageRules.MAX_CHUNKS ? "claim_max" : "claim_far";
                    }
                    if (r != null) {
                        say(player, "parcel.pioneers.msg.refused", Component.translatable("parcel.pioneers.fault." + r));
                    } else {
                        VillageClaims.take(level, v, it.unimi.dsi.fastutil.longs.LongList.of(ch));
                    }
                }
            }
            case "order" -> {
                //1.1.0 (lot 5) : commande au village, livree en colis a la boite aux lettres de celui qui commande
                fr.pioneers.society.village.job.JobTile wh = fr.pioneers.society.village.job.VillageWarehouse.of(level, v.founder);
                net.minecraft.world.item.ItemStack proto = net.minecraft.world.item.ItemStack.of(t.getCompound("item"));
                if (wh != null && !proto.isEmpty() && wh.orders.size() < 8) {
                    int n = Math.max(1, Math.min(proto.getMaxStackSize(), t.getInt("count")));
                    wh.orders.add(new fr.pioneers.society.village.job.JobTile.Order(proto, n, player.getUUID()));
                    wh.setChanged();
                    say(player, "hall.pioneers.msg.ordered", n, proto.getHoverName());
                }
            }
            case "gather" -> {
                //1.1.0 (lot 15) : tout le monde a l'hotel de ville une minute
                v.gatherUntil = level.getGameTime() + 1200;
                v.alertUntil = 0;
                say(player, "hall.pioneers.msg.gather");
            }
            case "alert" -> {
                //1.1.0 (lot 15) : tout le monde a l'abri deux minutes (les Gardes restent dehors) ; encore : fin de l'alerte
                if (v.alertUntil > level.getGameTime()) {
                    v.alertUntil = 0;
                    say(player, "hall.pioneers.msg.alert_end");
                } else {
                    v.alertUntil = level.getGameTime() + 2400;
                    v.gatherUntil = 0;
                    say(player, "hall.pioneers.msg.alert");
                }
            }
            case "name" -> {
                String n = t.getString("name").trim();
                v.name = n.length() > 32 ? n.substring(0, 32) : n;
                data.setDirty();
            }
            default -> {
                return;
            }
        }
        RpNet.send(player, RpActions.HALL_VIEW, view(level, player, v));
    }
}
