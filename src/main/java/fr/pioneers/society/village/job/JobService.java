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
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.items.IItemHandler;

/**
 * 1.1.0 (lot 3) : vue et reglages d'un bloc metier ({@code JOB_VIEW} 364 / {@code JOB_EDIT} 365), affectation des habitants (automatique
 * selon l'HDV, ou a la main depuis l'interface). Lot 10 : ecran sans menu (ouvert au clic droit, ou a distance par {@code JOB_OPEN} depuis
 * le plan du village), etat en une phrase, liste « Ce qu'il faut », stock, demandes, journal ; case Outil remplie au clic droit avec l'outil.
 */
public final class JobService {

    /** Icone de chaque produit de recolte (ligne de l'onglet Production). */
    static final Map<String, Item> ICONS = Map.ofEntries(Map.entry("logs", Items.OAK_LOG), Map.entry("saplings", Items.OAK_SAPLING),
          Map.entry("fish", Items.COD), Map.entry("stone", Items.COBBLESTONE), Map.entry("gravel", Items.GRAVEL), Map.entry("sand", Items.SAND),
          Map.entry("clay", Items.CLAY_BALL), Map.entry("dirt", Items.DIRT), Map.entry("ore", Items.RAW_IRON), Map.entry("rock", Items.COBBLESTONE),
          Map.entry("herd", Items.WHEAT));

    private JobService() {
    }

    static void init() {
        RpNet.onServer(RpActions.JOB_EDIT, JobService::edit);
        RpNet.onServer(RpActions.JOB_OPEN, (p, t) -> {
            if (p.level() instanceof ServerLevel sl && t.contains("pos")) {
                open(p, sl, NbtUtils.readBlockPos(t.getCompound("pos")));
            }
        });
    }

    /** Le joueur peut-il regler ce bloc (droits sur le village, ou a portee hors de tout village) ? */
    public static boolean canUse(ServerPlayer p, ServerLevel level, BlockPos pos) {
        if (!level.isLoaded(pos)) {
            return false;
        }
        PlayerVillages.Village v = PlayerVillages.get(level.getServer()).at(level, pos);
        if (v != null) {
            return VillageAccess.build(level.getServer(), p.getUUID(), v);
        }
        return p.distanceToSqr(Vec3.atCenterOf(pos)) <= 100;
    }

    /** Ouvre l'ecran du bloc (clic droit, ou a distance depuis le plan). */
    public static void open(ServerPlayer p, ServerLevel level, BlockPos pos) {
        if (!(level.getBlockEntity(pos) instanceof JobTile t)) {
            return;
        }
        if (!canUse(p, level, pos)) {
            p.displayClientMessage(Component.translatable("parcel.pioneers.msg.no_right"), true);
            return;
        }
        CompoundTag v = view(level, t, p);
        v.putBoolean("open", true);
        RpNet.send(p, RpActions.JOB_VIEW, v);
    }

    public static void push(ServerLevel level, ServerPlayer player, JobTile t) {
        RpNet.send(player, RpActions.JOB_VIEW, view(level, t, player));
    }

    /** 1.1.0 (lot 13) : la vue, avec ce que CE joueur peut deposer de ce qui manque (bouton « Deposer »). */
    static CompoundTag view(ServerLevel level, JobTile t, @Nullable ServerPlayer p) {
        CompoundTag v = view(level, t);
        if (p != null && v.contains("needs")) {
            int can = 0;
            for (Map.Entry<Item, Integer> e : VillageWarehouse.deficits(level, t).entrySet()) {
                can += Math.min(e.getValue(), p.getInventory().countItem(e.getKey()));
            }
            v.putInt("canDeposit", can);
        }
        return v;
    }

