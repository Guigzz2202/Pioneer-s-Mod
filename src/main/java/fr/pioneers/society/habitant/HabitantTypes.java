package fr.pioneers.society.habitant;

import fr.pioneers.Pioneers;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.npc.Villager;
import net.minecraftforge.event.entity.EntityAttributeCreationEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/**
 * 1.1.0 (lot 1, refonte des villageois) : registre de l'HABITANT, l'entite qui remplace le villageois vanilla (meme taille, memes attributs,
 * categorie MISC comme le villageois : aucune apparition naturelle, il nait d'une conversion ou d'une naissance).
 */
public final class HabitantTypes {

    public static final DeferredRegister<EntityType<?>> ENTITY_TYPES = DeferredRegister.create(ForgeRegistries.ENTITY_TYPES, Pioneers.MODID);

    public static final RegistryObject<EntityType<HabitantEntity>> HABITANT = ENTITY_TYPES.register("habitant",
          () -> EntityType.Builder.<HabitantEntity>of(HabitantEntity::new, MobCategory.MISC).sized(0.6F, 1.95F).clientTrackingRange(10)
                .build(Pioneers.rl("habitant").toString()));

    private HabitantTypes() {
    }

    public static void init(IEventBus modBus) {
        ENTITY_TYPES.register(modBus);
        modBus.addListener(HabitantTypes::attributes);
    }

    private static void attributes(EntityAttributeCreationEvent event) {
        event.put(HABITANT.get(), Villager.createAttributes().build());
    }
}
