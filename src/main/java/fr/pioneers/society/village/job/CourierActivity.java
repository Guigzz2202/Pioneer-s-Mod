package fr.pioneers.society.village.job;

import fr.pioneers.logistics.warehouse.CounterTile;
import fr.pioneers.society.economy.mail.MailService;
import fr.pioneers.society.village.parcel.Parcel;
import fr.pioneers.society.village.parcel.ParcelData;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemHandlerHelper;

/**
 * 1.1.0 (lot 5) : le Coursier de l'Entrepot du village. Sa tournee, au plus proche et sans priorite (un stockage plein est servi d'abord) :
 * DEPOSER ce qu'il porte dans une interface d'entree ; LIVRER une pile qu'il porte au stockage de son bloc metier ; PRENDRE dans une
 * interface de sortie ce qu'un bloc metier demande (ou une commande, qui part en colis postal a la boite aux lettres du joueur) ; RAMASSER
 * les produits coches d'un bloc metier dont le stockage est rempli a plus de moitie (ou toutes les 2 heures), jamais ses entrees ni son
 * outil. Sa charge est son inventaire de villageois (4 piles, 8 au niveau 4).
 * <p>
 * 1.1.0 (lot 13) : les blocs metier BLOQUES sont servis d'abord ; un manque que l'Entrepot ne tient pas est pris directement chez le bloc
 * metier qui en a de trop (sans passer par l'Entrepot) ; ses produits ({@link Supply#outputs}) comprennent les recoltes des Champs et tout ce
 * que le bloc a produit cette semaine (oeufs, laine, lait de l'Enclos...).
 */
public final class CourierActivity implements Activity {

    static final CourierActivity INSTANCE = new CourierActivity();
    static final int GESTURE = 20;

    private CourierActivity() {
    }

    static int load(Ctx c) {
        return c.level() >= 4 ? VillageWarehouse.LOAD_CART : VillageWarehouse.LOAD;
    }

    static List<JobTile.Carry> carry(Ctx c) {
        List<JobTile.Carry> list = c.tile.carrying.computeIfAbsent(c.h.getUUID(), k -> new ArrayList<>());
        //charge sans destination connue (rechargement) : elle part au depot
        SimpleContainer inv = c.h.getInventory();
        int known = 0;
        for (JobTile.Carry x : list) {
            known += x.stack().isEmpty() ? 0 : 1;
        }
        if (known == 0 && !inv.isEmpty()) {
            for (int i = 0; i < inv.getContainerSize(); i++) {
                ItemStack s = inv.getItem(i);
                if (!s.isEmpty()) {
                    list.add(new JobTile.Carry(s.copy(), null, null));
                }
            }
            inv.clearContent();
        }
        return list;
    }