    static CompoundTag view(ServerLevel level, JobTile t) {
        CompoundTag v = new CompoundTag();
        JobKind k = t.kind();
        t.records.roll(level);
        //1.1.0 (lot 18) : l'ecran dit l'etat de MAINTENANT : un coffre pose ou une parcelle tracee depuis le dernier essai de l'ouvrier
        t.rereadStorage();
        if ("no_storage".equals(t.status) && t.hasStorage(level) || "invalid_parcel".equals(t.status) && t.building(level) != null
            && ParcelLogic.fault(level, t.building(level)) == null) {
            t.status = "";
            t.setChanged();
        }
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
        v.putString("phrase", Component.Serializer.toJson(JobStatus.phrase(t)));
        v.putInt("phraseState", JobStatus.phraseState(t));
        v.putBoolean("usesTool", k != null && JobStatus.usesTool(k));
        //1.1.0 (lot 20) : les cases Outil : rang, contenu, outil d'exemple, manquante
        if (k != null) {
            List<Integer> miss = JobTools.missing(level, t);
            ListTag tools = new ListTag();
            for (int slot : JobTools.slots(level, k)) {
                CompoundTag x = new CompoundTag();
                x.putInt("slot", slot);
                x.putString("family", k.bench == null ? "" : JobTools.FAMILIES.get(slot).id());
                x.putBoolean("missing", miss.contains(slot));
                x.put("example", JobTools.example(k, slot).save(new CompoundTag()));
                if (!t.tool.getStackInSlot(slot).isEmpty()) {
                    x.put("tool", t.tool.getStackInSlot(slot).save(new CompoundTag()));
                }
                tools.add(x);
            }
            v.put("tools", tools);
        }
        ListTag cs = new ListTag();
        for (JobStatus.Check c : JobStatus.checks(level, t)) {
            CompoundTag x = new CompoundTag();
            x.putString("id", c.id());
            x.putByte("state", (byte) c.state());
            x.putString("label", Component.Serializer.toJson(c.label()));
            if (c.hint() != null) {
                x.putString("hint", Component.Serializer.toJson(c.hint()));
            }
            if (!c.icon().isEmpty()) {
                x.putString("icon", BuiltInRegistries.ITEM.getKey(c.icon().getItem()).toString());
            }
            String fix = JobStatus.fix(level, t, c);
            if (fix != null) {
                x.putString("fix", fix);
            }
            cs.add(x);
        }
        v.put("checks", cs);
        workers(level, t, v);
        products(level, t, k, v);
        if (k != null && k.bench != null) {
            //1.1.0 (lot 6) : produits d'artisan = recettes de l'etabli (coches d'abord) ; index = rang dans CraftActivity.recipes
            List<fr.pioneers.tech.bronze.bench.BenchRecipe> rs = CraftActivity.recipes(level, k);
            ListTag on = new ListTag(), off = new ListTag();
            for (int i = 0; i < rs.size(); i++) {
                fr.pioneers.tech.bronze.bench.BenchRecipe r = rs.get(i);
                String id = r.getId().toString();
                CompoundTag c = new CompoundTag();
                c.putInt("i", i);
                c.putString("item", BuiltInRegistries.ITEM.getKey(r.result().getItem()).toString());
                c.putByte("n", (byte) Math.min(127, r.result().getCount()));
                int mk = t.make.getOrDefault(id, 0);
                if (mk > 0) {
                    c.putInt("make", mk);
                }
                if (t.on(id) || mk > 0) {
                    c.putBoolean("on", t.on(id));
                    c.putInt("keep", t.keep(id));
                    c.putInt("count", t.count(level, s -> ItemStack.isSameItemSameTags(s, r.result())));
                    c.putInt("perDay", t.records.perDay(it -> it == r.result().getItem()));
                    on.add(c);
                } else {
                    off.add(c);
                }
            }
            on.addAll(off);
            v.put("crafts", on);
            v.putBoolean("answer", !t.settings.getBoolean("no_answer"));
        }
        if (k != null && k != JobKind.VILLAGE_WAREHOUSE) {
            v.putBoolean("fetch", !t.settings.getBoolean("no_fetch"));
        }
        if (k == JobKind.CONSTRUCTION_SITE) {
            //1.1.0 (lot 16) : le chantier (plan, etape, avancement, devis) et ses reglages
            v.put("site", SiteService.view(level, t));
        }
        if (k == JobKind.GUARD_POST) {
            //1.1.0 (lot 15) : mode de garde, garde de nuit
            String mode = t.settings.getString("guard");
            v.putString("guard", mode.isEmpty() ? GuardActivity.PATROL : mode);
            v.putBoolean("night", t.settings.getBoolean("night"));
        }
        if (k == JobKind.VILLAGE_WAREHOUSE) {
            //1.1.0 (lot 5) : demandes du village et commandes en cours
            PlayerVillages.Village vil = PlayerVillages.get(level.getServer()).at(level, t.getBlockPos());
            v.put("demands", items(vil == null ? Map.of() : VillageWarehouse.demands(level, vil.founder), 18));
            v.putInt("orders", t.orders.size());
            //1.1.0 (lot 13) : ce que porte chaque Coursier et pour qui ; commandes en cours (annulables)
            ListTag bags = new ListTag();
            for (Map.Entry<UUID, List<JobTile.Carry>> e : t.carrying.entrySet()) {
                for (JobTile.Carry x : e.getValue()) {
                    if (x.stack().isEmpty() || bags.size() >= 12) {
                        continue;
                    }
                    CompoundTag c = new CompoundTag();
                    c.putString("who", Component.Serializer.toJson(t.workerName(e.getKey())));
                    c.putString("item", BuiltInRegistries.ITEM.getKey(x.stack().getItem()).toString());
                    c.putInt("n", x.stack().getCount());
                    Component to = x.order() != null ? Component.translatable("job.pioneers.bag.to_player")
                                                     : x.dest() != null ? Supply.nameOf(level, x.dest()) : Component.translatable("job.pioneers.bag.to_warehouse");
                    c.putString("to", Component.Serializer.toJson(to));
                    bags.add(c);
                }
            }
            v.put("bags", bags);
            ListTag os = new ListTag();
            for (JobTile.Order o : t.orders) {
                CompoundTag c = new CompoundTag();
                c.putString("item", BuiltInRegistries.ITEM.getKey(o.proto.getItem()).toString());
                c.putInt("n", o.count);
                c.putBoolean("requested", o.requested);
                net.minecraft.world.entity.player.Player who = level.getServer().getPlayerList().getPlayer(o.player);
                c.putString("who", who == null ? "?" : who.getGameProfile().getName());
                os.add(c);
            }
            v.put("orderList", os);
        }
        if (k == JobKind.MINE) {
            v.putInt("depth", t.depth);
            v.putInt("dug", t.cursor);
            Parcel b = t.building(level);
            v.putInt("depthMax", b == null ? 320 : b.base - 2);
            v.putInt("depthMin", MineActivity.MIN_DEPTH);
            //1.1.0 (lot 13) : minerais du fond (chances) et minerai vise
            Parcel s = b == null ? null : t.works(level, b).stream().findFirst().orElse(null);
            if (s != null) {
                List<MineActivity.Ore> table = MineActivity.weighted(level, t, s, Math.max(MineActivity.MIN_DEPTH, Math.min(s.base - 2, t.depth)));
                int total = 0;
                for (MineActivity.Ore o : table) {
                    total += o.weight();
                }
                ListTag ores = new ListTag();
                Item target = MineActivity.target(t);
                int chance = MineActivity.oreChance(t.level());
                for (MineActivity.Ore o : table) {
                    CompoundTag c = new CompoundTag();
                    c.putString("item", BuiltInRegistries.ITEM.getKey(o.item()).toString());
                    c.putInt("pct", total == 0 ? 0 : Math.round(100F * o.weight() / total));
                    c.putInt("gesture", total == 0 ? 0 : Math.round(1F * chance * o.weight() / total));
                    c.putBoolean("target", o.item() == target);
                    ores.add(c);
                }
                v.put("ores", ores);
            }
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
            v.put("stock", stock(t.handlers(level)));
            //1.1.0 (lot 13) : manques et leur provenance (en route, Entrepot, bloc metier, fait au village, a apporter)
            ListTag ns = new ListTag();
            for (Supply.Need n : Supply.needs(level, t)) {
                CompoundTag c = new CompoundTag();
                c.putString("item", BuiltInRegistries.ITEM.getKey(n.item()).toString());
                c.putInt("n", n.missing());
                c.putString("where", n.where().id());
                if (n.from() != null) {
                    c.putString("from", Component.Serializer.toJson(Supply.nameOf(level, n.from())));
                }
                ns.add(c);
            }
            v.put("needs", ns);
            PlayerVillages.Village vil = PlayerVillages.get(level.getServer()).at(level, t.getBlockPos());
            v.putBoolean("warehouse", vil != null && VillageWarehouse.of(level, vil.founder) != null);
        }
        ListTag log = new ListTag();
        for (JobRecords.Entry e : t.records.log()) {
            CompoundTag c = new CompoundTag();
            c.putLong("d", e.day());
            c.putByte("h", (byte) e.hour());
            Object[] args = new Object[e.args().size()];
            for (int i = 0; i < args.length; i++) {
                Component a = Component.Serializer.fromJson(e.args().get(i));
                args[i] = a == null ? Component.literal("?") : a;
            }
            c.putString("text", Component.Serializer.toJson(Component.translatable("job.pioneers.log." + e.key(), args)));
            log.add(c);
        }
        v.put("journal", log);
        v.putLong("today", JobRecords.dayOf(level));
        return v;
    }

