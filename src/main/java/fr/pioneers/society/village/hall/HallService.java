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

    /** Rayon de la carte des chunks de l'ecran (11 x 11 chunks). */
    public static final int GRID = 5;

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
            if (here == null || mine.dim != level.dimension()) {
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
        if (!VillageAccess.nationChunk(level.getServer(), level, player.getUUID(), chunk)) {
            say(player, "hall.pioneers.msg.not_nation");
            return false;
        }
        PlayerVillages.Village v = data.create(player.getUUID(), player.getGameProfile().getName(), level.dimension(), pos);
        v.log(HabitantSchedule.day(level.getDayTime()), "hall.pioneers.log.founded", player.getGameProfile().getName());
        say(player, "hall.pioneers.msg.founded", v.displayName());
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
        //carte des chunks : 0 hors nation, 1 nation libre, 2 ce village, 3 autre village, 4 chunk de l'HDV
        BlockPos c = v.hall != null ? v.hall : player.blockPosition();
        int cx = c.getX() >> 4, cz = c.getZ() >> 4;
        int n = GRID * 2 + 1;
        byte[] grid = new byte[n * n];
        PlayerVillages data = PlayerVillages.get(level.getServer());
        for (int dz = -GRID; dz <= GRID; dz++) {
            for (int dx = -GRID; dx <= GRID; dx++) {
                long ch = ChunkPos.asLong(cx + dx, cz + dz);
                PlayerVillages.Village o = data.atChunk(level.dimension(), ch);
                byte s;
                if (o == v) {
                    s = (byte) (v.hall != null && ch == ChunkPos.asLong(v.hall.getX() >> 4, v.hall.getZ() >> 4) ? 4 : 2);
                } else if (o != null) {
                    s = 3;
                } else {
                    s = (byte) (VillageAccess.nationChunk(level.getServer(), level, v.founder, ch) ? 1 : 0);
                }
                grid[(dz + GRID) * n + dx + GRID] = s;
            }
        }
        t.putByteArray("grid", grid);
        t.putLong("center", ChunkPos.asLong(cx, cz));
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

    /** Reglages venus de l'ecran : {@code op} = setting (key, delta), chunk (dx, dz), name (name). */
    static void edit(ServerPlayer player, CompoundTag t) {
        if (!(player.level() instanceof ServerLevel level) || !t.hasUUID("founder")) {
            return;
        }
        PlayerVillages data = PlayerVillages.get(level.getServer());
        PlayerVillages.Village v = data.of(t.getUUID("founder"));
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
                BlockPos c = v.hall != null ? v.hall : player.blockPosition();
                int dx = Math.max(-GRID, Math.min(GRID, t.getInt("dx"))), dz = Math.max(-GRID, Math.min(GRID, t.getInt("dz")));
                long ch = ChunkPos.asLong((c.getX() >> 4) + dx, (c.getZ() >> 4) + dz);
                long hallChunk = v.hall == null ? Long.MIN_VALUE : ChunkPos.asLong(v.hall.getX() >> 4, v.hall.getZ() >> 4);
                if (v.chunks.contains(ch)) {
                    if (VillageRules.canRemove(v.chunks, ch, hallChunk)) {
                        data.removeChunk(v, ch);
                    } else {
                        say(player, "hall.pioneers.msg.chunk_keep");
                    }
                } else if (data.atChunk(level.dimension(), ch) != null) {
                    say(player, "hall.pioneers.msg.chunk_taken");
                } else if (!VillageAccess.nationChunk(level.getServer(), level, v.founder, ch)) {
                    say(player, "hall.pioneers.msg.not_nation");
                } else if (!VillageRules.canAdd(v.chunks, ch)) {
                    say(player, "hall.pioneers.msg.chunk_adjacent");
                } else {
                    data.addChunk(v, ch);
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
