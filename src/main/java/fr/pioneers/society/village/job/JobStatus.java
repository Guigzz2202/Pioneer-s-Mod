package fr.pioneers.society.village.job;

import fr.pioneers.society.village.hall.HallBlocks;
import fr.pioneers.society.village.hall.PlayerVillages;
import fr.pioneers.society.village.parcel.Parcel;
import fr.pioneers.society.village.parcel.ParcelData;
import fr.pioneers.society.village.parcel.ParcelLogic;
import fr.pioneers.society.village.parcel.ParcelType;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.items.IItemHandler;

/**
 * 1.1.0 (lot 10) : ce que l'ecran d'un bloc metier dit d'abord (specification phase 2, Interfaces claires) : l'ETAT en une phrase, la liste
 * « Ce qu'il faut » (ouvriers, outil, stockage, parcelle, parcelles de travail, energie, entrepot), chaque ligne barree avec ce qu'il faut
 * faire, et l'objet qui manque (bulle au-dessus de l'habitant). Lecture seule : rien n'est change.
 */
public final class JobStatus {

    public static final int OK = 0, WARN = 1, BAD = 2, INFO = 3;

    /** Une ligne de la liste : identifiant, etat, libelle, conseil (si elle n'est pas bonne) et icone. */
    public record Check(String id, int state, Component label, @Nullable Component hint, ItemStack icon) {
    }

    private JobStatus() {
    }

