package fr.pioneers.world.geology;

import fr.pioneers.world.geology.fluid.FluidDepositType;
import fr.pioneers.world.geology.fluid.FluidDepositTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.FluidUtil;
import net.minecraftforge.registries.ForgeRegistries;
import org.jetbrains.annotations.Nullable;

/**
 * 1.0.7 : ce que montrent le scanner de gisements et les cartes d'un gisement, de minerai ({@link DepositType}) ou fluide
 * ({@link FluidDepositType}) : type, nom, couleur, icone (affleurement ou minerai ; seau du fluide, capsule pour un gaz).
 */
public final class DepositInfo {

    private DepositInfo() {
    }

    @Nullable
    public static DepositType ore(ResourceLocation id) {
        for (DepositType t : DepositTypes.all()) {
            if (t.id().equals(id)) {
                return t;
            }
        }
        return null;
    }

    @Nullable
    public static FluidDepositType fluid(ResourceLocation id) {
        for (FluidDepositType t : FluidDepositTypes.all()) {
            if (t.id().equals(id)) {
                return t;
            }
        }
        return null;
    }

    public static Component name(ResourceLocation id, boolean fluid) {
        if (fluid) {
            FluidDepositType t = fluid(id);
            return t == null ? Component.literal(id.getPath()) : Component.translatable(t.translationKey());
        }
        DepositType t = ore(id);
        return t == null ? Component.literal(id.getPath()) : Component.translatable(t.translationKey());
    }

    /** Nom court (cases du scanner, filtre et liste de la carte) : « Petrole leger » plutot que « Gisement de petrole leger ». */
    public static Component shortName(ResourceLocation id, boolean fluid) {
        if (fluid) {
            FluidDepositType t = fluid(id);
            return t == null ? Component.literal(id.getPath())
                  : Component.translatableWithFallback(t.translationKey() + ".short", Component.translatable(t.translationKey()).getString());
        }
        return name(id, fluid);
    }

    public static int color(ResourceLocation id, boolean fluid) {
        if (fluid) {
            FluidDepositType t = fluid(id);
            return t == null ? 0xB0B8C0 : t.color() & 0xFFFFFF;
        }
        DepositType t = ore(id);
        return t == null ? 0xB0B8C0 : t.color() & 0xFFFFFF;
    }

    public static ItemStack icon(DepositType t) {
        if (t.outcrop() != null && t.outcrop().asItem() != Items.AIR) {
            return new ItemStack(t.outcrop());
        }
        return new ItemStack(t.result());
    }

    public static ItemStack icon(FluidDepositType t) {
        if (t.fluid() != null) {
            ItemStack bucket = FluidUtil.getFilledBucket(new FluidStack(t.fluid(), 1000));
            if (!bucket.isEmpty()) {
                return bucket;
            }
        }
        var capsule = ForgeRegistries.ITEMS.getValue(new ResourceLocation("pioneers", "gas_capsule"));
        return capsule == null ? new ItemStack(Items.GLASS_BOTTLE) : new ItemStack(capsule);
    }

    public static ItemStack icon(ResourceLocation id, boolean fluid) {
        if (fluid) {
            FluidDepositType t = fluid(id);
            return t == null ? ItemStack.EMPTY : icon(t);
        }
        DepositType t = ore(id);
        return t == null ? ItemStack.EMPTY : icon(t);
    }

    /** Ce qui exploite le gisement : « Foreuse de niveau n » ou le puits de sa categorie. */
    public static Component extractor(ResourceLocation id, boolean fluid) {
        if (fluid) {
            FluidDepositType t = fluid(id);
            return Component.translatable("geology.pioneers.well." + (t == null ? "oil" : t.category()));
        }
        DepositType t = ore(id);
        return Component.translatable("geology.pioneers.scanner.tip_tier", t == null ? 1 : t.tier());
    }
}
