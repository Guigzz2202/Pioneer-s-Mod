package fr.pioneers.society.village.job;

import fr.pioneers.core.registries.PiTileEntityTypes;
import fr.pioneers.core.registry.BlockEntry;
import fr.pioneers.core.registry.PiCoreRegistries;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.minecraftforge.common.extensions.IForgeMenuType;
import net.minecraftforge.registries.RegistryObject;

/** 1.1.0 (lot 3) : blocs metier primaires, blocs de zone, bloc-entite et menu des blocs metier. */
public final class JobBlocks {

    public static final Map<JobKind, BlockEntry<JobBlock>> JOBS = new EnumMap<>(JobKind.class);
    /** Blocs de zone : id de zone -> bloc ({@code <id>_marker}). */
    public static final Map<String, BlockEntry<ZoneBlock>> ZONES = new LinkedHashMap<>();
    public static final String[] ZONE_IDS = {"field", "pen", "grove", "quarry", "fishery", "shaft"};

    static {
        for (JobKind k : JobKind.values()) {
            JOBS.put(k, PiCoreRegistries.block(k.id(), () -> new JobBlock(k, BlockBehaviour.Properties.of().mapColor(MapColor.WOOD)
                  .strength(2.0F, 6.0F).sound(SoundType.WOOD).noOcclusion())));
        }
        for (String z : ZONE_IDS) {
            ZONES.put(z, PiCoreRegistries.block(z + "_marker", () -> new ZoneBlock(z, BlockBehaviour.Properties.of().mapColor(MapColor.WOOD)
                  .strength(0.8F, 2.0F).sound(SoundType.WOOD).noOcclusion())));
        }
    }

    public static final RegistryObject<BlockEntityType<JobTile>> JOB_TILE = PiTileEntityTypes.VANILLA_TILES.register("job_block",
          () -> BlockEntityType.Builder.of(JobTile::new, JOBS.values().stream().map(BlockEntry::getBlock).toArray(Block[]::new)).build(null));
    /** 1.1.0 (lot 5) : colis postal des commandes du village. */
    public static final RegistryObject<net.minecraft.world.item.Item> PACKAGE = PiCoreRegistries.ITEMS.register("village_package",
          () -> new PackageItem(new net.minecraft.world.item.Item.Properties().stacksTo(1)));
    public static final RegistryObject<MenuType<JobMenu>> MENU = PiCoreRegistries.MENUS.register("job_block",
          () -> IForgeMenuType.create(JobMenu::client));

    private JobBlocks() {
    }

    public static void init() {
        JobService.init();
    }
}
