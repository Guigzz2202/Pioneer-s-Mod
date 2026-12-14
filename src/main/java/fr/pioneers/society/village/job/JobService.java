package fr.pioneers.society.village.job;

import fr.pioneers.core.profile.RpActions;
import fr.pioneers.core.profile.RpNet;
import fr.pioneers.society.habitant.HabitantEntity;
import fr.pioneers.society.village.hall.PlayerVillages;
import fr.pioneers.society.village.hall.VillageAccess;
import fr.pioneers.society.village.parcel.Parcel;
import fr.pioneers.society.village.parcel.ParcelData;
import fr.pioneers.society.village.parcel.ParcelLogic;
import fr.pioneers.society.village.parcel.ParcelRules;
import fr.pioneers.society.village.parcel.ParcelType;
import java.util.List;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

/**
 * 1.1.0 (lot 3) : vue et reglages d'un bloc metier ({@code JOB_VIEW} 364 / {@code JOB_EDIT} 365), affectation des habitants (automatique
 * selon l'HDV, ou a la main depuis l'interface).
 */
public final class JobService {

    private JobService() {
    }

    static void init() {
        RpNet.onServer(RpActions.JOB_EDIT, JobService::edit);
    }

    public static void push(ServerLevel level, ServerPlayer player, JobTile t) {
        RpNet.send(player, RpActions.JOB_VIEW, view(level, t));
    }

    static CompoundTag view(ServerLevel level, JobTile t) {
        CompoundTag v = new CompoundTag();
        JobKind k = t.kind();
        v.put("pos", NbtUtils.writeBlockPos(t.getBlockPos()));
        v.putString("kind", k == null ? "" : k.id());
        int lvl = t.level();
        v.putInt("level", lvl);
        v.putInt("xp", t.xp);
        v.putInt("xpFrom", JobLevels.xpFor(lvl));
        v.putInt("xpTo", lvl >= JobLevels.MAX ? -1 : JobLevels.xpFor(lvl + 1));
        v.putInt("speed", JobLevels.speed(lvl));
        v.putInt("maxWorkers", t.maxWorkers());
        v.putString("status", t.status);
        ListTag ws = new ListTag();
        for (UUID u : t.workers) {
            CompoundTag c = new CompoundTag();
            c.putUUID("id", u);
            c.putString("name", t.names.getOrDefault(u, ""));
            ws.add(c);
        }
        v.put("workers", ws);
        ListTag ps = new ListTag();
        if (k != null) {
            for (JobKind.Product p : k.products) {
                CompoundTag c = new CompoundTag();
                c.putString("id", p.id);
                c.putBoolean("on", t.on(p.id));
                c.putInt("keep", t.keep(p.id));
                c.putInt("count", "herd".equals(p.id) ? -1 : t.count(level, p.match));
                ps.add(c);
            }
        }
        v.put("products", ps);
        if (k != null && k.bench != null) {
            //1.1.0 (lot 6) : produits d'artisan = recettes de l'etabli (coches d'abord) ; index = rang dans CraftActivity.recipes
            List<fr.pioneers.tech.bronze.bench.BenchRecipe> rs = CraftActivity.recipes(level, k);
            ListTag on = new ListTag(), off = new ListTag();
            for (int i = 0; i < rs.size(); i++) {
                fr.pioneers.tech.bronze.bench.BenchRecipe r = rs.get(i);
                String id = r.getId().toString();
                CompoundTag c = new CompoundTag();
                c.putInt("i", i);
                c.putString("item", net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(r.result().getItem()).toString());
                c.putByte("n", (byte) Math.min(127, r.result().getCount()));
                if (t.on(id)) {
                    c.putBoolean("on", true);
                    c.putInt("keep", t.keep(id));
                    c.putInt("count", t.count(level, s -> net.minecraft.world.item.ItemStack.isSameItemSameTags(s, r.result())));
                    on.add(c);
                } else {
                    off.add(c);
                }
            }
            on.addAll(off);
            v.put("crafts", on);
        }
        if (k == JobKind.VILLAGE_WAREHOUSE) {
            //1.1.0 (lot 5) : demandes du village et commandes en cours
            PlayerVillages.Village vil = PlayerVillages.get(level.getServer()).at(level, t.getBlockPos());
            ListTag ds = new ListTag();
            if (vil != null) {
                for (java.util.Map.Entry<net.minecraft.world.item.Item, Integer> e : VillageWarehouse.demands(level, vil.founder).entrySet()) {
                    CompoundTag c = new CompoundTag();
                    c.putString("item", net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(e.getKey()).toString());
                    c.putInt("n", e.getValue());
                    ds.add(c);
                }
            }
            v.put("demands", ds);
            v.putInt("orders", t.orders.size());
        }
        if (k == JobKind.MINE) {
            v.putInt("depth", t.depth);
            v.putInt("dug", t.cursor);
        }
        Parcel b = t.building(level);
        if (b != null) {
            v.put("building", parcel(level, b));
            ListTag works = new ListTag();
            List<Parcel> used = t.works(level, b);
            for (Parcel p : ParcelData.get(level).all()) {
                if (p.attached == b.id && p.type().work()) {
                    CompoundTag c = parcel(level, p);
                    c.putBoolean("used", used.contains(p));
                    works.add(c);
                }
            }
            v.put("works", works);
            v.putBoolean("storage", t.hasStorage(level));
        }
        return v;
    }

