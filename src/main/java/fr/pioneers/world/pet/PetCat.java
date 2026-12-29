package fr.pioneers.world.pet;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.AgeableMob;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.Cat;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * CHAT de race (type {@code pioneers:<race>_cat}) : le chat du jeu avec la silhouette de sa race et des petits de race. Les chats errants des
 * villages (vanilla) deviennent le chat de la race de leur variante ({@link PetConversion}).
 */
public class PetCat extends Cat implements Pet {

    public PetCat(EntityType<? extends Cat> type, Level level) {
        super(type, level);
    }

    @Override
    public TamableAnimal self() {
        return this;
    }

    @Override
    public boolean isCat() {
        return true;
    }

    @Override
    public int breed() {
        return PiPets.catBreed(getType());
    }

    @Override
    public void readAdditionalSaveData(@NotNull CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        PetCore.vanillaStats(this, tag);
    }

    @Override
    public boolean canMate(@NotNull Animal other) {
        return other instanceof PetCat && super.canMate(other);
    }

    @Nullable
    @Override
    public Cat getBreedOffspring(@NotNull ServerLevel level, @NotNull AgeableMob mate) {
        EntityType<PetCat> t = PiPets.catType(PetCore.childBreed(this, mate, random.nextBoolean()));
        PetCat child = t == null ? null : t.create(level);
        if (child != null) {
            PetCore.adopt(this, child);
        }
        return child;
    }
}
