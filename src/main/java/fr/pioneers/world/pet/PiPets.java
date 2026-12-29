package fr.pioneers.world.pet;

import fr.pioneers.Pioneers;
import fr.pioneers.core.registry.PiCoreRegistries;
import fr.pioneers.core.registries.PiEntityTypes;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.animal.Cat;
import net.minecraft.world.entity.animal.Wolf;
import net.minecraft.world.item.Item;
import net.minecraftforge.common.ForgeSpawnEggItem;
import net.minecraftforge.event.entity.EntityAttributeCreationEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.RegistryObject;
import org.jetbrains.annotations.Nullable;

/**
 * Registre des CHIENS ET DES CHATS de race : une entite par race, {@code pioneers:<race>_dog} ({@link PetDog}, 8 races) et
 * {@code pioneers:<race>_cat} ({@link PetCat}, 8 races), et leurs oeufs. Donnees des races : {@code tools/gc/pets/pets.py}
 * ({@link GeneratedPets}). 1.0.7 (Guillaume : « garde seulement les differentes races ») : ni niche, ni panier, ni modes, ni rappel.
 */
public final class PiPets {

    private PiPets() {
    }

    public static void init() {
    }

    public static final List<RegistryObject<EntityType<PetDog>>> DOGS = new ArrayList<>();
    public static final List<RegistryObject<EntityType<PetCat>>> CATS = new ArrayList<>();
    public static final List<RegistryObject<Item>> EGGS = new ArrayList<>();
    private static Map<EntityType<?>, Integer> dogIndex, catIndex;

    static {
        for (int i = 0; i < GeneratedPets.DOG_BREEDS; i++) {
            GeneratedPets.DogBreed b = GeneratedPets.DOGS[i];
            String id = b.id() + "_dog";
            RegistryObject<EntityType<PetDog>> ro = PiEntityTypes.ENTITY_TYPES.register(id, () -> EntityType.Builder.<PetDog>of(PetDog::new,
                  MobCategory.CREATURE).sized(b.width(), b.height()).clientTrackingRange(10).build(id));
            DOGS.add(ro);
            EGGS.add(PiCoreRegistries.ITEMS.register(id + "_spawn_egg", () -> new ForgeSpawnEggItem(ro, b.egg1(), b.egg2(), new Item.Properties())));
        }
        for (int i = 0; i < GeneratedPets.CATS.length; i++) {
            GeneratedPets.CatBreed b = GeneratedPets.CATS[i];
            String id = b.id() + "_cat";
            RegistryObject<EntityType<PetCat>> ro = PiEntityTypes.ENTITY_TYPES.register(id, () -> EntityType.Builder.<PetCat>of(PetCat::new,
                  MobCategory.CREATURE).sized(b.width(), b.height()).clientTrackingRange(8).build(id));
            CATS.add(ro);
            EGGS.add(PiCoreRegistries.ITEMS.register(id + "_spawn_egg", () -> new ForgeSpawnEggItem(ro, b.egg1(), b.egg2(), new Item.Properties())));
        }
    }

    private static synchronized void index() {
        if (dogIndex == null) {
            Map<EntityType<?>, Integer> d = new IdentityHashMap<>(), c = new IdentityHashMap<>();
            for (int i = 0; i < DOGS.size(); i++) {
                d.put(DOGS.get(i).get(), i);
            }
            for (int i = 0; i < CATS.size(); i++) {
                c.put(CATS.get(i).get(), i);
            }
            dogIndex = d;
            catIndex = c;
        }
    }

    /** Race d'un type de chien (0 si le type n'en est pas un). */
    public static int dogBreed(EntityType<?> type) {
        index();
        return dogIndex.getOrDefault(type, 0);
    }

    public static int catBreed(EntityType<?> type) {
        index();
        return catIndex.getOrDefault(type, 0);
    }

    @Nullable
    public static EntityType<PetDog> dogType(int breed) {
        return breed >= 0 && breed < DOGS.size() ? DOGS.get(breed).get() : null;
    }

    @Nullable
    public static EntityType<PetCat> catType(int breed) {
        return breed >= 0 && breed < CATS.size() ? CATS.get(breed).get() : null;
    }

    /** Race d'un chat vanilla d'apres sa variante ({@link GeneratedPets#CAT_VARIANTS}) ; europeen tigre par defaut. */
    public static int catBreedOfVariant(@Nullable String variant) {
        for (String[] v : GeneratedPets.CAT_VARIANTS) {
            if (v[0].equals(variant)) {
                return Integer.parseInt(v[1]);
            }
        }
        return 0;
    }

    @Mod.EventBusSubscriber(modid = Pioneers.MODID, bus = Mod.EventBusSubscriber.Bus.MOD)
    public static final class ModBus {

        private ModBus() {
        }

        @SubscribeEvent
        public static void attributes(EntityAttributeCreationEvent event) {
            for (RegistryObject<EntityType<PetDog>> t : DOGS) {
                event.put(t.get(), Wolf.createAttributes().build());
            }
            for (RegistryObject<EntityType<PetCat>> t : CATS) {
                event.put(t.get(), Cat.createAttributes().build());
            }
        }
    }
}