    public static List<Check> checks(ServerLevel level, JobTile t) {
        List<Check> out = new ArrayList<>();
        JobKind k = t.kind();
        if (k == null) {
            return out;
        }
        int n = t.workers.size(), max = t.maxWorkers();
        out.add(new Check("workers", n == 0 ? BAD : OK, Component.translatable("job.pioneers.check.workers", n, max),
              n == 0 ? Component.translatable("job.pioneers.hint.workers") : null, ItemStack.EMPTY));
        if (usesTool(k)) {
            ItemStack tool = t.shownTool();
            List<Integer> miss = JobTools.missing(level, t);
            if (k.bench != null) {
                //1.1.0 (lot 20) : un artisan a une case par sorte d'outil ; seules celles de ses recettes cochees comptent
                if (miss.isEmpty()) {
                    out.add(new Check("tool", OK, Component.translatable(t.hasTool() ? "job.pioneers.check.tools" : "job.pioneers.check.tools_none_needed"),
                          null, ItemStack.EMPTY));
                } else {
                    boolean stored = true;
                    net.minecraft.network.chat.MutableComponent names = Component.empty();
                    for (int slot : miss) {
                        stored &= t.count(level, s -> JobTools.fits(k, slot, s)) > 0;
                        names.append(names.getSiblings().isEmpty() ? "" : ", ").append(Component.translatable("job.pioneers.family."
                                                                                                               + JobTools.FAMILIES.get(slot).id()));
                    }
                    out.add(new Check("tool", stored ? WARN : BAD, stored ? Component.translatable("job.pioneers.check.tool_spare")
                                                                          : Component.translatable("job.pioneers.check.tools_missing", names),
                          stored ? null : Component.translatable("job.pioneers.hint.tools"), JobTools.example(k, miss.get(0))));
                }
            } else if (!tool.isEmpty()) {
                int pct = tool.isDamageableItem() ? Math.round(100F * (tool.getMaxDamage() - tool.getDamageValue()) / tool.getMaxDamage()) : 100;
                out.add(new Check("tool", OK, Component.translatable("job.pioneers.check.tool", tool.getHoverName(), pct + " %"), null, tool.copy()));
            } else if (t.count(level, k.tool) > 0) {
                out.add(new Check("tool", WARN, Component.translatable("job.pioneers.check.tool_spare"), null, ItemStack.EMPTY));
            } else {
                ItemStack want = want(k);
                Component hint = Component.translatable("job.pioneers.hint.tool", want.getHoverName());
                out.add(new Check("tool", BAD, Component.translatable("job.pioneers.check.tool_none"), hint, want));
            }
        }
        Parcel b = t.building(level);
        if (b == null) {
            out.add(new Check("parcel", BAD, Component.translatable("job.pioneers.check.parcel_none"), Component.translatable("job.pioneers.hint.parcel_none"),
                  new ItemStack(HallBlocks.SURVEYOR_CORD.get())));
            return out;
        }
        String fault = ParcelLogic.fault(level, b);
        if (fault != null) {
            out.add(new Check("parcel", BAD, Component.translatable("job.pioneers.check.parcel_fault", Component.translatable("parcel.pioneers.fault." + fault)),
                  Component.translatable("job.pioneers.hint.parcel_fault"), new ItemStack(HallBlocks.SURVEYOR_CORD.get())));
        } else {
            out.add(new Check("parcel", OK, Component.translatable("job.pioneers.check.parcel", b.width(), b.depth()), null, ItemStack.EMPTY));
        }
        List<IItemHandler> hs = t.handlers(level);
        if (hs.isEmpty()) {
            out.add(new Check("storage", BAD, Component.translatable("job.pioneers.check.storage_none"), storageHint(level, t),
                  new ItemStack(Items.CHEST)));
        } else {
            int pct = fill(hs);
            if (pct >= 90) {
                out.add(new Check("storage", WARN, Component.translatable("job.pioneers.check.storage_full", pct + " %"),
                      Component.translatable("job.pioneers.hint.storage_full"), new ItemStack(Items.CHEST)));
            } else {
                out.add(new Check("storage", OK, Component.translatable("job.pioneers.check.storage", pct + " %"), null, ItemStack.EMPTY));
            }
            //1.1.0 (lot 13) : fournitures : ce qui manque (provenance et depot : onglet Stock)
            if (k != JobKind.VILLAGE_WAREHOUSE) {
                Map<Item, Integer> def = VillageWarehouse.deficits(level, t);
                if (def.isEmpty()) {
                    out.add(new Check("supplies", OK, Component.translatable("job.pioneers.check.supplies"), null, ItemStack.EMPTY));
                } else {
                    Item first = def.keySet().iterator().next();
                    out.add(new Check("supplies", WARN, Component.translatable("job.pioneers.check.supplies_missing", def.size()),
                          Component.translatable("job.pioneers.hint.supplies"), new ItemStack(first)));
                }
            }
        }
        if (k == JobKind.CONSTRUCTION_SITE) {
            //1.1.0 (lot 16) : le plan du Chantier
            BuildSite site = SiteData.get(level).site(t.getBlockPos());
            if (site == null) {
                out.add(new Check("plan", BAD, Component.translatable("job.pioneers.check.plan_none"), Component.translatable("job.pioneers.hint.plan"),
                      new ItemStack(Items.PAPER)));
            } else if (site.phase == BuildSite.DONE) {
                out.add(new Check("plan", OK, Component.translatable("job.pioneers.check.plan_done", site.name), null, ItemStack.EMPTY));
            } else {
                out.add(new Check("plan", OK, Component.translatable("job.pioneers.check.plan", site.name, site.pct() + " %"), null, ItemStack.EMPTY));
            }
        } else if (k.selfWork()) {
            //1.1.0 (lot 12) : l'Enclos : ses betes
            int beasts = 0;
            for (List<net.minecraft.world.entity.animal.Animal> g : PenActivity.herds(level, b).values()) {
                beasts += g.size();
            }
            out.add(new Check("animals", beasts == 0 ? BAD : OK, Component.translatable("job.pioneers.check.animals", beasts),
                  beasts == 0 ? Component.translatable("job.pioneers.hint.animals") : null, beasts == 0 ? new ItemStack(Items.LEAD) : ItemStack.EMPTY));
        } else if (!k.works.isEmpty()) {
            List<Parcel> ws = t.works(level, b);
            if (ws.isEmpty()) {
                out.add(new Check("works", BAD, Component.translatable("job.pioneers.check.works_none"),
                      Component.translatable("job.pioneers.hint.works", zones(k)), marker(k)));
            } else {
                out.add(new Check("works", OK, Component.translatable("job.pioneers.check.works", ws.size()), null, ItemStack.EMPTY));
            }
        }
        if (k.energy != JobEnergy.NONE) {
            boolean has = JobEnergy.has(level, t.getBlockPos(), k.energy);
            Component e = Component.translatable("job.pioneers.energy." + k.energy.id());
            out.add(new Check("energy", has ? OK : BAD, Component.translatable(has ? "job.pioneers.check.energy" : "job.pioneers.check.energy_none", e),
                  has ? null : Component.translatable("job.pioneers.status.no_energy_" + k.energy.id()), ItemStack.EMPTY));
        }
        if (k != JobKind.VILLAGE_WAREHOUSE) {
            PlayerVillages.Village v = PlayerVillages.get(level.getServer()).at(level, t.getBlockPos());
            boolean wh = v != null && VillageWarehouse.of(level, v.founder) != null;
            out.add(new Check("warehouse", INFO, Component.translatable(wh ? "job.pioneers.check.warehouse" : "job.pioneers.check.warehouse_none"),
                  wh ? null : Component.translatable("job.pioneers.hint.warehouse"), ItemStack.EMPTY));
        }
        return out;
    }

