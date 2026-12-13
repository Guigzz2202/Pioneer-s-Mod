package fr.pioneers.society.habitant;

import com.mojang.serialization.Dynamic;
import fr.pioneers.society.habitant.ai.HabitantGoals;
import javax.annotation.Nullable;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.AgeableMob;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.ai.Brain;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.minecraft.world.entity.npc.VillagerType;
import net.minecraft.world.entity.raid.Raid;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.NotNull;

/**
 * 1.1.0 (lot 1, refonte des villageois) : l'HABITANT. C'est un {@link Villager} (zombification, raids, golems, echanges, ragots, capacite
 * {@code VillagerLore} et tout le code du mod qui attend un villageois restent valables) dont le CERVEAU vanilla n'a plus aucune activite :
 * ses memoires et ses capteurs restent (maison, poste, cloche, golems, blessures), mais ce sont les buts de {@link HabitantGoals} qui le
 * font vivre (journee de {@link HabitantSchedule}). Donnees propres : {@link HabitantData} (cle {@code pioneers_habitant}).
 * <p>Il remplace le villageois vanilla par {@link VillagerConversion} (meme UUID : le registre d'affinite du village le retrouve) ; ses
 * enfants naissent Habitants ({@link #getBreedOffspring}).
 */
public class HabitantEntity extends Villager {

    public static final String KEY = "pioneers_habitant";

    /** Ancien (cheveux gris) : la seule donnee d'apparence envoyee au client ; le reste vient de l'UUID ({@link HabitantLook}). */
    private static final net.minecraft.network.syncher.EntityDataAccessor<Boolean> ELDER = net.minecraft.network.syncher.SynchedEntityData
          .defineId(HabitantEntity.class, net.minecraft.network.syncher.EntityDataSerializers.BOOLEAN);

    private final HabitantData data = new HabitantData();
    private long nextNeeds;
    @Nullable
    private HabitantLook look;

    public HabitantEntity(EntityType<? extends HabitantEntity> type, Level level) {
        super(type, level);
    }

    public HabitantEntity(EntityType<? extends HabitantEntity> type, Level level, VillagerType villagerType) {
        super(type, level, villagerType);
    }

    public HabitantData data() {
        return data;
    }

    @Override
    protected void defineSynchedData() {
        super.defineSynchedData();
        entityData.define(ELDER, false);
    }

    /** Apparence (tiree de l'UUID ; recalculee si l'habitant devient ancien). */
    public HabitantLook look() {
        boolean elder = entityData.get(ELDER);
        if (look == null || (look.hairColor() == HabitantLook.GRAY || look.hairColor() == HabitantLook.WHITE) != elder) {
            look = HabitantLook.of(getUUID(), elder);
        }
        return look;
    }

    public HabitantRole role() {
        return HabitantRole.of(getVillagerData().getProfession());
    }

    public int mood() {
        return HabitantNeeds.mood(data.needs);
    }

    // ------------------------------------------------------------------ cerveau : memoires et capteurs, aucune activite

    @Override
    protected @NotNull Brain<?> makeBrain(@NotNull Dynamic<?> dynamic) {
        return brainProvider().makeBrain(dynamic);
    }

    @Override
    public void refreshBrain(@NotNull ServerLevel level) {
        Brain<Villager> old = getBrain();
        old.stopAll(level, this);
        brain = old.copyWithoutBehaviors();
    }

    @Override
    protected void registerGoals() {
        HabitantGoals.register(this, goalSelector);
    }

    // ------------------------------------------------------------------ vie

    @Override
    protected void customServerAiStep() {
        super.customServerAiStep();
        if (level() instanceof ServerLevel sl) {
            long now = sl.getGameTime();
            if (data.bornDay < 0) {
                init(sl);
            }
            //reveil hors des heures de sommeil (habitant recharge endormi : aucun but ne le reveillerait)
            if (isSleeping() && HabitantSchedule.phase(sl.getDayTime(), data.has(HabitantData.Trait.EARLY_BIRD)) != HabitantSchedule.Phase.SLEEP) {
                stopSleeping();
            }
            if (now >= nextNeeds) {
                nextNeeds = now + 1000;
                updateNeeds(sl);
            }
        }
    }

