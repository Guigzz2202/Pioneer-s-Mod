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
import net.minecraft.world.item.ItemStack;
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

    /** 1.1.0 (lot 9) : bulle d'etat (0 aucune, 1 activite arretee, 2 maitrise : bloc metier au niveau 10). Change rarement. */
    private static final net.minecraft.network.syncher.EntityDataAccessor<Byte> BUBBLE = net.minecraft.network.syncher.SynchedEntityData
          .defineId(HabitantEntity.class, net.minecraft.network.syncher.EntityDataSerializers.BYTE);
    /** 1.1.0 (lot 3) : role affiche quand il vient d'un bloc metier ou d'un village de joueur (-1 = du metier vanilla). Change rarement. */
    private static final net.minecraft.network.syncher.EntityDataAccessor<Byte> ROLE = net.minecraft.network.syncher.SynchedEntityData
          .defineId(HabitantEntity.class, net.minecraft.network.syncher.EntityDataSerializers.BYTE);
    /** 1.1.0 (lot 10) : l'objet qui lui manque (montre dans la bulle) ; vide sinon. Change rarement. */
    private static final net.minecraft.network.syncher.EntityDataAccessor<ItemStack> NEED = net.minecraft.network.syncher.SynchedEntityData
          .defineId(HabitantEntity.class, net.minecraft.network.syncher.EntityDataSerializers.ITEM_STACK);

    private final HabitantData data = new HabitantData();
    /** 1.1.0 (lot 4) : sur l'echelle d'un puits (gravite coupee par le but de travail) ; non sauve : au chargement il retombe. */
    public boolean climbing;
    private long nextNeeds, nextGreet;
    /** 1.1.0 (lot 19) : prochaine recherche d'une cloche ({@code HabitantPlaces.bell}). */
    public long nextBell;
    @Nullable
    private HabitantLook look;
    /** Reglages du village de joueur (horaires), relus avec les besoins ; null hors d'un village de joueur. */
    @Nullable
    private fr.pioneers.society.village.hall.VillageSettings settings;

    public HabitantEntity(EntityType<? extends HabitantEntity> type, Level level) {
        super(type, level);
        //1.1.0 (lot 3) : l'outil en main est une copie de la case Outil du bloc metier : jamais lache a la mort
        setDropChance(net.minecraft.world.entity.EquipmentSlot.MAINHAND, 0.0F);
    }

    public HabitantEntity(EntityType<? extends HabitantEntity> type, Level level, VillagerType villagerType) {
        super(type, level, villagerType);
        setDropChance(net.minecraft.world.entity.EquipmentSlot.MAINHAND, 0.0F);
    }

    public HabitantData data() {
        return data;
    }

    @Override
    protected void defineSynchedData() {
        super.defineSynchedData();
        entityData.define(ELDER, false);
        entityData.define(ROLE, (byte) -1);
        entityData.define(BUBBLE, (byte) 0);
        entityData.define(NEED, ItemStack.EMPTY);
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
        byte r = entityData.get(ROLE);
        if (r >= 0 && r < HabitantRole.values().length) {
            return HabitantRole.values()[r];
        }
        return HabitantRole.of(getVillagerData().getProfession());
    }

    public int bubble() {
        return entityData.get(BUBBLE);
    }

    /** 1.1.0 (lot 9) : pose la bulle (serveur), envoyee seulement si elle change. */
    public void bubble(int b) {
        if (entityData.get(BUBBLE) != (byte) b) {
            entityData.set(BUBBLE, (byte) b);
        }
    }

    public ItemStack need() {
        return entityData.get(NEED);
    }

    /** 1.1.0 (lot 10) : l'objet qui manque (serveur), envoye seulement s'il change. */
    public void need(ItemStack s) {
        ItemStack cur = entityData.get(NEED);
        if (s.isEmpty() ? !cur.isEmpty() : !ItemStack.isSameItem(cur, s)) {
            entityData.set(NEED, s.isEmpty() ? ItemStack.EMPTY : s.copyWithCount(1));
        }
    }

    /** 1.1.0 (lot 3) : recalcule le role (serveur) et ne l'envoie qu'au changement. */
    public void syncRole() {
        HabitantRole role = serverRole();
        byte b = data.jobKind == null && data.village == null ? (byte) -1 : (byte) role.ordinal();
        if (entityData.get(ROLE) != b) {
            entityData.set(ROLE, b);
        }
    }

    private HabitantRole serverRole() {
        //1.1.0 (lot 3) : dans un village de joueur, le role vient du bloc metier ; sinon du metier vanilla (villages sauvages)
        if (data.jobKind != null) {
            fr.pioneers.society.village.job.JobKind k = fr.pioneers.society.village.job.JobKind.byId(data.jobKind);
            if (k != null) {
                return k.role;
            }
        }
        if (data.village != null) {
            return HabitantRole.UNEMPLOYED;
        }
        return HabitantRole.of(getVillagerData().getProfession());
    }

    /** Humeur 0..10 : moyenne des besoins, +1 un jour de fete ou de cadeau (lots 14, 15), -2 en deuil (lot 14). */
    public int mood() {
        long today = HabitantSchedule.day(level().getDayTime());
        return HabitantNeeds.mood(data.needs, data.festDay == today || data.giftDay == today, today <= data.mournUntil);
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
            if (data.bornDay == HabitantData.UNBORN) {
                init(sl);
            }
            if (!climbing && isNoGravity()) {
                setNoGravity(false);
            }
            //reveil hors des heures de sommeil (habitant recharge endormi : aucun but ne le reveillerait)
            if (isSleeping() && phase() != HabitantSchedule.Phase.SLEEP) {
                stopSleeping();
            }
            if (now >= nextNeeds) {
                //1.1.0 (lot 17) : a 5 % pres : des habitants arrives ensemble ne relisent pas tous leurs besoins au meme tick
                nextNeeds = now + 975 + getRandom().nextInt(51);
                updateNeeds(sl);
            }
        }
    }

    /**
     * 1.1.0 (lot 11) : identite (village, peuple, nom) donnee tout de suite si elle ne l'est pas encore : elle l'est d'ordinaire au tick
     * suivant l'arrivee dans le monde ({@code Villagers.onJoin}), trop tard pour le journal, les annonces et la liste des ouvriers.
     */
    public void identity(ServerLevel level) {
        if (!fr.pioneers.society.village.VillagerLore.get(this).identified) {
            fr.pioneers.society.village.Villagers.identify(level, this);
        }
    }

    /** Moment de la journee (horaires du village de joueur s'il en a un). */
    public HabitantSchedule.Phase phase() {
        boolean early = data.has(HabitantData.Trait.EARLY_BIRD);
        var st = settings;
        if (st == null) {
            return HabitantSchedule.phase(level().getDayTime(), early);
        }
        HabitantSchedule.Phase p = HabitantSchedule.phase(level().getDayTime(), early, st.wake, st.workStart, st.workEnd, st.sleep);
        //1.1.0 (lot 15) : Garde de nuit : il travaille aux heures du sommeil et dort aux heures du travail
        if (data.nightWatch) {
            return p == HabitantSchedule.Phase.SLEEP ? HabitantSchedule.Phase.WORK : p == HabitantSchedule.Phase.WORK ? HabitantSchedule.Phase.SLEEP : p;
        }
        //1.1.0 (lot 14) : jour de repos (reglage de l'HDV) : un jour sur sept, le travail devient du temps libre
        if (p == HabitantSchedule.Phase.WORK && st.restDay && HabitantSchedule.restDay(HabitantSchedule.day(level().getDayTime()))) {
            return HabitantSchedule.Phase.LEISURE;
        }
        return p;
    }

    @Nullable
    public fr.pioneers.society.village.hall.VillageSettings villageSettings() {
        return settings;
    }

    /** 1.1.0 (lot 2) : rattachement au village de joueur ou il vit, et resume de l'habitant dans le registre du village (fiche de l'HDV). */
    private void village(ServerLevel level) {
        //1.1.0 (lot 11) : son nom avant tout journal ou annonce (sinon le nom de type, une cle de langue sans texte)
        identity(level);
        var data2 = fr.pioneers.society.village.hall.PlayerVillages.get(level.getServer());
        var v = data2.of(data.village);
        if (v == null && data.village != null) {
            data.village = null;
        }
        if (v == null && !data.leaving) {
            var here = data2.at(level, blockPosition());
            //1.1.0 (lot 17) : au coeur d'un village sauvage, il ne rejoint pas de lui-meme le village pose par-dessus (recrutement chez le
            //Representant) ; les habitants d'un village fonde au Tableau rejoignent celui de leur fondateur
            if (here != null && here.habitants.size() < fr.pioneers.society.village.hall.VillageRules.MAX_HABITANTS
                && fr.pioneers.society.village.WildVillages.mayJoin(level, this, here)) {
                v = here;
                data.village = here.founder;
                here.log(HabitantSchedule.day(level.getDayTime()), "hall.pioneers.log.joined", getName().getString());
            }
        }
        settings = v == null ? null : v.settings;
        if (v != null) {
            net.minecraft.nbt.CompoundTag sum = new net.minecraft.nbt.CompoundTag();
            sum.putString("name", net.minecraft.network.chat.Component.Serializer.toJson(getName()));
            sum.putString("role", role().id());
            sum.putString("state", data.state.id());
            sum.putInt("mood", mood());
            sum.putString("age", ageStage());
            //1.1.0 (lot 14) : soirs malheureux (plan du village : « ce qui bloque »)
            sum.putInt("low", data.lowDays);
            v.habitants.put(getUUID(), sum);
            data2.setDirty();
        }
    }

    @Override
    public void die(@NotNull DamageSource source) {
        if (level() instanceof ServerLevel sl && data.job != null && sl.isLoaded(data.job)
            && sl.getBlockEntity(data.job) instanceof fr.pioneers.society.village.job.JobTile t) {
            t.release(getUUID());
        }
        //1.1.0 (lot 14) : la famille en deuil trois jours
        if (level() instanceof ServerLevel sl) {
            long today = HabitantSchedule.day(sl.getDayTime());
            java.util.List<java.util.UUID> family = new java.util.ArrayList<>(data.parents);
            family.addAll(data.children);
            if (data.spouse != null) {
                family.add(data.spouse);
            }
            for (java.util.UUID u : family) {
                if (sl.getEntity(u) instanceof HabitantEntity o && o.isAlive()) {
                    o.data.mournUntil = today + 3;
                    if (getUUID().equals(o.data.spouse)) {
                        o.data.spouse = null;
                    }
                }
            }
        }
        if (level() instanceof ServerLevel sl && data.village != null) {
            var data2 = fr.pioneers.society.village.hall.PlayerVillages.get(sl.getServer());
            var v = data2.of(data.village);
            if (v != null) {
                v.habitants.remove(getUUID());
                v.log(HabitantSchedule.day(sl.getDayTime()), "hall.pioneers.log.died", getName().getString());
                data2.setDirty();
                fr.pioneers.society.village.map.VillageNotices.notify(sl.getServer(), v, fr.pioneers.society.village.map.VillageNotices.Kind.DEATH,
                      net.minecraft.network.chat.Component.translatable("village.pioneers.notice.death", getName()));
            }
        }
        super.die(source);
    }

    /** Premiere vie d'un habitant converti ou ne : traits, naissance (un converti a deja vecu 0 a 80 jours). */
    private void init(ServerLevel level) {
        long today = HabitantSchedule.day(level.getDayTime());
        data.traits.clear();
        data.traits.addAll(HabitantData.Trait.roll(getUUID()));
        data.bornDay = isBaby() ? today : today - Math.floorMod(getUUID().getLeastSignificantBits(), 81L);
    }

    private void updateNeeds(ServerLevel level) {
        //1.1.0 (lot 6) : le village d'abord (le repas a la Cuisine en depend)
        village(level);
        long today = HabitantSchedule.day(level.getDayTime());
        Raid raid = level.getRaidAt(blockPosition());
        boolean hasJob = data.job != null || getBrain().getMemory(net.minecraft.world.entity.ai.memory.MemoryModuleType.JOB_SITE).isPresent();
        data.needs[HabitantNeeds.Need.FOOD.ordinal()] = HabitantNeeds.food(today, data.ateDay, eat(level, today));
        data.needs[HabitantNeeds.Need.SLEEP.ordinal()] = HabitantNeeds.sleep(today, data.sleptDay);
        data.needs[HabitantNeeds.Need.SAFETY.ordinal()] = HabitantNeeds.safety(today, data.hurtDay, raid != null && raid.isActive());
        //1.1.0 (lot 14) : confort de la Maison ou il dort (village de joueur ; ailleurs neutre)
        data.comfort = data.village == null ? HabitantNeeds.NEUTRAL
                                            : HabitantComfort.of(level, fr.pioneers.society.habitant.ai.HabitantPois.home(level, this, false));
        data.needs[HabitantNeeds.Need.COMFORT.ordinal()] = data.comfort;
        //1.1.0 (lot 15) : Garde de nuit (reglage de son Poste)
        data.nightWatch = data.job != null && "guard_post".equals(data.jobKind) && level.isLoaded(data.job)
                          && level.getBlockEntity(data.job) instanceof fr.pioneers.society.village.job.JobTile gt && gt.settings.getBoolean("night");
        data.needs[HabitantNeeds.Need.WORK.ordinal()] = HabitantNeeds.work(hasJob,
              getVillagerData().getProfession() == VillagerProfession.NITWIT);
        syncRole();
        boolean elder = "elder".equals(ageStage());
        if (entityData.get(ELDER) != elder) {
            entityData.set(ELDER, elder);
        }
        //1.1.0 (lot 14) : releve du soir (des 20 h) : malheureux trois soirs de suite, il quitte le village
        if (data.village != null && !data.leaving && !isBaby() && data.lowChecked < today && HabitantSchedule.hour(level.getDayTime()) >= 20) {
            data.lowChecked = today;
            data.lowDays = mood() <= HabitantNeeds.UNHAPPY ? data.lowDays + 1 : 0;
            if (data.lowDays >= HabitantNeeds.LEAVE_DAYS) {
                leave(level);
            }
        }
    }

    /**
     * 1.1.0 (lot 14) : il quitte le village (trop malheureux) : poste et lit rendus, annonce aux gestionnaires et journal de l'HDV, puis il
     * s'en va a pied ({@code HabitantGoals.Leave}) et disparait loin de l'hotel de ville.
     */
    public void leave(ServerLevel level) {
        if (data.job != null && level.isLoaded(data.job) && level.getBlockEntity(data.job) instanceof fr.pioneers.society.village.job.JobTile t) {
            t.release(getUUID());
        }
        fr.pioneers.society.village.job.JobService.unassign(this);
        getBrain().getMemory(net.minecraft.world.entity.ai.memory.MemoryModuleType.HOME).ifPresent(g -> {
            if (g.dimension() == level.dimension()) {
                fr.pioneers.society.habitant.ai.HabitantPois.release(level, g.pos());
            }
        });
        getBrain().eraseMemory(net.minecraft.world.entity.ai.memory.MemoryModuleType.HOME);
        var data2 = fr.pioneers.society.village.hall.PlayerVillages.get(level.getServer());
        var v = data2.of(data.village);
        if (v != null) {
            v.habitants.remove(getUUID());
            v.log(HabitantSchedule.day(level.getDayTime()), "hall.pioneers.log.left", getName().getString());
            data2.setDirty();
            fr.pioneers.society.village.map.VillageNotices.notify(level.getServer(), v, fr.pioneers.society.village.map.VillageNotices.Kind.DEPARTURE,
                  net.minecraft.network.chat.Component.translatable("village.pioneers.notice.left", getName()));
        }
        data.village = null;
        data.leaving = true;
        data.state = HabitantState.LEAVING;
        settings = null;
        syncRole();
    }

    /**
     * 1.1.0 (lot 6) : repas a la Cuisine du village (une fois par jour, a partir de midi) : un aliment pris dans son stockage. Vrai si le
     * village a une Cuisine (le besoin compte alors) ; le repas ne se prend que si la Cuisine en a.
     */
    private boolean eat(ServerLevel level, long today) {
        if (data.village == null) {
            return false;
        }
        boolean kitchen = false;
        for (fr.pioneers.society.village.parcel.Parcel p : fr.pioneers.society.village.parcel.ParcelData.get(level).of(data.village)) {
            net.minecraft.core.BlockPos jb = p.jobBlock();
            if (jb == null || !level.isLoaded(jb) || !(level.getBlockEntity(jb) instanceof fr.pioneers.society.village.job.JobTile t)
                || t.kind() != fr.pioneers.society.village.job.JobKind.VILLAGE_KITCHEN) {
                continue;
            }
            kitchen = true;
            //1.1.0 (lot 14) : le repas se prend assis a la Cuisine a midi (HabitantGoals.Meal) ; a partir de 14 h, un habitant qui l'a manque
            //mange quand meme
            if (data.ateDay < today && HabitantSchedule.hour(level.getDayTime()) >= 14) {
                net.minecraft.world.item.ItemStack meal = t.take(level, net.minecraft.world.item.ItemStack::isEdible, 1);
                if (!meal.isEmpty()) {
                    data.ateDay = today;
                    return true;
                }
            }
        }
        return kitchen;
    }

    /** Age affiche : enfant, adulte, ancien (60 jours de jeu et plus). */
    public String ageStage() {
        if (isBaby()) {
            return "child";
        }
        long today = HabitantSchedule.day(level().getDayTime());
        return data.bornDay != HabitantData.UNBORN && today - data.bornDay >= 60 ? "elder" : "adult";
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

    // ------------------------------------------------------------------ 1.1.0 (lot 19) : voix

    /** Sa voix ({@link HabitantVoices} : six voix, tiree de l'UUID) dit une replique de cette sorte. */
    public void voice(String kind, float volume) {
        if (!isSilent()) {
            level().playSound(null, getX(), getEyeY(), getZ(), HabitantVoices.get(look().voice(), kind), getSoundSource(), volume, getVoicePitch());
        }
    }

    /** Salue un joueur proche, une fois par minute et demie au plus. */
    public void greet() {
        long now = level().getGameTime();
        if (now >= nextGreet && !isSleeping() && level().getNearestPlayer(this, 5) != null) {
            nextGreet = now + 1800;
            voice("greet", 0.8F);
        }
    }

    /** Hauteur propre a chacun ; plus aigue pour un enfant, plus grave pour un ancien. */
    @Override
    public float getVoicePitch() {
        float own = 0.95F + Math.floorMod(getUUID().getMostSignificantBits() >>> 7, 11L) * 0.01F;
        return (isBaby() ? own + 0.32F : entityData.get(ELDER) ? own - 0.07F : own) + (random.nextFloat() - 0.5F) * 0.04F;
    }

    @Override
    public int getAmbientSoundInterval() {
        return 360;
    }

    @Override
    protected @Nullable net.minecraft.sounds.SoundEvent getAmbientSound() {
        return isSleeping() ? null : HabitantVoices.get(look().voice(), isTrading() ? "talk" : "ambient");
    }

    @Override
    protected net.minecraft.sounds.SoundEvent getHurtSound(@NotNull DamageSource source) {
        return HabitantVoices.get(look().voice(), "hurt");
    }

    @Override
    protected net.minecraft.sounds.SoundEvent getDeathSound() {
        return HabitantVoices.get(look().voice(), "death");
    }

    @Override
    public net.minecraft.sounds.@NotNull SoundEvent getNotifyTradeSound() {
        return HabitantVoices.get(look().voice(), "yes");
    }

    @Override
    protected net.minecraft.sounds.@NotNull SoundEvent getTradeUpdatedSound(boolean yes) {
        return HabitantVoices.get(look().voice(), yes ? "yes" : "no");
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