    private static void workers(ServerLevel level, JobTile t, CompoundTag v) {
        ListTag ws = new ListTag();
        for (UUID u : t.workers) {
            CompoundTag c = new CompoundTag();
            c.putUUID("id", u);
            c.putString("name", Component.Serializer.toJson(t.workerName(u)));
            if (level.getEntity(u) instanceof HabitantEntity h) {
                //1.1.0 (lot 11) : le nom de l'habitant charge (le nom garde au poste peut dater d'avant son identite)
                c.putString("name", Component.Serializer.toJson(h.getName()));
                c.putInt("mood", h.mood());
                Component doing = Component.translatable("habitant.pioneers.state." + h.data().state.id());
                if (!h.data().jobStatus.isEmpty()) {
                    doing = Component.translatable("job.pioneers.status." + h.data().jobStatus);
                }
                c.putString("doing", Component.Serializer.toJson(doing));
            } else {
                c.putInt("mood", -1);
            }
            ws.add(c);
        }
        v.put("workers", ws);
        PlayerVillages.Village vil = PlayerVillages.get(level.getServer()).at(level, t.getBlockPos());
        v.putInt("unemployed", vil == null ? 0 : unemployed(level, t.getBlockPos(), vil).size());
    }

    private static void products(ServerLevel level, JobTile t, @Nullable JobKind k, CompoundTag v) {
        ListTag ps = new ListTag();
        if (k == JobKind.ANIMAL_PEN) {
            //1.1.0 (lot 12) : l'Enclos : ses reglages (cocher) et son troupeau par espece (voulu, compte)
            v.put("pen", pen(level, t));
            v.put("products", ps);
            return;
        }
        if (k == JobKind.FARM) {
            //1.1.0 (lot 10) : une ligne par culture de ses Champs (choisie dans l'ecran du Champ)
            for (Item seed : FarmActivity.crops(level, t)) {
                Item prod = FarmActivity.produceOf(level, seed);
                CompoundTag c = new CompoundTag();
                String id = FarmActivity.cropId(seed);
                c.putString("id", id);
                c.putString("item", BuiltInRegistries.ITEM.getKey(prod).toString());
                c.putBoolean("on", t.on(id));
                c.putInt("keep", t.keep(id));
                c.putInt("count", t.count(level, s -> s.is(prod)));
                c.putInt("perDay", t.records.perDay(it -> it == prod));
                ps.add(c);
            }
        }
        if (k != null) {
            for (JobKind.Product p : k.products) {
                CompoundTag c = new CompoundTag();
                c.putString("id", p.id);
                c.putString("item", BuiltInRegistries.ITEM.getKey(ICONS.getOrDefault(p.id, Items.CHEST)).toString());
                c.putBoolean("on", t.on(p.id));
                c.putInt("keep", t.keep(p.id));
                boolean herd = "herd".equals(p.id);
                c.putInt("count", herd ? -1 : t.count(level, p.match));
                c.putInt("perDay", herd ? -1 : t.records.perDay(it -> p.match.test(new ItemStack(it))));
                ps.add(c);
            }
        }
        v.put("products", ps);
    }

