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
    //1.1.0 (lot 10) : les cultures sont celles de ses Champs (ecran du Champ, produits « crop:<graine> » : FarmActivity.crops) ;
    //lot 12 : les Enclos ont leur propre bloc metier (ANIMAL_PEN)
    FARM(HabitantRole.FARMER, Set.of(ParcelType.FIELD), s -> s.is(ItemTags.HOES), List.of()),
    //1.1.0 (lot 17) : les cannes du mod (bambou, bronze, acier) : la canne vanilla est remplacee des qu'un joueur la prend
    FISHING_HUT(HabitantRole.FISHER, Set.of(ParcelType.FISHERY), s -> s.is(Items.FISHING_ROD) || s.getItem() instanceof fr.pioneers.farm.fish.PiRodItem, List.of(
          new Product("fish", s -> s.is(ItemTags.FISHES)))),
    QUARRY_HUT(HabitantRole.QUARRYMAN, Set.of(ParcelType.QUARRY), s -> s.is(ItemTags.PICKAXES), List.of(
          new Product("stone", s -> s.is(Items.COBBLESTONE) || s.is(Items.COBBLED_DEEPSLATE) || s.is(Items.ANDESITE) || s.is(Items.DIORITE)
                                    || s.is(Items.GRANITE) || s.is(Items.TUFF)),
          new Product("gravel", s -> s.is(Items.GRAVEL) || s.is(Items.FLINT)), new Product("sand", s -> s.is(ItemTags.SAND)),
          new Product("clay", s -> s.is(Items.CLAY_BALL) || s.is(Items.CLAY)), new Product("dirt", s -> s.is(Items.DIRT)),
          //1.1.0 (lot 12) : minerais croises dans la Carriere (decoche : laisses en place)
          new Product("ore", JobKind::ore))),
    //1.1.0 (lot 4) : la Mine (Poste de mine) et son Puits
    MINE(HabitantRole.MINER, Set.of(ParcelType.SHAFT), s -> s.is(ItemTags.PICKAXES), List.of(
          new Product("ore", JobKind::ore),
          new Product("rock", s -> s.is(Items.COBBLESTONE) || s.is(Items.COBBLED_DEEPSLATE)))),
    //1.1.0 (lot 5) : l'Entrepot du village et son Coursier (aucun outil, aucune parcelle de travail)
    VILLAGE_WAREHOUSE(HabitantRole.COURIER, Set.of(), s -> false, List.of()),
    //1.1.0 (lot 6) : artisans : leurs produits sont les recettes de l'etabli du meme metier (CraftActivity), aux memes couts
    CARPENTER_WORKSHOP(HabitantRole.CARPENTER, fr.pioneers.tech.bronze.bench.BenchType.CARPENTER),
    MASON_WORKSHOP(HabitantRole.MASON, fr.pioneers.tech.bronze.bench.BenchType.MASON),
    POTTERY(HabitantRole.POTTER, fr.pioneers.tech.bronze.bench.BenchType.POTTER),
    TANNERY(HabitantRole.TANNER, fr.pioneers.tech.bronze.bench.BenchType.TANNER),
    VILLAGE_KITCHEN(HabitantRole.COOK, fr.pioneers.tech.bronze.bench.BenchType.AGRICULTURAL),
    //1.1.0 (lot 7) : age du bronze : le bloc consomme de l'energie a chaque geste (JobEnergy)
    MILL(HabitantRole.MILLER, fr.pioneers.tech.bronze.bench.BenchType.AGRICULTURAL, JobEnergy.ROTATION),
    FORGE_WORKSHOP(HabitantRole.SMITH, fr.pioneers.tech.bronze.bench.BenchType.METALWORKER, JobEnergy.HEAT),
    COPPERSMITHY(HabitantRole.COPPERSMITH, fr.pioneers.tech.bronze.bench.BenchType.COPPERSMITH, JobEnergy.STEAM),
    FOUNDRY_WORKSHOP(HabitantRole.FOUNDER, fr.pioneers.tech.bronze.bench.BenchType.MOLDER, JobEnergy.HEAT),
    TOOLSHOP(HabitantRole.TOOLMAKER, fr.pioneers.tech.bronze.bench.BenchType.TOOLMAKER, JobEnergy.NONE),
    //1.1.0 (lot 8) : ateliers MKI (FE) : composants de base, pieces electriques
    COMPONENTS_WORKSHOP(HabitantRole.ASSEMBLER, fr.pioneers.tech.bronze.bench.BenchType.COMPONENTS, JobEnergy.FE),
    ELECTRIC_WORKSHOP(HabitantRole.ELECTRICIAN, fr.pioneers.tech.bronze.bench.BenchType.REDSTONER, JobEnergy.FE),
    GUARD_POST(HabitantRole.GUARD, Set.of(), s -> s.getItem() instanceof net.minecraft.world.item.SwordItem
                                                 || s.getItem() instanceof net.minecraft.world.item.AxeItem, List.of()),
    //1.1.0 (lot 12) : l'Enclos (bloc metier pose DANS la parcelle cloturee, qui est sa propre parcelle de travail) et son Eleveur ; ses
    //« produits » sont les reglages de l'elevage (cocher / decocher) et le troupeau voulu par espece (« herd:<espece> », PenActivity)
    ANIMAL_PEN(HabitantRole.BREEDER, Set.of(ParcelType.PEN), s -> false, List.of(new Product("gather", s -> false), new Product("shear", s -> false),
          new Product("milk", s -> false), new Product("honey", s -> false), new Product("cull", s -> false), new Product("spare_named", s -> false),
          new Product("escape", s -> false))),
    //1.1.0 (lot 16) : le Chantier et son Batisseur : il mene le plan de travaux confie au bloc (BuildSite) ; outil de demolition : une
    //pioche, une pelle ou une hache ; aucune parcelle de travail (le plan est sa zone)
    CONSTRUCTION_SITE(HabitantRole.BUILDER, Set.of(), s -> s.is(ItemTags.PICKAXES) || s.is(ItemTags.SHOVELS) || s.is(ItemTags.AXES), List.of());

    /** Outils des etablis (case Outil d'un artisan) : classe a part (un enum ne lit pas ses champs statiques dans ses constructeurs). */
    static final class BenchTools {
        static final List<net.minecraft.tags.TagKey<Item>> ALL = List.of(tools("saws"), tools("hammers"), tools("knives"), tools("mortars"),
              tools("files"));

        static net.minecraft.tags.TagKey<Item> tools(String n) {
            return ItemTags.create(new net.minecraft.resources.ResourceLocation("pioneers", "tools/" + n));
        }

        static boolean test(ItemStack s) {
            for (net.minecraft.tags.TagKey<Item> t : ALL) {
                if (s.is(t)) {
                    return true;
                }
            }
            return false;
        }
    }

    public final HabitantRole role;
    public final Set<ParcelType> works;
    public final Predicate<ItemStack> tool;
    public final List<Product> products;
    /** 1.1.0 (lot 6) : etabli dont un artisan tire ses produits (null : metier de recolte). */
    @Nullable
    public final fr.pioneers.tech.bronze.bench.BenchType bench;
    /** 1.1.0 (lot 7) : ce que le bloc consomme a chaque geste. */
    public final JobEnergy energy;

    JobKind(HabitantRole role, Set<ParcelType> works, Predicate<ItemStack> tool, List<Product> products) {
        this.role = role;
        this.works = works;
        this.tool = tool;
        this.products = products;
        this.bench = null;
        this.energy = JobEnergy.NONE;
    }

    JobKind(HabitantRole role, fr.pioneers.tech.bronze.bench.BenchType bench) {
        this(role, bench, JobEnergy.NONE);
    }

    JobKind(HabitantRole role, fr.pioneers.tech.bronze.bench.BenchType bench, JobEnergy energy) {
        this.role = role;
        this.energy = energy;
        this.works = Set.of();
        this.tool = BenchTools::test;
        this.products = List.of();
        this.bench = bench;
    }

    /**
     * Minerai (produit « ore » de la Mine et de la Carriere) : charbon, minerais bruts, lapis, diamant, emeraude (vanilla ou leurs remplacants
     * du mod : {@code pioneers:raw_iron}, {@code pioneers:coal}...), redstone exclue.
     */
    static boolean ore(ItemStack s) {
        String path = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(s.getItem()).getPath();
        return s.is(ItemTags.COALS) || s.is(net.minecraftforge.common.Tags.Items.RAW_MATERIALS) || path.startsWith("raw_") || path.equals("coal")
               || path.equals("lapis_lazuli") || path.equals("diamond") || path.equals("emerald");
    }

    /** 1.1.0 (lot 12) : le metier travaille dans la parcelle de son bloc (l'Enclos), sans parcelle de travail rattachee. */
    public boolean selfWork() {
        return this == ANIMAL_PEN;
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
        Item vanilla = vanillaSpare();
        //1.1.0 (lot 17) : l'outil du mod qui remplace l'outil vanilla (le joueur et le village n'ont jamais que lui)
        Item mod = vanilla == null ? null : fr.pioneers.core.vanilla.VanillaReplacements.replacementOf(vanilla);
        return mod != null ? mod : vanilla;
    }

    @Nullable
    private Item vanillaSpare() {
        return switch (this) {
            case LUMBER_CAMP -> Items.STONE_AXE;
            case FARM -> Items.STONE_HOE;
            case FISHING_HUT -> Items.FISHING_ROD;
            case QUARRY_HUT, MINE, CONSTRUCTION_SITE -> Items.STONE_PICKAXE;
            case GUARD_POST -> Items.IRON_SWORD;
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