    @Override
    public @Nullable Task next(Ctx c) {
        if (c.h.data().village == null) {
            c.status = "invalid_parcel";
            return null;
        }
        if (VillageWarehouse.of(c.level, c.h.data().village) != c.tile) {
            c.status = "one_warehouse";
            return null;
        }
        List<CounterTile> inlets = VillageWarehouse.interfaces(c.level, c.building, CounterTile.Role.INLET);
        List<CounterTile> outlets = VillageWarehouse.interfaces(c.level, c.building, CounterTile.Role.OUTLET);
        if (inlets.isEmpty() || outlets.isEmpty()) {
            c.status = "no_interfaces";
            return null;
        }
        List<JobTile.Carry> carry = carry(c);
        //demandes du village (moins ce qui est deja en route) -> regles « garder N » des sorties
        Map<Item, Integer> demands = VillageWarehouse.demands(c.level, c.h.data().village);
        for (List<JobTile.Carry> other : c.tile.carrying.values()) {
            for (JobTile.Carry x : other) {
                if (x.dest() != null) {
                    demands.computeIfPresent(x.stack().getItem(), (k, v) -> v - x.stack().getCount() > 0 ? v - x.stack().getCount() : null);
                }
            }
        }
        VillageWarehouse.syncKeeps(outlets, demands);
        for (JobTile.Order o : c.tile.orders) {
            if (!o.requested && outlets.get(0).counter().request(o.proto, o.count)) {
                o.requested = true;
                c.tile.setChanged();
            }
        }
        //1. ce qu'il porte : deposer ou livrer (la destination la plus proche)
        if (!carry.isEmpty()) {
            JobTile.Carry x = carry.get(0);
            if (x.order() != null) {
                return new Task(c.h.blockPosition(), GESTURE, CourierActivity::post);
            }
            BlockPos dest = x.dest() != null ? x.dest() : inlets.get(0).getBlockPos();
            return new Task(dest, GESTURE, CourierActivity::unload);
        }
        //2. prendre a une sortie : commande prete, ou demande d'un bloc metier
        CounterTile out = null;
        for (CounterTile o : outlets) {
            for (JobTile.Order ord : c.tile.orders) {
                if (ord.requested && o.held(ord.proto) >= ord.count) {
                    out = o;
                }
            }
            if (out == null && !demands.isEmpty()) {
                for (Item it : demands.keySet()) {
                    if (o.held(new ItemStack(it)) > 0) {
                        out = o;
                    }
                }
            }
            if (out != null) {
                break;
            }
        }
        if (out != null) {
            return new Task(out.getBlockPos(), GESTURE, CourierActivity::take);
        }
        //2 bis. (lot 13) un manque que l'Entrepot ne tient pas : chez le bloc metier qui en a de trop, pour celui qui en manque
        if (!demands.isEmpty()) {
            List<JobTile> jobs = Supply.jobs(c.level, c.h.data().village);
            Map<JobTile, Map<Item, Integer>> cache = new java.util.HashMap<>();
            for (JobTile need : urgentFirst(jobs)) {
                if (need == c.tile) {
                    continue;
                }
                for (Item it : VillageWarehouse.deficits(c.level, need).keySet()) {
                    if (!demands.containsKey(it)) {
                        continue;
                    }
                    JobTile src = Supply.supplier(c.level, jobs, need, it, cache, c.now());
                    if (src != null && !c.tile.skipped(src.getBlockPos(), c.now())) {
                        return new Task(src.getBlockPos(), GESTURE, CourierActivity::transfer);
                    }
                }
            }
        }
        //3. ramasser les produits d'un bloc metier (plein a plus de moitie, ou tournee de 2 heures)
        JobTile best = null;
        double bd = Double.MAX_VALUE;
        for (Parcel p : ParcelData.get(c.level).of(c.h.data().village)) {
            BlockPos jb = p.jobBlock();
            if (jb == null || !c.level.isLoaded(jb) || !(c.level.getBlockEntity(jb) instanceof JobTile t) || t == c.tile || t.kind() == null) {
                continue;
            }
            long last = c.tile.lastPickup.getOrDefault(jb, Long.MIN_VALUE / 2);
            boolean due = c.now() - last >= VillageWarehouse.PICKUP_EVERY || "storage_full".equals(t.status) || fill(c, t) > 0.5;
            if (!due || products(c, t) == 0) {
                continue;
            }
            double d = jb.distSqr(c.h.blockPosition()) - ("storage_full".equals(t.status) ? 1e6 : 0);
            if (d < bd) {
                bd = d;
                best = t;
            }
        }
        if (best != null) {
            return new Task(best.getBlockPos(), GESTURE, CourierActivity::pickup);
        }
        c.status = demands.isEmpty() ? "nothing" : "waiting_stock";
        return null;
    }

    /** Remplissage du stockage d'un bloc metier (0..1). */
    static double fill(Ctx c, JobTile t) {
        int used = 0, slots = 0;
        for (IItemHandler hd : handlersOf(c, t)) {
            for (int i = 0; i < hd.getSlots(); i++) {
                slots++;
                if (!hd.getStackInSlot(i).isEmpty()) {
                    used++;
                }
            }
        }
        return slots == 0 ? 0 : used / (double) slots;
    }

    static List<IItemHandler> handlersOf(Ctx c, JobTile t) {
        return t.handlers(c.level);
    }