    /** 1.1.0 (lot 12) : vue de l'Enclos : reglages et especes presentes (ou deja reglees). */
    public static CompoundTag pen(ServerLevel level, JobTile t) {
        CompoundTag out = new CompoundTag();
        ListTag flags = new ListTag();
        for (String f : PenActivity.FLAGS) {
            CompoundTag c = new CompoundTag();
            c.putString("id", f);
            c.putBoolean("on", t.on(f));
            flags.add(c);
        }
        out.put("flags", flags);
        ListTag herds = new ListTag();
        Parcel b = t.building(level);
        if (b != null) {
            for (Map.Entry<String, List<net.minecraft.world.entity.animal.Animal>> e : PenActivity.herds(level, b).entrySet()) {
                List<net.minecraft.world.entity.animal.Animal> g = e.getValue();
                CompoundTag c = new CompoundTag();
                String id = "herd:" + e.getKey();
                c.putString("id", id);
                c.putString("name", Component.Serializer.toJson(PenActivity.speciesName(g.get(0))));
                c.putString("icon", BuiltInRegistries.ITEM.getKey(PenActivity.speciesIcon(g.get(0)).getItem()).toString());
                int babies = 0, males = 0, females = 0;
                boolean sexed = false;
                for (net.minecraft.world.entity.animal.Animal a : g) {
                    if (a.isBaby()) {
                        babies++;
                    }
                    fr.pioneers.farm.animal.AnimalData d = fr.pioneers.farm.animal.AnimalSpecies.of(a) == null ? null : fr.pioneers.farm.animal.PiAnimals.get(a);
                    if (d != null && !a.isBaby()) {
                        sexed = true;
                        if (d.male) {
                            males++;
                        } else {
                            females++;
                        }
                    }
                }
                c.putInt("count", g.size());
                c.putInt("babies", babies);
                c.putInt("males", sexed ? males : -1);
                c.putInt("females", sexed ? females : -1);
                c.putBoolean("on", t.on(id));
                c.putInt("keep", t.keep(id));
                herds.add(c);
            }
        }
        out.put("herds", herds);
        out.putInt("shears", t.count(level, s -> s.is(Items.SHEARS)));
        out.putInt("buckets", t.count(level, s -> s.is(Items.BUCKET)));
        out.putInt("frames", t.count(level, s -> s.is(fr.pioneers.farm.device.PiFarmDevices.HIVE_FRAME.get())));
        return out;
    }