    /** Premiere vie d'un habitant converti ou ne : traits, naissance (un converti a deja vecu 0 a 80 jours). */
    private void init(ServerLevel level) {
        long today = HabitantSchedule.day(level.getDayTime());
        data.traits.clear();
        data.traits.addAll(HabitantData.Trait.roll(getUUID()));
        data.bornDay = isBaby() ? today : today - Math.floorMod(getUUID().getLeastSignificantBits(), 81L);
    }

    private void updateNeeds(ServerLevel level) {
        long today = HabitantSchedule.day(level.getDayTime());
        Raid raid = level.getRaidAt(blockPosition());
        boolean hasJob = getBrain().getMemory(net.minecraft.world.entity.ai.memory.MemoryModuleType.JOB_SITE).isPresent();
        data.needs[HabitantNeeds.Need.FOOD.ordinal()] = HabitantNeeds.NEUTRAL;
        data.needs[HabitantNeeds.Need.SLEEP.ordinal()] = HabitantNeeds.sleep(today, data.sleptDay);
        data.needs[HabitantNeeds.Need.SAFETY.ordinal()] = HabitantNeeds.safety(today, data.hurtDay, raid != null && raid.isActive());
        data.needs[HabitantNeeds.Need.COMFORT.ordinal()] = HabitantNeeds.NEUTRAL;
        data.needs[HabitantNeeds.Need.WORK.ordinal()] = HabitantNeeds.work(hasJob,
              getVillagerData().getProfession() == VillagerProfession.NITWIT);
        boolean elder = "elder".equals(ageStage());
        if (entityData.get(ELDER) != elder) {
            entityData.set(ELDER, elder);
        }
    }

    /** Age affiche : enfant, adulte, ancien (60 jours de jeu et plus). */
    public String ageStage() {
        if (isBaby()) {
            return "child";
        }
        long today = HabitantSchedule.day(level().getDayTime());
        return data.bornDay >= 0 && today - data.bornDay >= 60 ? "elder" : "adult";
    }

    @Override
    public void startSleeping(@NotNull net.minecraft.core.BlockPos pos) {
        super.startSleeping(pos);
        data.sleptDay = HabitantSchedule.day(level().getDayTime());
        data.state = HabitantState.SLEEPING;
    }

    @Override
    public boolean hurt(@NotNull DamageSource source, float amount) {
        boolean hit = super.hurt(source, amount);
        if (hit && !level().isClientSide) {
            data.hurtDay = HabitantSchedule.day(level().getDayTime());
        }
        return hit;
    }

    @Override
    public @Nullable Villager getBreedOffspring(@NotNull ServerLevel level, @NotNull AgeableMob other) {
        double d = random.nextDouble();
        VillagerType type;
        if (d < 0.5) {
            type = VillagerType.byBiome(level.getBiome(blockPosition()));
        } else if (d < 0.75 || !(other instanceof Villager ov)) {
            type = getVillagerData().getType();
        } else {
            type = ov.getVillagerData().getType();
        }
        HabitantEntity baby = new HabitantEntity(HabitantTypes.HABITANT.get(), level, type);
        baby.finalizeSpawn(level, level.getCurrentDifficultyAt(baby.blockPosition()), MobSpawnType.BREEDING, null, null);
        baby.data.parents.add(getUUID());
        baby.data.parents.add(other.getUUID());
        data.children.add(baby.getUUID());
        if (other instanceof HabitantEntity oh) {
            oh.data.children.add(baby.getUUID());
            if (data.spouse == null && oh.data.spouse == null) {
                data.spouse = oh.getUUID();
                oh.data.spouse = getUUID();
            }
        }
        return baby;
    }

    // ------------------------------------------------------------------ sauvegarde

    @Override
    public void addAdditionalSaveData(@NotNull CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.put(KEY, data.save());
    }

    @Override
    public void readAdditionalSaveData(@NotNull CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        if (tag.contains(KEY)) {
            data.load(tag.getCompound(KEY));
        }
    }
}
