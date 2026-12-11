package fr.pioneers.world.hunt;

import fr.pioneers.Pioneers;
import fr.pioneers.core.profile.PioneerApi;
import fr.pioneers.world.fauna.FaunaGroup;
import fr.pioneers.world.fauna.FaunaRegistry;
import fr.pioneers.world.fauna.FaunaSpecies;
import fr.pioneers.farm.animal.breed.BreedAnimal;
import fr.pioneers.world.pet.PiPets;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingDropsEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.jetbrains.annotations.Nullable;

/**
 * 1.0.5-beta (lot 10, specification §6.2, decision 10) : la COMPETENCE CHASSE, 17e du Carnet (donnees : T:rp/pioneer_data.py, cle
 * {@code hunting}) :
 * <ul>
 *   <li>XP : gibier sauvage abattu ({@code hunting.kill}, x 2 de loin a {@link HuntRules#FAR_SHOT} blocs, x 2 pour une bete dangereuse),
 *   troupeau trouve ({@code hunting.herd}, {@link HerdEvents}), DEPECAGE = chaque peau ou cuir tire du butin d'une bete abattue
 *   ({@code hunting.skin}) ; la Regle de la Main, la fatigue et les plafonds s'appliquent comme a tout gain ({@link PioneerApi#gain}) ;</li>
 *   <li>effets (progressifs, valeurs au niveau 10) : {@code hunting.yield} +30 % de viande et de cuir sur le gibier, {@code hunting.reload} -25 % de rechargement des armes a feu, {@code hunting.spread} -30 % de
 *   dispersion, {@code hunting.scent} +50 % de flair du chien ({@code HuntEvents.scentBonus}).</li>
 * </ul>
 * Gibier (1.0.7, faune sauvage du mod retiree) : bete des groupes GIBIER ou PREDATEURS du socle de faune, adulte, sans maitre, ni nommee,
 * ni en laisse, ni nuisible ({@code pioneers:cat_prey}) ; une bete d'elevage ({@link BreedAnimal}) seulement si elle est d'un troupeau.
 */
@Mod.EventBusSubscriber(modid = Pioneers.MODID)
public final class HuntSkill {

    private HuntSkill() {
    }

    public static final TagKey<Item> RAW_MEAT = TagKey.create(Registries.ITEM, Pioneers.rl("food/raw_meat"));
    public static final TagKey<Item> LEATHER = TagKey.create(Registries.ITEM, new net.minecraft.resources.ResourceLocation("forge", "leather"));

    // ------------------------------------------------------------------ effets

    /** Bonus de flair du maitre (crochet du chien). */
    public static double scentBonus(Player master) {
        return Math.max(0, PioneerApi.modifier(master, "hunting.scent"));
    }

    public static double yieldBonus(Player p) {
        return Math.max(0, PioneerApi.modifier(p, "hunting.yield"));
    }

    /** Bonus de rechargement (negatif : plus rapide). */
    public static double reloadBonus(Player p) {
        return Math.min(0, PioneerApi.modifier(p, "hunting.reload"));
    }

    /** Bonus de dispersion (negatif : plus precis). */
    public static double spreadBonus(Player p) {
        return Math.min(0, PioneerApi.modifier(p, "hunting.spread"));
    }

    // ------------------------------------------------------------------ gibier

    /** Gibier au sens de la competence (voir la classe). */
    public static boolean game(LivingEntity e) {
        if (e.isBaby() || e.hasCustomName() || e.getType().is(PiPets.CAT_PREY)
            || e instanceof net.minecraft.world.entity.TamableAnimal t && t.isTame() || e instanceof net.minecraft.world.entity.Mob m && m.isLeashed()) {
            return false;
        }
        FaunaSpecies s = FaunaRegistry.of(e);
        if (s == null || s.group != FaunaGroup.GAME && s.group != FaunaGroup.PREDATOR) {
            return false;
        }
        return !(e instanceof BreedAnimal) || e.getPersistentData().contains(fr.pioneers.world.fauna.FaunaCounter.HERD_TAG);
    }

    /** Bete dangereuse : predateur du socle de faune (loup, renard, ours polaire, ocelot). */
    public static boolean dangerous(LivingEntity e) {
        FaunaSpecies s = FaunaRegistry.of(e);
        return s != null && s.group == FaunaGroup.PREDATOR;
    }

    @Nullable
    static ServerPlayer hunter(LivingEntity victim, net.minecraft.world.damagesource.DamageSource source) {
        if (source.getEntity() instanceof ServerPlayer p) {
            return p;
        }
        return victim.getLastHurtByMob() instanceof ServerPlayer p ? p : null;
    }

    @SubscribeEvent
    public static void killed(LivingDeathEvent event) {
        LivingEntity v = event.getEntity();
        if (v.level().isClientSide || !game(v)) {
            return;
        }
        ServerPlayer p = hunter(v, event.getSource());
        if (p == null) {
            return;
        }
        double factor = HuntRules.killXp(1, p.distanceTo(v), dangerous(v));
        PioneerApi.gain(p, "hunting.kill", factor, null);
    }

    /** Butin du gibier : viande et cuir avec le bonus de la competence, XP de depecage. */
    @SubscribeEvent(priority = EventPriority.LOW)
    public static void drops(LivingDropsEvent event) {
        LivingEntity v = event.getEntity();
        if (v.level().isClientSide || !game(v)) {
            return;
        }
        ServerPlayer p = hunter(v, event.getSource());
        if (p == null) {
            return;
        }
        double bonus = yieldBonus(p);
        int hides = 0;
        for (ItemEntity ie : event.getDrops()) {
            ItemStack st = ie.getItem();
            boolean meat = st.is(RAW_MEAT), hide = st.is(Items.LEATHER) || st.is(Items.RABBIT_HIDE) || st.is(LEATHER);
            if (hide) {
                hides += st.getCount();
            }
            if ((meat || hide) && bonus > 0) {
                ItemStack n = st.copy();
                n.setCount(Math.min(n.getMaxStackSize(), HuntRules.yield(st.getCount(), bonus, v.getRandom().nextDouble())));
                ie.setItem(n);
            }
        }
        if (hides > 0) {
            PioneerApi.gain(p, "hunting.skin", hides, null);
        }
    }
}