    /** Contenu du stockage, regroupe par objet (les 36 plus nombreux). */
    static ListTag stock(List<IItemHandler> hs) {
        Map<Item, Integer> m = new LinkedHashMap<>();
        for (IItemHandler h : hs) {
            for (int i = 0; i < h.getSlots(); i++) {
                ItemStack s = h.getStackInSlot(i);
                if (!s.isEmpty()) {
                    m.merge(s.getItem(), s.getCount(), Integer::sum);
                }
            }
        }
        List<Map.Entry<Item, Integer>> l = new ArrayList<>(m.entrySet());
        l.sort((a, b) -> Integer.compare(b.getValue(), a.getValue()));
        Map<Item, Integer> top = new LinkedHashMap<>();
        for (int i = 0; i < l.size() && i < 36; i++) {
            top.put(l.get(i).getKey(), l.get(i).getValue());
        }
        return items(top, 36);
    }

    static ListTag items(Map<Item, Integer> m, int max) {
        ListTag ds = new ListTag();
        for (Map.Entry<Item, Integer> e : m.entrySet()) {
            if (ds.size() >= max) {
                break;
            }
            CompoundTag c = new CompoundTag();
            c.putString("item", BuiltInRegistries.ITEM.getKey(e.getKey()).toString());
            c.putInt("n", e.getValue());
            ds.add(c);
        }
        return ds;
    }

    public static CompoundTag parcel(ServerLevel level, Parcel p) {
        CompoundTag c = new CompoundTag();
        c.putInt("id", p.id);
        c.putString("type", p.type().id());
        c.putString("name", p.name);
        c.putInt("w", p.width());
        c.putInt("d", p.depth());
        c.putInt("up", p.y1 - p.base);
        c.putInt("down", p.base - p.y0);
        c.putInt("maxUp", p.type().maxUp);
        c.putInt("maxDown", p.type().maxDown);
        String f = ParcelLogic.fault(level, p);
        if (f != null) {
            c.putString("fault", f);
        }
        if (p.type() == ParcelType.FIELD) {
            c.putString("crop", BuiltInRegistries.ITEM.getKey(FarmActivity.seedOf(p, 0)).toString());
            c.putString("produce", BuiltInRegistries.ITEM.getKey(FarmActivity.produceOf(level, FarmActivity.seedOf(p, 0))).toString());
            c.putBoolean("fallow", p.settings.getBoolean("fallow"));
        }
        return c;
    }

