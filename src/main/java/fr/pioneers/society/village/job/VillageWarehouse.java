package fr.pioneers.society.village.job;

import fr.pioneers.logistics.warehouse.CounterTile;
import fr.pioneers.logistics.warehouse.CounterUnit;
import fr.pioneers.society.village.parcel.Parcel;
import fr.pioneers.society.village.parcel.ParcelData;
import fr.pioneers.society.village.parcel.ParcelType;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.items.IItemHandler;

/**
 * 1.1.0 (lot 5) : l'Entrepot du village (specification, Entrepot, Coursier et demandes). Le bloc metier Entrepot est pose dans une parcelle
 * qui contient au moins une interface d'ENTREE (depot : ce que le Coursier ramene part en colis vers les caisses) et une interface de SORTIE
 * (livraison : ses regles « garder N » sont tenues par le village) du reseau d'entrepot du mod : le village passe par le vrai systeme
 * d'entrepot (cordes, poulies, rotation), sans role de comptoir nouveau. Les demandes de chaque bloc metier (outil de rechange, fournitures
 * de la Mine, graines et nourriture de la Ferme) deviennent les regles « garder N » des interfaces de sortie ; le Coursier les porte.
 */
public final class VillageWarehouse {

    /** Charge du Coursier (cases de son inventaire), plus a la charrette du niveau 4. */
    public static final int LOAD = 4, LOAD_CART = 8;
    /** Ramassage : stockage rempli a plus de moitie, ou toutes les 2 heures de jeu. */
    public static final long PICKUP_EVERY = 2000;

    private VillageWarehouse() {
    }

    /** L'Entrepot du village de ce fondateur (le premier bloc Entrepot de ses parcelles), ou null. */
    @Nullable
    public static JobTile of(ServerLevel level, UUID village) {
        for (Parcel p : ParcelData.get(level).of(village)) {
            BlockPos jb = p.jobBlock();
            if (jb != null && level.isLoaded(jb) && level.getBlockEntity(jb) instanceof JobTile t && t.kind() == JobKind.VILLAGE_WAREHOUSE) {
                return t;
            }
        }
        return null;
    }

    /** Interfaces d'entree ou de sortie du reseau d'entrepot posees dans la parcelle. */
    public static List<CounterTile> interfaces(ServerLevel level, Parcel p, CounterTile.Role role) {
        List<CounterTile> out = new ArrayList<>();
        for (int cx = p.x0 >> 4; cx <= p.x1 >> 4; cx++) {
            for (int cz = p.z0 >> 4; cz <= p.z1 >> 4; cz++) {
                if (!level.hasChunk(cx, cz)) {
                    continue;
                }
                LevelChunk ch = level.getChunk(cx, cz);
                for (Map.Entry<BlockPos, BlockEntity> e : ch.getBlockEntities().entrySet()) {
                    if (p.contains(e.getKey()) && e.getValue() instanceof CounterTile c && c.role() == role) {
                        out.add(c);
                    }
                }
            }
        }
        return out;
    }

    @Nullable
    public static IItemHandler handler(CounterTile c) {
        return c.getCapability(ForgeCapabilities.ITEM_HANDLER, Direction.NORTH).orElse(null);
    }

    /** Ce que ce bloc metier demande a avoir dans son stockage (objet -> nombre). */
    public static Map<Item, Integer> needs(ServerLevel level, JobTile t) {
        return needs(level, t, true);
    }

    /**
     * Besoins d'un bloc metier ; {@code answering} : avec les entrees des recettes par lesquelles un artisan repond aux demandes du village
     * (lot 13 ; calculees sur les demandes de BASE du village, {@link Supply#openDemands} : aucune recursion).
     */
    static Map<Item, Integer> needs(ServerLevel level, JobTile t, boolean answering) {
        return needs(level, t, answering, null);
    }

    /**
     * {@code match} (lot 13) : recoit, pour une entree d'artisan donnee par une etiquette (planches, laines...), ce qui la remplit : un manque
     * se compte alors sur toutes ses sortes (des planches de sapin valent pour « des planches »).
     */
    static Map<Item, Integer> needs(ServerLevel level, JobTile t, boolean answering, @Nullable Map<Item, java.util.function.Predicate<ItemStack>> match) {
        Map<Item, Integer> n = new LinkedHashMap<>();
        JobKind k = t.kind();
        if (k == null) {
            return n;
        }
        Item spare = k.spareTool();
        if (spare != null) {
            n.put(spare, 1);
            //1.1.0 (lot 17) : tout outil que la case Outil accepte repond a la demande (une hache de bronze pour la hache de silex)
            if (match != null) {
                match.putIfAbsent(spare, k.tool);
            }
        }
        //1.1.0 (lot 20) : l'outil qui manque a un artisan pour ses recettes cochees
        if (k.bench != null) {
            for (int slot : JobTools.missing(level, t)) {
                Item it = JobTools.example(k, slot).getItem();
                n.put(it, 1);
                if (match != null) {
                    match.putIfAbsent(it, s -> JobTools.fits(k, slot, s));
                }
            }
        }
        switch (k) {
            case MINE -> {
                n.put(Items.LADDER, 8);
                n.put(Items.OAK_FENCE, 8);
                n.put(Items.LANTERN, 2);
            }
            case FARM -> {
                //1.1.0 (lot 10) : les graines des cultures de ses Champs
                for (Item seed : FarmActivity.crops(level, t)) {
                    n.merge(seed, 16, Math::max);
                }
            }
            case ANIMAL_PEN -> {
                //1.1.0 (lot 12) : nourriture des couples, cisailles, seaux et cadres selon les reglages de l'Enclos
                n.merge(Items.WHEAT, 16, Math::max);
                if (t.on("shear")) {
                    n.merge(Items.SHEARS, 1, Math::max);
                }
                if (t.on("milk")) {
                    n.merge(Items.BUCKET, 4, Math::max);
                }
            }
            case CONSTRUCTION_SITE -> {
                //1.1.0 (lot 16) : les premiers materiaux du devis (ordre des poses), une pile au plus chacun
                BuildSite site = SiteData.get(level).site(t.getBlockPos());
                if (site != null) {
                    site.needs().forEach((it, c) -> n.merge(it, c, Math::max));
                }
            }
            default -> {
                //1.1.0 (lot 6) : artisan : les entrees de chaque produit coche, pour 2 fabrications ; lot 13 : et des commandes « faire N »
                if (k.bench != null) {
                    for (fr.pioneers.tech.bronze.bench.BenchRecipe r : CraftActivity.recipes(level, k)) {
                        String id = r.getId().toString();
                        int batches = t.on(id) ? 2 : Math.min(2, t.make.getOrDefault(id, 0));
                        if (batches > 0) {
                            inputs(n, r, batches, match);
                        }
                    }
                    //1.1.0 (lot 13) : ce qu'il fait pour le village (une recette qui donne un objet demande) : ses entrees, pour 2 fabrications
                    if (answering && !t.settings.getBoolean("no_answer")) {
                        for (Map.Entry<Item, Integer> e : Supply.openDemands(level, Supply.village(level, t)).entrySet()) {
                            fr.pioneers.tech.bronze.bench.BenchRecipe r = CraftActivity.maker(level, k, e.getKey());
                            if (r != null && !t.on(r.getId().toString()) && t.make.getOrDefault(r.getId().toString(), 0) <= 0) {
                                int per = Math.max(1, r.result().getCount());
                                inputs(n, r, Math.min(2, (e.getValue() + per - 1) / per), match);
                            }
                        }
                    }
                }
            }
        }
        return n;
    }

