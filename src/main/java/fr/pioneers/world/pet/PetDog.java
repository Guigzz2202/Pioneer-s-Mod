package fr.pioneers.world.pet;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.AgeableMob;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.Wolf;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * CHIEN de race (type {@code pioneers:<race>_dog}) : le loup du jeu avec la silhouette de sa race et des petits de race. Le loup vanilla reste
 * le CHIEN SAUVAGE : apprivoise, il devient l'un de ces chiens, race tiree au hasard ({@link PetConversion}).
 */
public class PetDog extends Wolf implements Pet {

    public PetDog(EntityType<? extends Wolf> type, Level level) {
        super(type, level);
    }

    @Override
    public TamableAnimal self() {
        return this;
    }

    @Override
    public boolean isCat() {
        return false;
    }

    @Override
    public int breed() {
        return PiPets.dogBreed(getType());
    }

    @Override
    public void readAdditionalSaveData(@NotNull CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        PetCore.vanillaStats(this, tag);
    }

    @Override
    public boolean canMate(@NotNull Animal other) {
        return other instanceof PetDog && super.canMate(other);
    }

    @Nullable
    @Override
    public Wolf getBreedOffspring(@NotNull ServerLevel level, @NotNull AgeableMob mate) {
        EntityType<PetDog> t = PiPets.dogType(PetCore.childBreed(this, mate, random.nextBoolean()));
        PetDog child = t == null ? null : t.create(level);
        if (child != null) {
            PetCore.adopt(this, child);
        }
        return child;
    }
}