    private static boolean validProduct(@Nullable JobKind k, String id) {
        return k != null && (k.product(id) != null || k == JobKind.FARM && id.startsWith("crop:") || k == JobKind.ANIMAL_PEN && id.startsWith("herd:"));
    }

    /** Valeur absolue ({@code value}) ou relative ({@code delta}) d'un reglage. */
    private static int setOrAdd(CompoundTag t, int cur) {
        return t.contains("value") ? t.getInt("value") : cur + t.getInt("delta");
    }

    /**
     * Reglages : {@code op} = product (id), keep (id, value|delta), free (id), hire, craft (i), craftkeep (i, value|delta), depth
     * (value|delta), height (parcel, up, down), tool_take (slot), tool_put (slot, from).
     */
    public static void edit(ServerPlayer player, CompoundTag t) {
        if (!(player.level() instanceof ServerLevel level) || !t.contains("pos")) {
            return;
        }
        BlockPos pos = NbtUtils.readBlockPos(t.getCompound("pos"));
        if (!canUse(player, level, pos) || !(level.getBlockEntity(pos) instanceof JobTile tile)) {
            return;
        }
        PlayerVillages.Village v = PlayerVillages.get(level.getServer()).at(level, pos);
        JobKind k = tile.kind();
        switch (t.getString("op")) {
            case "product" -> {
                if (validProduct(k, t.getString("id"))) {
                    int[] p = tile.product(t.getString("id"));
                    p[0] = p[0] == 0 ? 1 : 0;
                }
            }
            case "keep" -> {
                if (validProduct(k, t.getString("id"))) {
                    int[] p = tile.product(t.getString("id"));
                    p[1] = Math.max(0, Math.min(9999, setOrAdd(t, p[1])));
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
                            p[1] = Math.max(0, Math.min(9999, setOrAdd(t, p[1])));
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
                tile.depth = Math.max(MineActivity.MIN_DEPTH, Math.min(top, setOrAdd(t, tile.depth)));
            }
            case "height" -> {
                Parcel p = ParcelData.get(level).get(t.getInt("parcel"));
                Parcel b = tile.building(level);
                if (p != null && b != null && (p.id == b.id || p.attached == b.id)) {
                    heights(level, p, t);
                }
            }
            case "deposit" -> {
                //1.1.0 (lot 13) : le joueur depose ce qui manque, depuis son inventaire
                int n = Supply.deposit(level, tile, player.getInventory());
                player.displayClientMessage(n > 0 ? Component.translatable("job.pioneers.msg.deposited", n)
                                                  : Component.translatable("job.pioneers.msg.deposit_none"), true);
            }
            case "make" -> {
                //1.1.0 (lot 13) : commande « faire N » d'un artisan (delta ; 0 = annuler)
                if (k != null && k.bench != null) {
                    List<fr.pioneers.tech.bronze.bench.BenchRecipe> rs = CraftActivity.recipes(level, k);
                    int i = t.getInt("i");
                    if (i >= 0 && i < rs.size()) {
                        String id = rs.get(i).getId().toString();
                        int cur = tile.make.getOrDefault(id, 0);
                        int next = t.getBoolean("clear") ? 0 : Math.max(0, Math.min(999, cur + t.getInt("delta")));
                        if (next > 0) {
                            tile.make.put(id, next);
                        } else {
                            tile.make.remove(id);
                        }
                        Supply.invalidate();
                    }
                }
            }
            case "setting" -> {
                //1.1.0 (lot 13) : reglages du bloc : repondre aux demandes (artisan), aller chercher ce qui manque
                String key = t.getString("key");
                if ("no_answer".equals(key) && k != null && k.bench != null || "no_fetch".equals(key) && k != JobKind.VILLAGE_WAREHOUSE
                    || "night".equals(key) && k == JobKind.GUARD_POST
                    || ("no_debris".equals(key) || "maintain".equals(key) || "no_parcel".equals(key)) && k == JobKind.CONSTRUCTION_SITE) {
                    tile.settings.putBoolean(key, !tile.settings.getBoolean(key));
                    Supply.invalidate();
                } else if ("guard".equals(key) && k == JobKind.GUARD_POST) {
                    String mode = t.getString("value");
                    if (GuardActivity.PATROL.equals(mode) || GuardActivity.VILLAGE.equals(mode) || GuardActivity.POST.equals(mode)) {
                        tile.settings.putString("guard", mode);
                    }
                }
            }
            case "ore" -> {
                //1.1.0 (lot 13) : minerai vise par la Mine (vide : tous)
                if (k == JobKind.MINE) {
                    String id = t.getString("item");
                    if (id.isEmpty() || id.equals(tile.settings.getString("ore"))) {
                        tile.settings.remove("ore");
                    } else if (ResourceLocation.tryParse(id) != null) {
                        tile.settings.putString("ore", id);
                    }
                }
            }
            case "order_cancel" -> {
                //1.1.0 (lot 13) : annule une commande en cours de l'Entrepot
                int i = t.getInt("i");
                if (k == JobKind.VILLAGE_WAREHOUSE && i >= 0 && i < tile.orders.size()) {
                    tile.orders.remove(i);
                }
            }
            case "copy" -> {
                //1.1.0 (lot 15) : reglages du bloc dans le presse-papiers du joueur
                CLIPBOARD.put(player.getUUID(), settingsOf(tile));
                player.displayClientMessage(Component.translatable("job.pioneers.msg.copied", tile.getBlockState().getBlock().getName()), true);
            }
            case "paste" -> {
                CompoundTag c = CLIPBOARD.get(player.getUUID());
                if (c == null || k == null || !k.id().equals(c.getString("kind"))) {
                    player.displayClientMessage(Component.translatable("job.pioneers.msg.paste_none"), true);
                    return;
                }
                paste(tile, c);
                Supply.invalidate();
                player.displayClientMessage(Component.translatable("job.pioneers.msg.pasted"), true);
            }
            case "site_show", "site_repair", "site_demolish", "site_cancel" -> {
                //1.1.0 (lot 16) : boutons du Chantier
                if (k == JobKind.CONSTRUCTION_SITE) {
                    SiteService.op(player, level, tile, t.getString("op"));
                }
            }
            case "trace" -> {
                //1.1.0 (lot 18) : bouton « Tracer la parcelle » (bloc pose hors de toute parcelle)
                if (k != null && ParcelData.get(level).at(pos) == null) {
                    ParcelLogic.placed(level, pos, k.id(), player);
                }
            }
            case "grow" -> {
                //1.1.0 (lot 18) : bouton « Agrandir jusqu'au coffre »
                BlockPos stray = tile.strayStorage(level);
                Parcel b = tile.building(level);
                PlayerVillages.Village own = b == null ? null : ParcelData.village(level, b);
                if (stray != null && own != null) {
                    fr.pioneers.society.village.parcel.ParcelService.growTo(player, level, own, b, stray);
                }
            }
            case "tool_take" -> {
                int slot = t.getInt("slot");
                if (slot >= 0 && slot < tile.tool.getSlots()) {
                    give(player, JobTools.put(tile, slot, ItemStack.EMPTY));
                }
            }
            case "tool_put" -> {
                //1.1.0 (lot 20) : un outil de l'inventaire du joueur va dans la case (celui qui y etait lui revient)
                int slot = t.getInt("slot"), from = t.getInt("from");
                if (k == null || from < 0 || from >= player.getInventory().getContainerSize() || !JobTools.slots(level, k).contains(slot)) {
                    return;
                }
                ItemStack held = player.getInventory().getItem(from);
                if (JobTools.fits(k, slot, held)) {
                    give(player, JobTools.put(tile, slot, held.split(1)));
                    level.playSound(null, pos, net.minecraft.sounds.SoundEvents.ITEM_FRAME_ADD_ITEM, net.minecraft.sounds.SoundSource.BLOCKS, 1, 1);
                }
            }
            default -> {
                return;
            }
        }
        tile.setChanged();
        push(level, player, tile);
    }

    /** Rend un objet au joueur (au sol si l'inventaire est plein). */
    public static void give(ServerPlayer player, ItemStack s) {
        if (!s.isEmpty() && !player.getInventory().add(s)) {
            player.drop(s, false);
        }
    }

    /** 1.1.0 (lot 15) : presse-papiers des reglages d'un bloc metier, par joueur (non sauve). */
    static final Map<UUID, CompoundTag> CLIPBOARD = new java.util.HashMap<>();

    /** Reglages d'un bloc metier : metier, produits coches et « garder N », reglages, fond de la Mine (pas les commandes « faire N »). */
    public static CompoundTag settingsOf(JobTile t) {
        CompoundTag c = new CompoundTag();
        c.putString("kind", t.kind() == null ? "" : t.kind().id());
        CompoundTag p = new CompoundTag();
        t.products.forEach(p::putIntArray);
        c.put("products", p);
        c.put("settings", t.settings.copy());
        c.putInt("depth", t.depth);
        return c;
    }

    public static void paste(JobTile t, CompoundTag c) {
        t.products.clear();
        CompoundTag p = c.getCompound("products");
        for (String key : p.getAllKeys()) {
            int[] v = p.getIntArray(key);
            if (v.length == 2) {
                t.products.put(key, v.clone());
            }
        }
        for (String key : t.settings.getAllKeys().toArray(new String[0])) {
            t.settings.remove(key);
        }
        CompoundTag s = c.getCompound("settings");
        for (String key : s.getAllKeys()) {
            net.minecraft.nbt.Tag v = s.get(key);
            if (v != null) {
                t.settings.put(key, v.copy());
            }
        }
        if (t.kind() == JobKind.MINE) {
            t.depth = c.getInt("depth");
        }
    }

    /** Hauteurs d'une parcelle ({@code up} / {@code down} absolus, ou deltas {@code dUp} / {@code dDown}), dans les bornes de son type. */
    public static void heights(ServerLevel level, Parcel p, CompoundTag t) {
        ParcelType type = p.type();
        if (type == ParcelType.SHAFT) {
            return;
        }
        int curUp = p.y1 - p.base, curDown = p.base - p.y0;
        int up = t.contains("up") ? t.getInt("up") : curUp + t.getInt("dUp");
        int down = t.contains("down") ? t.getInt("down") : curDown + t.getInt("dDown");
        up = Math.max(0, Math.min(type.maxUp, up));
        down = Math.max(0, Math.min(type.maxDown, down));
        if (up + down + 1 <= ParcelRules.MAX_HEIGHT) {
            p.heights(up, down);
            p.sized = true;
            p.auto = false;
            ParcelData.get(level).reindex(p);
            ParcelData.get(level).setDirty();
        }
    }

    /** Sans-emploi du village pres du bloc, du plus proche au plus loin. */
    static List<HabitantEntity> unemployed(ServerLevel level, BlockPos pos, PlayerVillages.Village v) {
        List<HabitantEntity> out = new ArrayList<>(level.getEntitiesOfClass(HabitantEntity.class, new net.minecraft.world.phys.AABB(pos).inflate(96),
              h -> !h.isBaby() && v.founder.equals(h.data().village) && h.data().job == null));
        out.sort((a, b) -> Double.compare(a.distanceToSqr(Vec3.atCenterOf(pos)), b.distanceToSqr(Vec3.atCenterOf(pos))));
        return out;
    }

    /** Embauche le sans-emploi du village le plus proche (interface). */
    static void hire(ServerLevel level, JobTile tile, @Nullable PlayerVillages.Village v) {
        if (v == null || tile.workers.size() >= tile.maxWorkers()) {
            return;
        }
        List<HabitantEntity> free = unemployed(level, tile.getBlockPos(), v);
        if (!free.isEmpty()) {
            tile.assign(free.get(0));
        }
    }

    public static void unassign(HabitantEntity h) {
        h.data().job = null;
        h.data().jobKind = null;
        h.data().jobStatus = "";
        h.syncRole();
        h.bubble(0);
        h.need(ItemStack.EMPTY);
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
