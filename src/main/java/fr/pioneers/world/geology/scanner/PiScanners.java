package fr.pioneers.world.geology.scanner;

import fr.pioneers.core.registry.PiCoreRegistries;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.item.Item;
import net.minecraftforge.registries.RegistryObject;

/**
 * 1.0.7 : scanners de gisements MKI a MKIV ({@code deposit_scanner_mk1} a {@code mk4}). Visuels, langue, fabrication a l'assembleur et
 * pages JEI : {@code tools/gc/core/p107_gisements.py} ; rangement : section « divers » de {@code CreativeSort} (avec les autres scanners).
 */
public final class PiScanners {

    private PiScanners() {
    }

    public static void init() {
    }

    public static final List<RegistryObject<Item>> SCANNERS = new ArrayList<>();

    static {
        for (int mk = 1; mk <= 4; mk++) {
            int tier = mk;
            SCANNERS.add(PiCoreRegistries.ITEMS.register("deposit_scanner_mk" + mk, () -> new DepositScannerItem(tier, new Item.Properties())));
        }
    }
}