    /** 1.1.0 (lot 18) : un coffre juste hors de la parcelle est nomme avec sa position ; sinon : en poser un dedans. */
    private static Component storageHint(ServerLevel level, JobTile t) {
        net.minecraft.core.BlockPos stray = t.strayStorage(level);
        return stray == null ? Component.translatable("job.pioneers.hint.storage")
                             : Component.translatable("job.pioneers.hint.storage_near", stray.getX(), stray.getY(), stray.getZ());
    }

    /** 1.1.0 (lot 18) : geste propose par une ligne : tracer la parcelle, l'agrandir jusqu'au coffre ; null : aucun. */
    @javax.annotation.Nullable
    static String fix(ServerLevel level, JobTile t, Check c) {
        if (c.state() != BAD) {
            return null;
        }
        return switch (c.id()) {
            case "parcel" -> ParcelData.get(level).at(t.getBlockPos()) == null ? "trace" : null;
            case "storage" -> t.strayStorage(level) == null ? null : "grow";
            default -> null;
        };
    }

    /** Pourcentage de cases occupees du stockage. */
    public static int fill(List<IItemHandler> hs) {
        int used = 0, slots = 0;
        for (IItemHandler h : hs) {
            for (int i = 0; i < h.getSlots(); i++) {
                slots++;
                if (!h.getStackInSlot(i).isEmpty()) {
                    used++;
                }
            }
        }
        return slots == 0 ? 0 : Math.round(100F * used / slots);
    }

    static boolean usesTool(JobKind k) {
        return k.spareTool() != null || k.bench != null && k != JobKind.MILL;
    }

    /** Outil a montrer quand il manque (celui de rechange du metier). */
    static ItemStack want(JobKind k) {
        Item s = k.spareTool();
        return s == null ? ItemStack.EMPTY : new ItemStack(s);
    }

    /** Noms des blocs de zone que le metier accepte (« Champ, Enclos »). */
    static Component zones(JobKind k) {
        Component out = null;
        for (ParcelType p : List.of(ParcelType.FIELD, ParcelType.PEN, ParcelType.GROVE, ParcelType.QUARRY, ParcelType.FISHERY, ParcelType.SHAFT)) {
            if (!k.works.contains(p)) {
                continue;
            }
            Component n = Component.translatable("parcel.pioneers.type." + p.id());
            out = out == null ? n.copy() : out.copy().append(", ").append(n);
        }
        return out == null ? Component.empty() : out;
    }

    static ItemStack marker(JobKind k) {
        for (Map.Entry<String, fr.pioneers.core.registry.BlockEntry<ZoneBlock>> e : JobBlocks.ZONES.entrySet()) {
            if (k.works.contains(ParcelType.zone(e.getKey()))) {
                return new ItemStack(e.getValue().getBlock());
            }
        }
        return ItemStack.EMPTY;
    }

