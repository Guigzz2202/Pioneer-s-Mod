package fr.pioneers.integration.jei;

import fr.pioneers.society.village.job.JobBlocks;
import fr.pioneers.society.village.job.JobEnergy;
import fr.pioneers.society.village.job.JobKind;
import fr.pioneers.society.village.job.MineActivity;
import fr.pioneers.society.village.parcel.ParcelType;
import fr.pioneers.tech.bronze.PiBronze;
import java.util.ArrayList;
import java.util.List;
import mezz.jei.api.gui.builder.IRecipeLayoutBuilder;
import mezz.jei.api.gui.ingredient.IRecipeSlotsView;
import mezz.jei.api.helpers.IGuiHelper;
import mezz.jei.api.recipe.IFocusGroup;
import mezz.jei.api.recipe.RecipeIngredientRole;
import mezz.jei.api.recipe.RecipeType;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * 1.1.0 (lot 17) : categorie JEI « Metiers du village » : une page par bloc metier : le bloc, l'outil de sa case Outil, ce que son habitant
 * rapporte (ou l'etabli dont un artisan fait les recettes), et en texte son habitant, ses parcelles de travail, l'energie de chaque geste
 * et ce qu'il fait. U sur un bloc metier ou un outil, R sur un produit (ble, buche, minerai...) menent a la page du metier.
 */
class VillageJobsCategory extends PiCategory<VillageJobsCategory.Entry> {

    static final int W = 176, H = 84, SLOT = 18, TOP = 0, MAX_TOOLS = 12;

    /** Une page : le metier, ses outils, ses produits (une liste d'alternatives par case, 4 cases au plus). */
    record Entry(JobKind kind, List<ItemStack> tools, List<List<ItemStack>> outputs) {
    }

    VillageJobsCategory(IGuiHelper helper, RecipeType<Entry> type) {
        super(helper, type, "jei.pioneers.village_jobs", JobBlocks.JOBS.get(JobKind.FARM).getBlock(), W, H);
        family(JeiDraw.Family.WORLD);
    }

    @Override
    protected Component headerTitle(Entry entry) {
        return Component.translatable("block.pioneers." + entry.kind().id());
    }

    // ------------------------------------------------------------------ pages

    static List<Entry> entries() {
        List<Entry> out = new ArrayList<>();
        for (JobKind k : JobKind.values()) {
            if (JobBlocks.JOBS.containsKey(k)) {
                out.add(new Entry(k, tools(k), outputs(k)));
            }
        }
        return out;
    }

    /** Outils que la case Outil accepte (les {@link #MAX_TOOLS} premiers du registre). */
    static List<ItemStack> tools(JobKind k) {
        List<ItemStack> out = new ArrayList<>();
        for (Item it : BuiltInRegistries.ITEM) {
            ItemStack s = new ItemStack(it);
            //un outil vanilla remplace par le mod (cache de JEI) : c'est l'outil du mod qui compte
            if (!s.isEmpty() && fr.pioneers.core.vanilla.VanillaReplacements.replacementOf(it) == null && k.tool.test(s)) {
                out.add(s);
                if (out.size() >= MAX_TOOLS) {
                    break;
                }
            }
        }
        return out;
    }

    static List<ItemStack> of(Item... items) {
        List<ItemStack> out = new ArrayList<>();
        for (Item i : items) {
            out.add(new ItemStack(mod(i)));
        }
        return out;
    }

    /** L'objet du mod qui remplace un objet vanilla (cache de JEI), ou l'objet lui-meme. */
    static Item mod(Item i) {
        Item r = fr.pioneers.core.vanilla.VanillaReplacements.replacementOf(i);
        return r != null ? r : i;
    }

    static List<ItemStack> tag(TagKey<Item> tag, int max) {
        List<ItemStack> out = new ArrayList<>();
        BuiltInRegistries.ITEM.getTagOrEmpty(tag).forEach(h -> {
            if (out.size() < max && fr.pioneers.core.vanilla.VanillaReplacements.replacementOf(h.value()) == null) {
                out.add(new ItemStack(h.value()));
            }
        });
        return out;
    }

    /** Ce que rapporte l'habitant (cases de sortie) ; vide pour les artisans, le Coursier, le Garde et le Batisseur. */
    static List<List<ItemStack>> outputs(JobKind k) {
        return switch (k) {
            case LUMBER_CAMP -> List.of(tag(ItemTags.LOGS_THAT_BURN, 12), tag(ItemTags.SAPLINGS, 12));
            case FARM -> List.of(of(Items.WHEAT, Items.WHEAT_SEEDS), of(Items.CARROT), of(Items.POTATO),
                  of(Items.BEETROOT, Items.BEETROOT_SEEDS, Items.SUGAR_CANE));
            case FISHING_HUT -> List.of(tag(ItemTags.FISHES, 12));
            case QUARRY_HUT -> List.of(of(Items.COBBLESTONE, Items.ANDESITE, Items.DIORITE, Items.GRANITE, Items.TUFF, Items.COBBLED_DEEPSLATE),
                  of(Items.GRAVEL, Items.FLINT), of(Items.SAND, Items.CLAY_BALL, Items.DIRT), ores());
            case MINE -> List.of(ores(), of(Items.COBBLESTONE, Items.COBBLED_DEEPSLATE));
            case ANIMAL_PEN -> List.of(of(Items.WHITE_WOOL), of(Items.MILK_BUCKET), of(Items.EGG, Items.FEATHER),
                  of(Items.BEEF, Items.PORKCHOP, Items.MUTTON, Items.CHICKEN, Items.LEATHER, Items.HONEYCOMB));
            default -> List.of();
        };
    }

    static List<ItemStack> ores() {
        List<ItemStack> out = new ArrayList<>();
        for (Item i : MineActivity.allOres()) {
            out.add(new ItemStack(i));
        }
        return out;
    }

    // ------------------------------------------------------------------ contenu

    @Override
    protected void setContent(@NotNull IRecipeLayoutBuilder builder, @NotNull Entry entry, @NotNull IFocusGroup focuses) {
        JobKind k = entry.kind();
        builder.addSlot(RecipeIngredientRole.INPUT, 1, TOP + 1).addItemStack(new ItemStack(JobBlocks.JOBS.get(k).getBlock()))
              .setStandardSlotBackground();
        if (!entry.tools().isEmpty()) {
            builder.addSlot(RecipeIngredientRole.INPUT, SLOT + 1, TOP + 1).addItemStacks(entry.tools()).setStandardSlotBackground()
                  .addTooltipCallback((view, tip) -> tip.add(Component.translatable("jei.pioneers.village_jobs.tool_slot")));
        }
        if (k.bench != null && PiBronze.BENCHES.containsKey(k.bench)) {
            //un artisan fait les recettes de l'etabli de son metier : l'etabli mene a ses recettes
            builder.addSlot(RecipeIngredientRole.CATALYST, W - SLOT + 1, TOP + 1).addItemStack(new ItemStack(PiBronze.BENCHES.get(k.bench).getBlock()))
                  .setStandardSlotBackground()
                  .addTooltipCallback((view, tip) -> tip.add(Component.translatable("jei.pioneers.village_jobs.bench_slot")));
            return;
        }
        int n = Math.min(4, entry.outputs().size());
        int ox = W - SLOT * n;
        for (int i = 0; i < n; i++) {
            builder.addSlot(RecipeIngredientRole.OUTPUT, ox + i * SLOT + 1, TOP + 1).addItemStacks(entry.outputs().get(i)).setStandardSlotBackground();
        }
    }

    @Override
    protected void drawContent(@NotNull Entry entry, @NotNull IRecipeSlotsView view, @NotNull GuiGraphics graphics, double mouseX, double mouseY) {
        JobKind k = entry.kind();
        int right = k.bench != null ? 1 : Math.min(4, entry.outputs().size());
        if (right > 0) {
            int left = (entry.tools().isEmpty() ? 1 : 2) * SLOT;
            JeiDraw.still(graphics, (left + W - SLOT * right) / 2F, TOP + 5 + 4);
        }
        List<Note> notes = new ArrayList<>();
        notes.add(new Note(Component.translatable("jei.pioneers.village_jobs.role", Component.translatable("habitant.pioneers.role." + k.role.id())),
              TEXT));
        Component works = works(k);
        if (works != null) {
            notes.add(new Note(works, TEXT));
        }
        if (k.bench != null) {
            notes.add(new Note(Component.translatable("jei.pioneers.village_jobs.bench", Component.translatable("block.pioneers." + k.bench.id())),
                  TEXT));
        }
        if (k.energy != JobEnergy.NONE) {
            notes.add(new Note(Component.translatable("jei.pioneers.village_jobs.energy", Component.translatable("job.pioneers.energy." + k.energy.id())),
                  WARN));
        }
        notes.add(new Note(Component.translatable("jei.pioneers.village_jobs.desc." + k.id()), TEXT_LIGHT));
        fr.pioneers.client.gui.GuiDraw.screen(graphics, 0, TOP + SLOT + 3, W, H - (TOP + SLOT + 3));
        block(graphics, notes, 3, TOP + SLOT + 3 + 2.5F, SMALL, W - 6, H - 1);
    }

    /** Ses parcelles de travail (« Travaille dans : Champ »), ou null s'il n'en a pas. */
    @Nullable
    static Component works(JobKind k) {
        if (k.works.isEmpty()) {
            return null;
        }
        Component list = Component.empty();
        boolean first = true;
        for (ParcelType t : ParcelType.values()) {
            if (k.works.contains(t)) {
                list = list.copy().append(first ? Component.empty() : Component.literal(", ")).append(Component.translatable("parcel.pioneers.type." + t.id()));
                first = false;
            }
        }
        return Component.translatable(k.selfWork() ? "jei.pioneers.village_jobs.works_self" : "jei.pioneers.village_jobs.works", list);
    }
}