    static CompoundTag parcel(ServerLevel level, Parcel p) {
        CompoundTag c = new CompoundTag();
        c.putInt("id", p.id);
        c.putString("type", p.type().id());
        c.putInt("w", p.width());
        c.putInt("d", p.depth());
        c.putInt("up", p.y1 - p.base);
        c.putInt("down", p.base - p.y0);
        String f = ParcelLogic.fault(level, p);
        if (f != null) {
            c.putString("fault", f);
        }
        return c;
    }

    /** Reglages : {@code op} = product (id), keep (id, delta), free (id), hire, height (parcel, up, down). */
    static void edit(ServerPlayer player, CompoundTag t) {
        if (!(player.level() instanceof ServerLevel level) || !t.contains("pos")) {
            return;
        }
        BlockPos pos = NbtUtils.readBlockPos(t.getCompound("pos"));
        if (player.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) > 100 || !(level.getBlockEntity(pos) instanceof JobTile tile)) {
            return;
        }
        PlayerVillages.Village v = PlayerVillages.get(level.getServer()).at(level, pos);
        if (v != null && !VillageAccess.build(level.getServer(), player.getUUID(), v)) {
            return;
        }
        JobKind k = tile.kind();
        switch (t.getString("op")) {
            case "product" -> {
                if (k != null && k.product(t.getString("id")) != null) {
                    int[] p = tile.product(t.getString("id"));
                    p[0] = p[0] == 0 ? 1 : 0;
                }
            }
            case "keep" -> {
                if (k != null && k.product(t.getString("id")) != null) {
                    int[] p = tile.product(t.getString("id"));
                    p[1] = Math.max(0, Math.min(9999, p[1] + t.getInt("delta")));
                }
            }
            case "free" -> {
                if (t.hasUUID("id")) {
                    UUID id = t.getUUID("id");
                    tile.release(id);
                    Entity e = level.getEntity(id);
                    if (e instanceof HabitantEntity h && pos.equals(h.data().job)) {
                        unassign(h);
                    }
                }
            }
            case "hire" -> hire(level, tile, v);
            case "craft", "craftkeep" -> {
                if (k != null && k.bench != null) {
                    List<fr.pioneers.tech.bronze.bench.BenchRecipe> rs = CraftActivity.recipes(level, k);
                    int i = t.getInt("i");
                    if (i >= 0 && i < rs.size()) {
                        String id = rs.get(i).getId().toString();
                        int[] p = tile.product(id);
                        if ("craft".equals(t.getString("op"))) {
                            p[0] = p[0] == 0 ? 1 : 0;
                        } else {
                            p[1] = Math.max(0, Math.min(9999, p[1] + t.getInt("delta")));
                        }
                        if (p[0] == 0 && p[1] == 0) {
                            tile.products.remove(id);
                        }
                    }
                }
            }
            case "depth" -> {
                Parcel b = tile.building(level);
                int top = b == null ? 320 : b.base - 2;
                tile.depth = Math.max(MineActivity.MIN_DEPTH, Math.min(top, tile.depth + t.getInt("delta")));
            }
            case "height" -> {
                Parcel p = ParcelData.get(level).get(t.getInt("parcel"));
                Parcel b = tile.building(level);
                if (p != null && b != null && (p.id == b.id || p.attached == b.id)) {
                    ParcelType type = p.type();
                    int up = Math.max(0, Math.min(type.maxUp, p.y1 - p.base + t.getInt("up")));
                    int down = Math.max(0, Math.min(type.maxDown, p.base - p.y0 + t.getInt("down")));
                    if (up + down + 1 <= ParcelRules.MAX_HEIGHT && type != ParcelType.SHAFT) {
                        p.heights(up, down);
                        ParcelData.get(level).reindex(p);
                        ParcelData.get(level).setDirty();
                    }
                }
            }
            default -> {
                return;
            }
        }
        tile.setChanged();
        push(level, player, tile);
    }

    /** Embauche le sans-emploi du village le plus proche (interface). */
    static void hire(ServerLevel level, JobTile tile, @Nullable PlayerVillages.Village v) {
        if (v == null || tile.workers.size() >= tile.maxWorkers()) {
            return;
        }
        BlockPos pos = tile.getBlockPos();
        HabitantEntity best = null;
        double bd = Double.MAX_VALUE;
        for (HabitantEntity h : level.getEntitiesOfClass(HabitantEntity.class, new net.minecraft.world.phys.AABB(pos).inflate(96),
              h -> !h.isBaby() && v.founder.equals(h.data().village) && h.data().job == null)) {
            double d = h.distanceToSqr(pos.getX(), pos.getY(), pos.getZ());
            if (d < bd) {
                bd = d;
                best = h;
            }
        }
        if (best != null) {
            tile.assign(best);
        }
    }

    public static void unassign(HabitantEntity h) {
        h.data().job = null;
        h.data().jobKind = null;
        h.data().jobStatus = "";
        h.syncRole();
        h.bubble(0);
    }

    /** Affectation automatique (HDV) : premier bloc metier du village qui a une place. */
    public static boolean autoJob(ServerLevel level, HabitantEntity h) {
        if (h.data().village == null) {
            return false;
        }
        for (Parcel p : ParcelData.get(level).of(h.data().village)) {
            BlockPos jb = p.jobBlock();
            if (jb != null && level.isLoaded(jb) && level.getBlockEntity(jb) instanceof JobTile t && t.workers.size() < t.maxWorkers()
                && t.assign(h)) {
                return true;
            }
        }
        return false;
    }
}
