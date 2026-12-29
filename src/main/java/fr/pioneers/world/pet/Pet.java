package fr.pioneers.world.pet;

import net.minecraft.world.entity.TamableAnimal;

/**
 * Chien ({@link PetDog}) ou chat ({@link PetCat}) de race. 1.0.7 : seules les RACES restent (silhouette, robe, taille, petits de race) ; tout le
 * reste (apprivoiser, assis, suivre, collier, attaquer, soigner) est le comportement du jeu.
 */
public interface Pet {

    TamableAnimal self();

    boolean isCat();

    /** Race : index dans {@link GeneratedPets#DOGS} ou {@link GeneratedPets#CATS}. */
    int breed();

    default String breedId() {
        return isCat() ? GeneratedPets.CATS[breed()].id() : GeneratedPets.DOGS[breed()].id();
    }
}