    /** Ce que le Coursier ramasse chez un bloc metier : ses produits ({@link Supply#outputs}, lot 13). */
    static List<java.util.function.Predicate<ItemStack>> outputs(Ctx c, JobTile t) {
        return List.of(Supply.outputs(c.level, t));
    }

    /** Nombre d'objets que le Coursier peut ramasser chez ce bloc metier (produits coches, hors ses demandes). */
    static int products(Ctx c, JobTile t) {
        Map<Item, Integer> keep = VillageWarehouse.needs(c.level, t);
        int n = 0;
        for (java.util.function.Predicate<ItemStack> m : outputs(c, t)) {
            n += t.count(c.level, s -> m.test(s) && !keep.containsKey(s.getItem()));
        }
        return n;
    }

    /** 1.1.0 (lot 13) : un bloc metier bloque (il attend quelque chose : graine, entree, outil...) passe avant les autres. */
    static boolean urgent(JobTile t) {
        return switch (t.status) {
            case "", "enough", "nothing", "waiting_stock", "fetching", "storage_full", "no_plan", "site_done", "site_wait" -> false;
            default -> !t.workers.isEmpty();
        };
    }

    static List<JobTile> urgentFirst(List<JobTile> jobs) {
        List<JobTile> out = new ArrayList<>(jobs.size());
        for (JobTile t : jobs) {
            if (urgent(t)) {
                out.add(t);
            }
        }
        for (JobTile t : jobs) {
            if (!urgent(t)) {
                out.add(t);
            }
        }
        return out;
    }

    /** 1.1.0 (lot 13) : chez un bloc metier qui en a de trop : ce qui manque aux autres (les bloques d'abord), dans la limite de sa charge. */
    static void transfer(Ctx c) {
        if (!(c.level.getBlockEntity(c.target) instanceof JobTile src) || src.kind() == null) {
            return;
        }
        List<JobTile.Carry> carry = carry(c);
        List<JobTile> jobs = Supply.jobs(c.level, c.h.data().village);
        Map<JobTile, Map<Item, Integer>> cache = new java.util.HashMap<>();
        boolean got = false;
        for (JobTile need : urgentFirst(jobs)) {
            if (need == src || need == c.tile || carry.size() >= load(c)) {
                continue;
            }
            for (Map.Entry<Item, Integer> e : VillageWarehouse.deficits(c.level, need).entrySet()) {
                if (carry.size() >= load(c)) {
                    break;
                }
                Item it = e.getKey();
                int want = Math.min(e.getValue() - Supply.carriedTo(c.tile, need.getBlockPos(), it), Supply.surplus(c.level, src, it, cache));
                if (want <= 0) {
                    continue;
                }
                ItemStack s = src.take(c.level, x -> x.is(it) && !x.isDamaged(), Math.min(want, it.getMaxStackSize()));
                if (!s.isEmpty()) {
                    carry.add(new JobTile.Carry(s, need.getBlockPos().immutable(), null));
                    cache.remove(src);
                    got = true;
                }
            }
        }
        if (got) {
            src.setChanged();
            c.tile.addXp(1);
            Supply.invalidate();
        } else {
            c.tile.skip.put(c.target.immutable(), c.now() + 600);
        }
    }

    static void pickup(Ctx c) {
        if (!(c.level.getBlockEntity(c.target) instanceof JobTile t) || t.kind() == null) {
            return;
        }
        c.tile.lastPickup.put(c.target.immutable(), c.now());
        List<JobTile.Carry> carry = carry(c);
        Map<Item, Integer> keep = VillageWarehouse.needs(c.level, t);
        for (java.util.function.Predicate<ItemStack> m : outputs(c, t)) {
            while (carry.size() < load(c)) {
                ItemStack got = t.take(c.level, s -> m.test(s) && !keep.containsKey(s.getItem()), 64);
                if (got.isEmpty()) {
                    break;
                }
                carry.add(new JobTile.Carry(got, null, null));
            }
        }
        if ("storage_full".equals(t.status)) {
            t.status = "";
            t.setChanged();
        }
        c.tile.addXp(1);
    }