    static void inputs(Map<Item, Integer> n, fr.pioneers.tech.bronze.bench.BenchRecipe r, int batches,
                       @Nullable Map<Item, java.util.function.Predicate<ItemStack>> match) {
        for (fr.pioneers.tech.bronze.bench.BenchRecipe.Counted in : r.ingredients()) {
            ItemStack[] opts = in.ingredient().getItems();
            if (opts.length > 0) {
                n.merge(opts[0].getItem(), in.count() * batches, Integer::sum);
                if (match != null && opts.length > 1) {
                    match.putIfAbsent(opts[0].getItem(), in.ingredient());
                }
            }
        }
    }

    /** Manques d'un bloc metier : ce que ses demandes reclament au-dela de son stockage. */
    public static Map<Item, Integer> deficits(ServerLevel level, JobTile t) {
        return deficits(level, t, true);
    }

    static Map<Item, Integer> deficits(ServerLevel level, JobTile t, boolean answering) {
        Map<Item, Integer> out = new LinkedHashMap<>();
        if (!t.hasStorage(level)) {
            return out;
        }
        Map<Item, java.util.function.Predicate<ItemStack>> match = new java.util.HashMap<>();
        for (Map.Entry<Item, Integer> e : needs(level, t, answering, match).entrySet()) {
            Item it = e.getKey();
            java.util.function.Predicate<ItemStack> m = match.get(it);
            int have = t.count(level, m != null ? m : s -> s.is(it));
            if (have < e.getValue()) {
                out.put(it, e.getValue() - have);
            }
        }
        return out;
    }

    /** Somme des manques de tous les blocs metier du village. */
    public static Map<Item, Integer> demands(ServerLevel level, UUID village) {
        Map<Item, Integer> out = new LinkedHashMap<>();
        for (Parcel p : ParcelData.get(level).of(village)) {
            BlockPos jb = p.jobBlock();
            if (jb != null && level.isLoaded(jb) && level.getBlockEntity(jb) instanceof JobTile t && t.kind() != JobKind.VILLAGE_WAREHOUSE) {
                deficits(level, t).forEach((it, n) -> out.merge(it, n, Integer::sum));
            }
        }
        return out;
    }

    /**
     * Tient les regles « garder N » des interfaces de sortie sur les demandes (6 regles par interface : les suivantes vont a la suivante) ;
     * une regle n'est reecrite que si sa valeur change (aucun envoi sans changement). Les commandes passent par {@link CounterUnit#request}.
     */
    public static void syncKeeps(List<CounterTile> outlets, Map<Item, Integer> demands) {
        if (outlets.isEmpty()) {
            return;
        }
        List<Map.Entry<Item, Integer>> list = new ArrayList<>(demands.entrySet());
        int i = 0;
        for (CounterTile o : outlets) {
            CounterUnit u = o.counter();
            Map<Item, Integer> want = new LinkedHashMap<>();
            for (int k = 0; k < CounterUnit.MAX_KEEPS && i < list.size(); k++, i++) {
                want.put(list.get(i).getKey(), Math.min(64, list.get(i).getValue()));
            }
            for (CounterUnit.Keep kp : new ArrayList<>(u.keeps())) {
                if (!want.containsKey(kp.proto.getItem()) && kp.proto.getTag() == null) {
                    u.keepSet(kp.proto, 0);
                }
            }
            for (Map.Entry<Item, Integer> e : want.entrySet()) {
                int cur = 0;
                for (CounterUnit.Keep kp : u.keeps()) {
                    if (kp.proto.is(e.getKey())) {
                        cur = kp.count;
                    }
                }
                if (cur != e.getValue()) {
                    u.keepSet(new ItemStack(e.getKey()), e.getValue());
                }
            }
        }
    }

    /** Objets d'un type tenus dans les cases d'une interface de sortie. */
    public static int held(CounterTile o, ItemStack proto) {
        return o.held(proto);
    }
}
