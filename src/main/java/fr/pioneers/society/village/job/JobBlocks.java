package fr.pioneers.society.village.job;

import fr.pioneers.core.registries.PiTileEntityTypes;
import fr.pioneers.core.registry.BlockEntry;
import fr.pioneers.core.registry.PiCoreRegistries;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.minecraftforge.registries.RegistryObject;

/** 1.1.0 (lot 3) : blocs metier primaires, blocs de zone et bloc-entite des blocs metier (lot 10 : ecran sans menu, JobScreen). */
public final class JobBlocks {

    public static final Map<JobKind, BlockEntry<JobBlock>> JOBS = new EnumMap<>(JobKind.class);
    /** Blocs de zone : id de zone -> bloc ({@code <id>_marker}). */
    public static final Map<String, BlockEntry<ZoneBlock>> ZONES = new LinkedHashMap<>();
    /** 1.1.0 (lot 12) : plus de piquet d'Enclos : l'Enclos est un bloc metier ({@link JobKind#ANIMAL_PEN} ; ancien {@code pen_marker} remappe). */
    public static final String[] ZONE_IDS = {"field", "grove", "quarry", "fishery", "shaft"};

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

    private JobBlocks() {
    }

    public static void init() {
        JobService.init();
        fr.pioneers.society.village.parcel.ParcelService.init();
        fr.pioneers.society.village.map.VillageMapService.init();
        //1.1.0 (lot 15) : ordres, nom et fiche a distance d'un habitant
        fr.pioneers.society.habitant.HabitantOrders.init();
        //1.1.0 (lot 16) : plan d'un Chantier renvoye au planificateur
        SiteService.init();
    }
}
