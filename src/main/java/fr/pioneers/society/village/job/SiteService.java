package fr.pioneers.society.village.job;

import fr.pioneers.core.network.PacketWorks;
import fr.pioneers.core.network.PiNetwork;
import fr.pioneers.core.profile.RpActions;
import fr.pioneers.core.profile.RpNet;
import fr.pioneers.logistics.robotics.works.WorksPlan;
import fr.pioneers.society.habitant.HabitantEntity;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.network.PacketDistributor;

/**
 * 1.1.0 (lot 16) : le Chantier cote joueur : un plan confie par le planificateur de travaux (mode chantier, {@link PacketWorks}), le plan
 * renvoye pour le modifier, la vue de l'ecran du bloc (etape, avancement, devis : reste a poser, au stockage, porte) et ses boutons
 * (Montrer, Reparer, Demolir, Abandonner).
 */
public final class SiteService {

    /** Couleur du contour d'un chantier montre au joueur. */
    static final int COLOR = 0xE8A040;

    private SiteService() {
    }

    static void init() {
        RpNet.onServer(RpActions.SITE_PLAN, (p, t) -> {
            if (!(p.level() instanceof ServerLevel level) || !t.contains("pos")) {
                return;
            }
            BlockPos pos = NbtUtils.readBlockPos(t.getCompound("pos"));
            if (!JobService.canUse(p, level, pos)) {
                return;
            }
            BuildSite s = SiteData.get(level).site(pos);
            PiNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> p), new PacketWorks.Data(PacketWorks.SITE, s == null ? new CompoundTag() : s.plan.save()));
        });
    }

    /** Plan confie au Chantier par le planificateur : verifications (droits, bloc, limites, protection du spawn), puis le chantier repart. */
    public static void submit(ServerPlayer player, BlockPos pos, WorksPlan plan, String name) {
        ServerLevel level = player.serverLevel();
        if (!JobService.canUse(player, level, pos) || !(level.getBlockEntity(pos) instanceof JobTile t) || t.kind() != JobKind.CONSTRUCTION_SITE) {
            return;
        }
        String fault = BuildSite.fault(plan, pos);
        if (fault != null) {
            player.displayClientMessage(Component.translatable("village.pioneers.site.fault." + fault), true);
            return;
        }
        BlockPos min = plan.min(), max = plan.max();
        if (min == null || max == null || !level.mayInteract(player, min) || !level.mayInteract(player, max)) {
            return;
        }
        String n = name == null ? "" : name.trim();
        if (n.length() > 48) {
            n = n.substring(0, 48).trim();
        }
        if (n.isEmpty()) {
            n = "?";
        }
        BuildSite s = SiteData.get(level).start(level, pos, plan, n);
        t.records.add(level, "site_started", Component.literal(s.name));
        t.setChanged();
        Supply.invalidate();
        player.displayClientMessage(Component.translatable("village.pioneers.site.msg.started", s.name), true);
        JobService.push(level, player, t);
    }

    /** Ce que portent les Batisseurs de ce Chantier (objet -> nombre). */
    static Map<Item, Integer> carried(ServerLevel level, JobTile t) {
        Map<Item, Integer> out = new HashMap<>();
        for (UUID w : t.workers) {
            if (level.getEntity(w) instanceof HabitantEntity h) {
                SimpleContainer inv = h.getInventory();
                for (int i = 0; i < inv.getContainerSize(); i++) {
                    ItemStack it = inv.getItem(i);
                    if (!it.isEmpty()) {
                        out.merge(it.getItem(), it.getCount(), Integer::sum);
                    }
                }
            }
        }
        return out;
    }

    /** Vue du chantier pour l'ecran du bloc. */
    static CompoundTag view(ServerLevel level, JobTile t) {
        CompoundTag c = new CompoundTag();
        c.putBoolean("debris", !t.settings.getBoolean("no_debris"));
        c.putBoolean("maintain", t.settings.getBoolean("maintain"));
        c.putBoolean("parcel", !t.settings.getBoolean("no_parcel"));
        BuildSite s = SiteData.get(level).site(t.getBlockPos());
        if (s == null) {
            return c;
        }
        c.putBoolean("has", true);
        c.putString("name", s.name);
        c.putBoolean("demolition", s.demolition);
        c.putString("phase", BuildSite.PHASES[s.phase]);
        c.putInt("pct", s.phase == BuildSite.SURVEYING ? s.surveyPct() : s.pct());
        c.putInt("placed", s.placed);
        c.putInt("removed", s.removed);
        c.putInt("toPlace", s.toPlace);
        c.putInt("toRemove", s.toRemove);
        c.putInt("blocked", s.blocked);
        int[] li = s.layerInfo();
        if (li != null) {
            c.putIntArray("layer", li);
        }
        AABB box = s.plan.bounds();
        if (box != null) {
            c.putIntArray("size", new int[]{(int) box.getXsize(), (int) box.getYsize(), (int) box.getZsize()});
        }
        c.putBoolean("waiting", s.waitUntil > level.getGameTime());
        if (s.missing != null) {
            c.putString("missing", BuiltInRegistries.ITEM.getKey(s.missing).toString());
        }
        Map<Item, Integer> carried = carried(level, t);
        ListTag bill = new ListTag();
        for (Map.Entry<Item, Integer> e : s.bill.entrySet()) {
            if (bill.size() >= 40) {
                break;
            }
            Item it = e.getKey();
            CompoundTag b = new CompoundTag();
            b.putString("item", BuiltInRegistries.ITEM.getKey(it).toString());
            b.putInt("n", e.getValue());
            b.putInt("have", t.count(level, x -> x.is(it)));
            b.putInt("carried", carried.getOrDefault(it, 0));
            bill.add(b);
        }
        c.put("bill", bill);
        c.putInt("kinds", s.bill.size());
        return c;
    }

    /** Boutons de l'ecran : Montrer, Reparer, Demolir, Abandonner. */
    static void op(ServerPlayer player, ServerLevel level, JobTile t, String op) {
        BlockPos pos = t.getBlockPos();
        SiteData data = SiteData.get(level);
        BuildSite s = data.site(pos);
        if (s == null) {
            return;
        }
        switch (op) {
            case "site_show" -> {
                AABB box = s.plan.bounds();
                if (box != null) {
                    CompoundTag c = new CompoundTag();
                    c.putIntArray("box", new int[]{(int) Math.floor(box.minX), (int) Math.floor(box.minY), (int) Math.floor(box.minZ),
                          (int) Math.floor(box.maxX) - 1, (int) Math.floor(box.maxY) - 1, (int) Math.floor(box.maxZ) - 1});
                    c.putInt("color", COLOR);
                    c.putInt("ticks", 600);
                    RpNet.send(player, RpActions.HIGHLIGHT, c);
                }
            }
            case "site_repair" -> {
                //verification : ce qui manque ou a ete defait sera repris
                s.resurvey();
                player.displayClientMessage(Component.translatable("village.pioneers.site.msg.repair", s.name), true);
            }
            case "site_demolish" -> {
                WorksPlan w = s.demolitionPlan();
                if (w.isEmpty()) {
                    return;
                }
                String n = s.name;
                BuildSite d = data.start(level, pos, w, n);
                d.demolition = true;
                t.records.add(level, "site_demolish", Component.literal(n));
                player.displayClientMessage(Component.translatable("village.pioneers.site.msg.demolish", n), true);
            }
            case "site_cancel" -> {
                data.remove(pos);
                t.records.add(level, "site_cancelled", Component.literal(s.name));
                player.displayClientMessage(Component.translatable("village.pioneers.site.msg.cancelled", s.name), true);
            }
            default -> {
                return;
            }
        }
        data.setDirty();
        Supply.invalidate();
    }
}
