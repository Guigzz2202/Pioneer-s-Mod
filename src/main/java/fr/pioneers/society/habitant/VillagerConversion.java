package fr.pioneers.society.habitant;

import fr.pioneers.Pioneers;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.gametest.framework.GameTestServer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.level.Level;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.slf4j.Logger;
import com.mojang.logging.LogUtils;

/**
 * 1.1.0 (lot 1) : CONVERSION du villageois vanilla en Habitant. Un villageois de type {@code minecraft:villager} qui entre dans un monde
 * (generation d'un village, chargement d'un monde existant, guerison d'un zombie, oeuf, commande) est note, puis remplace au tick suivant
 * (jamais pendant le chargement d'un troncon) par un Habitant qui reprend TOUT son NBT : meme UUID (le registre d'affinite du village le
 * retrouve), capacites du mod (nom, peuple, souvenirs), metier, echanges, ragots, memoires (lit, poste). Il garde sa monture et sa laisse.
 * Les metiers d'autres mods ne sont pas convertis (H12). 16 conversions au plus par tick.
 * <p>Sur le serveur de GameTests, la conversion automatique est coupee (les tests des autres domaines gardent leur villageois) : les tests
 * de l'Habitant appellent {@link #convert} eux-memes.
 */
@Mod.EventBusSubscriber(modid = Pioneers.MODID)
public final class VillagerConversion {

    private static final Logger LOG = LogUtils.getLogger();
    private static final Deque<Pending> PENDING = new ArrayDeque<>();

    private record Pending(ResourceKey<Level> dim, UUID id) {
    }

    private VillagerConversion() {
    }

    /** 1.1.0 (lot 17) : etiquette d'entite d'un villageois qui reste vanilla (jamais converti : mesures, cartes d'aventure). */
    public static final String KEEP = "pioneers_vanilla";

    public static boolean auto(@Nullable MinecraftServer server) {
        return server != null && !(server instanceof GameTestServer);
    }

    @SubscribeEvent
    public static void onJoin(EntityJoinLevelEvent event) {
        Entity e = event.getEntity();
        if (!event.getLevel().isClientSide && e.getType() == EntityType.VILLAGER && auto(event.getLevel().getServer()) && !e.getTags().contains(KEEP)
            && e instanceof Villager v && !HabitantRole.foreign(v.getVillagerData().getProfession())) {
            PENDING.add(new Pending(event.getLevel().dimension(), e.getUUID()));
        }
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || PENDING.isEmpty()) {
            return;
        }
        for (int i = 0; i < 16 && !PENDING.isEmpty(); i++) {
            Pending p = PENDING.poll();
            ServerLevel level = event.getServer().getLevel(p.dim());
            Entity e = level == null ? null : level.getEntity(p.id());
            if (e instanceof Villager v && e.getType() == EntityType.VILLAGER && v.isAlive()) {
                if (v.isTrading()) {
                    PENDING.add(p);
                } else {
                    convert(level, v);
                }
            }
        }
    }

    /** Remplace ce villageois par un Habitant (meme UUID, meme NBT) ; renvoie l'Habitant, ou null si rien n'a ete fait. */
    @Nullable
    public static HabitantEntity convert(ServerLevel level, Villager v) {
        if (v instanceof HabitantEntity h) {
            return h;
        }
        HabitantEntity h = HabitantTypes.HABITANT.get().create(level);
        if (h == null) {
            return null;
        }
        if (v.isSleeping()) {
            v.stopSleeping();
        }
        Entity vehicle = v.getVehicle();
        Entity leash = v.getLeashHolder();
        if (vehicle != null) {
            v.stopRiding();
        }
        if (leash != null) {
            v.dropLeash(true, false);
        }
        CompoundTag tag = v.saveWithoutId(new CompoundTag());
        h.load(tag);
        v.discard();
        if (!level.addFreshEntity(h)) {
            //UUID encore connu (ne devrait pas arriver) : on garde l'habitant sous un autre identifiant plutot que de le perdre
            LOG.warn("Habitant {} : UUID deja pris, nouvel identifiant", v.getUUID());
            h.setUUID(net.minecraft.util.Mth.createInsecureUUID(level.getRandom()));
            if (!level.addFreshEntity(h)) {
                return null;
            }
        }
        if (vehicle != null && vehicle.isAlive()) {
            h.startRiding(vehicle, true);
        }
        if (leash != null && leash.isAlive()) {
            h.setLeashedTo(leash, true);
        }
        return h;
    }
}