    /** Phrase d'etat du bloc : sans ouvrier, au travail, ou la raison de son arret. */
    public static Component phrase(JobTile t) {
        if (t.workers.isEmpty()) {
            return Component.translatable("job.pioneers.status.no_worker");
        }
        return Component.translatable("job.pioneers.status." + (t.status.isEmpty() ? "working" : t.status));
    }

    /** Gravite de l'etat : bon (au travail, assez de stock), attente (rien a faire), ou mauvais (il faut le joueur). */
    public static int phraseState(JobTile t) {
        if (t.workers.isEmpty()) {
            return WARN;
        }
        return switch (t.status) {
            case "", "enough", "fetching", "site_done" -> OK;
            case "nothing", "waiting_stock", "no_plan", "site_wait" -> WARN;
            default -> BAD;
        };
    }

    /**
     * L'arret demande-t-il le joueur (bulle « ! » avec l'objet qui manque) ? Pas « assez de stock », « rien a faire », « attend le stock » ni
     * un chantier fini (lot 16).
     */
    public static boolean blocking(String status) {
        return switch (status) {
            case "enough", "nothing", "waiting_stock", "site_done", "site_wait" -> false;
            default -> true;
        };
    }

    /**
     * L'objet qui manque pour une raison d'arret (bulle au-dessus de l'habitant) : l'outil du metier, un coffre, une echelle, la graine du
     * Champ, une entree d'artisan... Vide si rien de precis ne manque.
     */
    public static ItemStack need(ServerLevel level, JobTile t, String status) {
        JobKind k = t.kind();
        if (k == null) {
            return ItemStack.EMPTY;
        }
        return switch (status) {
            case "no_tool", "wrong_tool" -> {
                List<Integer> miss = JobTools.missing(level, t);
                yield miss.isEmpty() ? want(k) : JobTools.example(k, miss.get(0));
            }
            case "no_storage", "storage_full" -> new ItemStack(Items.CHEST);
            case "invalid_parcel" -> new ItemStack(HallBlocks.SURVEYOR_CORD.get());
            case "no_work_parcel" -> marker(k);
            case "no_ladder" -> new ItemStack(Items.LADDER);
            case "no_fence" -> new ItemStack(Items.OAK_FENCE);
            case "no_rock" -> new ItemStack(Items.COBBLESTONE);
            case "no_water", "dry_field" -> new ItemStack(Items.WATER_BUCKET);
            //1.1.0 (lot 12) : Enclos vide, nourriture du couple ; Bosquet sans pousse ; casiers sans appat ; Carriere a eclairer
            case "no_animals" -> new ItemStack(Items.LEAD);
            case "no_feed" -> new ItemStack(Items.WHEAT);
            case "no_sapling" -> new ItemStack(Items.OAK_SAPLING);
            case "no_bait" -> new ItemStack(fr.pioneers.farm.PiFishing.FISH_BAIT.get());
            case "no_torch" -> new ItemStack(Items.TORCH);
            case "no_seed" -> {
                Item seed = FarmActivity.missingSeed(level, t);
                yield new ItemStack(seed == null ? FarmActivity.defaultSeed() : seed);
            }
            //1.1.0 (lot 16) : Chantier sans plan (un plan s'y donne a l'ecran du bloc), materiau qui manque a la passe des poses
            case "no_plan" -> new ItemStack(Items.PAPER);
            case "site_materials" -> {
                BuildSite site = SiteData.get(level).site(t.getBlockPos());
                yield site == null || site.missing == null ? ItemStack.EMPTY : new ItemStack(site.missing);
            }
            case "no_input" -> {
                for (Map.Entry<Item, Integer> e : VillageWarehouse.deficits(level, t).entrySet()) {
                    yield new ItemStack(e.getKey());
                }
                yield ItemStack.EMPTY;
            }
            default -> ItemStack.EMPTY;
        };
    }
}