    /** Prend a la sortie : d'abord une commande prete, sinon les demandes des blocs metier (au plus proche qui manque). */
    static void take(Ctx c) {
        if (!(c.level.getBlockEntity(c.target) instanceof CounterTile out)) {
            return;
        }
        IItemHandler hd = VillageWarehouse.handler(out);
        if (hd == null) {
            return;
        }
        List<JobTile.Carry> carry = carry(c);
        for (JobTile.Order o : new ArrayList<>(c.tile.orders)) {
            if (o.requested && out.held(o.proto) >= o.count && carry.size() < load(c)) {
                ItemStack got = extract(hd, o.proto, o.count);
                if (!got.isEmpty()) {
                    carry.add(new JobTile.Carry(got, null, o));
                    c.tile.orders.remove(o);
                    c.tile.setChanged();
                }
            }
        }
        //1.1.0 (lot 13) : les blocs metier bloques d'abord
        for (JobTile t : urgentFirst(Supply.jobs(c.level, c.h.data().village))) {
            BlockPos jb = t.getBlockPos();
            if (carry.size() >= load(c) || t == c.tile || t.kind() == JobKind.VILLAGE_WAREHOUSE) {
                continue;
            }
            for (Map.Entry<Item, Integer> e : VillageWarehouse.deficits(c.level, t).entrySet()) {
                if (carry.size() >= load(c)) {
                    break;
                }
                int already = 0;
                for (JobTile.Carry x : carry) {
                    if (jb.equals(x.dest()) && x.stack().is(e.getKey())) {
                        already += x.stack().getCount();
                    }
                }
                int want = e.getValue() - already;
                if (want > 0) {
                    ItemStack got = extract(hd, new ItemStack(e.getKey()), want);
                    if (!got.isEmpty()) {
                        carry.add(new JobTile.Carry(got, jb.immutable(), null));
                    }
                }
            }
        }
    }

    static ItemStack extract(IItemHandler hd, ItemStack proto, int n) {
        ItemStack got = ItemStack.EMPTY;
        for (int i = 0; i < hd.getSlots() && got.getCount() < n; i++) {
            ItemStack s = hd.getStackInSlot(i);
            if (!ItemStack.isSameItemSameTags(s, proto)) {
                continue;
            }
            ItemStack ex = hd.extractItem(i, Math.min(n - got.getCount(), proto.getMaxStackSize() - got.getCount()), false);
            if (got.isEmpty()) {
                got = ex;
            } else {
                got.grow(ex.getCount());
            }
        }
        return got;
    }

    /** Vide ce qu'il porte pour cette destination (interface d'entree ou stockage d'un bloc metier). */
    static void unload(Ctx c) {
        List<JobTile.Carry> carry = carry(c);
        List<JobTile.Carry> left = new ArrayList<>();
        for (JobTile.Carry x : carry) {
            ItemStack rest = x.stack();
            if (x.dest() != null && x.dest().equals(c.target) && c.level.getBlockEntity(c.target) instanceof JobTile t) {
                rest = t.store(c.level, rest);
            } else if (x.dest() == null && x.order() == null && c.level.getBlockEntity(c.target) instanceof CounterTile in) {
                IItemHandler hd = VillageWarehouse.handler(in);
                if (hd != null) {
                    rest = ItemHandlerHelper.insertItemStacked(hd, rest, false);
                }
            }
            if (!rest.isEmpty()) {
                left.add(new JobTile.Carry(rest, x.dest(), x.order()));
            }
        }
        if (left.size() == carry.size()) {
            //rien n'a pu partir (entree pleine, stockage plein) : la charge revient au depot plus tard
            c.status = "inlet_full";
            c.tile.skip.put(c.target.immutable(), c.now() + 600);
        }
        carry.clear();
        carry.addAll(left);
    }

    /** Une commande prete part en colis postal a la boite aux lettres du joueur. */
    static void post(Ctx c) {
        List<JobTile.Carry> carry = carry(c);
        for (JobTile.Carry x : new ArrayList<>(carry)) {
            if (x.order() != null) {
                MailService.deliver(c.level.getServer(), x.order().player, PackageItem.make(List.of(x.stack()), c.h.data().village));
                carry.remove(x);
            }
        }
    }
}
