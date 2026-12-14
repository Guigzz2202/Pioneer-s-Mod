package fr.pioneers.society.village.hall;

import fr.pioneers.core.registries.PiTileEntityTypes;
import fr.pioneers.core.registry.BlockEntry;
import fr.pioneers.core.registry.PiCoreRegistries;
import fr.pioneers.society.village.parcel.SurveyorCordItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.minecraftforge.registries.RegistryObject;

/** 1.1.0 (lot 2) : Hotel de ville et Cordeau d'arpenteur. */
public final class HallBlocks {

    public static final BlockEntry<TownHallBlock> TOWN_HALL = PiCoreRegistries.block("town_hall", () -> new TownHallBlock(
          BlockBehaviour.Properties.of().mapColor(MapColor.WOOD).strength(2.5F, 8.0F).sound(SoundType.WOOD).noOcclusion()));
    public static final RegistryObject<BlockEntityType<TownHallBlock.Tile>> HALL_TILE = PiTileEntityTypes.VANILLA_TILES.register("town_hall",
          () -> BlockEntityType.Builder.of(TownHallBlock.Tile::new, TOWN_HALL.getBlock()).build(null));
    public static final RegistryObject<Item> SURVEYOR_CORD = PiCoreRegistries.ITEMS.register("surveyor_cord",
          () -> new SurveyorCordItem(new Item.Properties().stacksTo(1)));

    private HallBlocks() {
    }

    public static void init() {
    }
}
