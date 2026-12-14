package fr.pioneers.society.village.job;

import fr.pioneers.society.habitant.HabitantRole;
import fr.pioneers.society.village.parcel.ParcelType;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Predicate;
import javax.annotation.Nullable;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * 1.1.0 (lot 3) : les metiers primaires (specification, Catalogue des metiers) : bloc metier, role de l'habitant, parcelles de travail
 * acceptees, outil de la case Outil et produits que le joueur coche (avec leur « garder N »).
 */
public enum JobKind {
    LUMBER_CAMP(HabitantRole.LUMBERJACK, Set.of(ParcelType.GROVE), s -> s.is(ItemTags.AXES), List.of(
          new Product("logs", s -> s.is(ItemTags.LOGS)), new Product("saplings", s -> s.is(ItemTags.SAPLINGS)))),
    FARM(HabitantRole.FARMER, Set.of(ParcelType.FIELD, ParcelType.PEN), s -> s.is(ItemTags.HOES), List.of(
          new Product("wheat", Items.WHEAT, Items.WHEAT_SEEDS), new Product("carrots", Items.CARROT, Items.CARROT),
          new Product("potatoes", Items.POTATO, Items.POTATO), new Product("beetroots", Items.BEETROOT, Items.BEETROOT_SEEDS),
          new Product("herd", s -> false))),
    FISHING_HUT(HabitantRole.FISHER, Set.of(ParcelType.FISHERY), s -> s.is(Items.FISHING_ROD), List.of(
          new Product("fish", s -> s.is(ItemTags.FISHES)))),
    QUARRY_HUT(HabitantRole.QUARRYMAN, Set.of(ParcelType.QUARRY), s -> s.is(ItemTags.PICKAXES), List.of(
          new Product("stone", s -> s.is(Items.COBBLESTONE) || s.is(Items.COBBLED_DEEPSLATE) || s.is(Items.ANDESITE) || s.is(Items.DIORITE)
                                    || s.is(Items.GRANITE) || s.is(Items.TUFF)),
          new Product("gravel", s -> s.is(Items.GRAVEL) || s.is(Items.FLINT)), new Product("sand", s -> s.is(ItemTags.SAND)),
          new Product("clay", s -> s.is(Items.CLAY_BALL) || s.is(Items.CLAY)), new Product("dirt", s -> s.is(Items.DIRT)))),
    //1.1.0 (lot 4) : la Mine (Poste de mine) et son Puits
    MINE(HabitantRole.MINER, Set.of(ParcelType.SHAFT), s -> s.is(ItemTags.PICKAXES), List.of(
          new Product("ore", s -> s.is(ItemTags.COALS) || s.is(Items.RAW_IRON) || s.is(Items.RAW_COPPER) || s.is(Items.RAW_GOLD)
                                  || s.is(Items.LAPIS_LAZULI) || s.is(Items.DIAMOND) || s.is(Items.EMERALD)
                                  || net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(s.getItem()).getPath().startsWith("raw_")),
          new Product("rock", s -> s.is(Items.COBBLESTONE) || s.is(Items.COBBLED_DEEPSLATE)))),
    //1.1.0 (lot 5) : l'Entrepot du village et son Coursier (aucun outil, aucune parcelle de travail)
    VILLAGE_WAREHOUSE(HabitantRole.COURIER, Set.of(), s -> false, List.of());

    public final HabitantRole role;
    public final Set<ParcelType> works;
    public final Predicate<ItemStack> tool;
    public final List<Product> products;

    JobKind(HabitantRole role, Set<ParcelType> works, Predicate<ItemStack> tool, List<Product> products) {
        this.role = role;
        this.works = works;
        this.tool = tool;
        this.products = products;
    }

    /** Identifiant (= nom du bloc, inscrit dans la parcelle ; {@code ParcelLogic.ACCEPTS}). */
    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    @Nullable
    public static JobKind byId(@Nullable String id) {
        if (id == null) {
            return null;
        }
        for (JobKind k : values()) {
            if (k.id().equals(id)) {
                return k;
            }
        }
        return null;
    }

    /** 1.1.0 (lot 5) : outil de rechange demande a l'entrepot (null : le metier n'en a pas). */
    @Nullable
    public Item spareTool() {
        return switch (this) {
            case LUMBER_CAMP -> Items.STONE_AXE;
            case FARM -> Items.STONE_HOE;
            case FISHING_HUT -> Items.FISHING_ROD;
            case QUARRY_HUT, MINE -> Items.STONE_PICKAXE;
            default -> null;
        };
    }

    @Nullable
    public Product product(String id) {
        for (Product p : products) {
            if (p.id.equals(id)) {
                return p;
            }
        }
        return null;
    }

    /**
     * Un produit du metier : ce qui compte pour son « garder N » ({@code match}), et pour une culture, la recolte et la semence.
     */
    public static final class Product {
        public final String id;
        public final Predicate<ItemStack> match;
        @Nullable
        public final Item crop, seed;

        Product(String id, Predicate<ItemStack> match) {
            this.id = id;
            this.match = match;
            this.crop = null;
            this.seed = null;
        }

        Product(String id, Item crop, Item seed) {
            this.id = id;
            this.match = s -> s.is(crop);
            this.crop = crop;
            this.seed = seed;
        }
    }
}
