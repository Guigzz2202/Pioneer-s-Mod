package fr.pioneers.gametest;

import fr.pioneers.world.pet.GeneratedPets;
import fr.pioneers.world.pet.Pet;
import fr.pioneers.world.pet.PetCat;
import fr.pioneers.world.pet.PetConversion;
import fr.pioneers.world.pet.PetCore;
import fr.pioneers.world.pet.PetDog;
import fr.pioneers.world.pet.PiPets;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Wolf;
import net.minecraft.world.item.DyeColor;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/**
 * Chiens et chats de race (1.0.7 : les races seules). Chien sauvage apprivoise -> race au hasard ; loup apprivoise d'un monde d'avant garde
 * proprietaire, collier, nom et assis ; petit de race ; bete d'avant la 1.0.7 remise aux valeurs du jeu.
 */
@GameTestHolder("pioneers")
@PrefixGameTestTemplate(false)
public final class PatchP105Lot5Tests {

    private PatchP105Lot5Tests() {
    }

    static <T extends Entity> T add(Gt.Scope s, EntityType<T> type, BlockPos abs) {
        T e = type.create(s.level);
        Gt.check(e != null, "creation de " + type);
        BlockPos at = Gt.standing(s.level, abs);   // 1.0.6 : sur le sol du gabarit, pas dedans
        e.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0, 0);
        Gt.check(s.level.addFreshEntity(e), "pose de " + type + " refusee en " + at);
        s.onCleanup(() -> {
            if (!e.isRemoved()) {
                e.discard();
            }
        });
        return e;
    }

    // ------------------------------------------------------------------ 1. chien sauvage -> race

    @GameTest(template = Gt.BORDER, batch = "pioneers_p105_5_tame", timeoutTicks = 40)
    public static void p105_5_chien_sauvage_apprivoise_race(GameTestHelper h) {
        Gt.Scope s = Gt.begin(h);
        ServerPlayer p = s.player("pet", "Mireille", new BlockPos(3, 1, 3));
        Wolf w = add(s, EntityType.WOLF, h.absolutePos(new BlockPos(6, 1, 6)));
        Gt.check(!(w instanceof Pet), "le loup vanilla reste un chien sauvage tant qu'il n'est pas apprivoise");
        Gt.check(!PetConversion.needs(w), "chien sauvage : pas de conversion");
        w.tame(p);
        Gt.check(PetConversion.needs(w), "apprivoise : a convertir");
        UUID id = w.getUUID();
        Entity ne = PetConversion.convert(s.level, w);
        Gt.check(ne instanceof PetDog, "devenu un chien de race : " + ne);
        PetDog d = (PetDog) ne;
        s.onCleanup(d::discard);
        Gt.equal(id, d.getUUID(), "meme UUID");
        Gt.check(d.isTame() && p.getUUID().equals(d.getOwnerUUID()), "proprietaire garde");
        Gt.check(d.breed() >= 0 && d.breed() < GeneratedPets.DOG_BREEDS && !GeneratedPets.DOGS[d.breed()].wild(), "race tiree parmi les 8");
        s.done();
    }

    // ------------------------------------------------------------------ 6. migration d'un loup apprivoise et nomme

    @GameTest(template = Gt.BORDER, batch = "pioneers_p105_5_migrate", timeoutTicks = 40)
    public static void p105_5_migration_loup_apprivoise(GameTestHelper h) {
        Gt.Scope s = Gt.begin(h);
        ServerPlayer p = s.player("petg", "Gaston", new BlockPos(3, 1, 3));
        //loup d'un monde d'avant : apprivoise, nomme, collier bleu, assis ; il entre dans le monde (evenement d'arrivee vanilla)
        Wolf w = EntityType.WOLF.create(s.level);
        Gt.check(w != null, "loup cree");
        w.tame(p);
        w.setCustomName(Component.literal("Medor"));
        w.setCollarColor(DyeColor.BLUE);
        w.setOrderedToSit(true);
        BlockPos at = h.absolutePos(new BlockPos(7, 1, 7));
        w.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0, 0);
        s.level.addFreshEntity(w);
        UUID id = w.getUUID();
        s.onCleanup(() -> {
            Entity e = s.level.getEntity(id);
            if (e != null) {
                e.discard();
            }
        });
        Entity ne = PetConversion.convert(s.level, w);
        Gt.check(ne instanceof PetDog, "devenu un chien de race");
        PetDog d = (PetDog) ne;
        Gt.equal(id, d.getUUID(), "meme UUID");
        Gt.equal("Medor", d.getCustomName() == null ? null : d.getCustomName().getString(), "nom garde");
        Gt.equal(DyeColor.BLUE, d.getCollarColor(), "collier garde");
        Gt.equal(p.getUUID(), d.getOwnerUUID(), "proprietaire garde");
        Gt.check(d.isOrderedToSit(), "assis garde");
        s.done();
    }

    // ------------------------------------------------------------------ petits de race, bete d'avant la 1.0.7

    @GameTest(template = Gt.BORDER, batch = "pioneers_p107_races", timeoutTicks = 40)
    public static void p107_races_seules(GameTestHelper h) {
        Gt.Scope s = Gt.begin(h);
        ServerPlayer p = s.player("petr", "Rosalie", new BlockPos(3, 1, 3));
        for (int i = 0; i < PiPets.DOGS.size(); i++) {
            PetDog a = PiPets.DOGS.get(i).get().create(s.level), b = PiPets.DOGS.get(i).get().create(s.level);
            a.tame(p);
            Gt.check(a.getBreedOffspring(s.level, b) instanceof PetDog c && c.breed() == i && p.getUUID().equals(c.getOwnerUUID()), "petit de la race " + i);
        }
        for (int i = 0; i < PiPets.CATS.size(); i++) {
            PetCat a = PiPets.CATS.get(i).get().create(s.level), b = PiPets.CATS.get(i).get().create(s.level);
            Gt.check(a.getBreedOffspring(s.level, b) instanceof PetCat c && c.breed() == i, "chaton de la race " + i);
        }
        //saint-bernard d'avant : 30 PV, lent, lie a une niche
        PetDog old = PiPets.DOGS.get(5).get().create(s.level);
        old.tame(p);
        old.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH).setBaseValue(30);
        old.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED).setBaseValue(0.25);
        old.setHealth(30);
        net.minecraft.nbt.CompoundTag tag = new net.minecraft.nbt.CompoundTag();
        old.saveWithoutId(tag);
        tag.put(PetCore.OLD_DATA, new net.minecraft.nbt.CompoundTag());
        PetDog now = PiPets.DOGS.get(5).get().create(s.level);
        now.load(tag);
        Gt.equal(20F, now.getMaxHealth(), "sante du loup apprivoise du jeu");
        Gt.check(now.getHealth() <= 20F && now.isTame() && p.getUUID().equals(now.getOwnerUUID()), "toujours a son proprietaire");
        Gt.equal(0.3, now.getAttributeBaseValue(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED), "vitesse du jeu");
        net.minecraft.nbt.CompoundTag again = new net.minecraft.nbt.CompoundTag();
        now.saveWithoutId(again);
        Gt.check(!again.contains(PetCore.OLD_DATA), "anciennes donnees oubliees");
        s.done();
    }
}
