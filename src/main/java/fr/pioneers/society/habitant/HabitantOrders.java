package fr.pioneers.society.habitant;

import fr.pioneers.core.profile.RpActions;
import fr.pioneers.core.profile.RpNet;
import fr.pioneers.society.village.hall.PlayerVillages;
import fr.pioneers.society.village.hall.VillageAccess;
import fr.pioneers.society.village.job.JobTile;
import fr.pioneers.society.village.job.JobTools;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;

/**
 * 1.1.0 (lot 15) : ce que le joueur fait AVEC un habitant de son village (droit de gerer le village) : lui DONNER l'objet en main
 * (Maj + clic droit : un plat, il le mange ; l'outil de son metier, il le prend ; le reste va au coffre de son metier ; humeur +1 le jour du
 * cadeau), lui donner un ORDRE depuis sa fiche (le suivre, attendre ici, reprendre sa journee ; une demi-journee de jeu au plus), le
 * RENOMMER, et ouvrir sa fiche a distance depuis le plan du village.
 */
public final class HabitantOrders {

    /** Duree d'un ordre (une demi-journee de jeu). */
    public static final long ORDER_TICKS = 12000;
    public static final String FOLLOW = "follow", STAY = "stay";

    private HabitantOrders() {
    }

    public static void init() {
        RpNet.onServer(RpActions.VILLAGER_ORDER, HabitantOrders::order);
        RpNet.onServer(RpActions.VILLAGER_RENAME, HabitantOrders::rename);
        RpNet.onServer(RpActions.VILLAGER_REMOTE, HabitantOrders::remote);
    }

    /** Le joueur gere-t-il le village de cet habitant ? */
    public static boolean manages(ServerLevel level, ServerPlayer player, HabitantEntity h) {
        //lot 20 : embauche avant le prochain releve du village : celui de son bloc metier
        PlayerVillages all = PlayerVillages.get(level.getServer());
        PlayerVillages.Village v = h.data().village != null ? all.of(h.data().village) : h.data().job != null ? all.at(level, h.data().job) : null;
        return v != null && VillageAccess.manage(level.getServer(), player.getUUID(), v);
    }

    @Nullable
    static HabitantEntity target(ServerPlayer player, CompoundTag t, double range) {
        if (!(player.level() instanceof ServerLevel level)) {
            return null;
        }
        Entity e = level.getEntity(t.getInt("entity"));
        if (!(e instanceof HabitantEntity h) || !h.isAlive() || player.distanceToSqr(h) > range * range || !manages(level, player, h)) {
            return null;
        }
        return h;
    }

    // ------------------------------------------------------------------ donner

    /**
     * Donne au habitant l'objet que le joueur tient (un seul) ; rend la cle du message (ou null : rien n'est pris). Un plat : il le mange
     * tout de suite (repas du jour) ; l'outil de son metier : case Outil si elle est vide, sinon le coffre du metier ; autre chose : le coffre
     * du metier s'il en a un. Humeur +1 le jour d'un cadeau.
     */
    @Nullable
    public static String give(ServerLevel level, ServerPlayer player, HabitantEntity h, ItemStack held) {
        if (held.isEmpty() || !manages(level, player, h)) {
            return null;
        }
        long today = HabitantSchedule.day(level.getDayTime());
        ItemStack one = held.copyWithCount(1);
        String key;
        if (one.isEdible()) {
            h.data().ateDay = today;
            h.data().needs[HabitantNeeds.Need.FOOD.ordinal()] = 100;
            h.playSound(SoundEvents.GENERIC_EAT, 0.8F, 1F);
            key = "habitant.pioneers.gift.eat";
        } else {
            JobTile t = job(level, h);
            int slot = t == null ? -1 : JobTools.slotFor(level, t, one);
            if (t == null) {
                return "habitant.pioneers.gift.no_job";
            } else if (slot >= 0 && !ItemStack.isSameItemSameTags(t.tool.getStackInSlot(slot), one)) {
                //lot 20 : il prend l'outil donne ; celui qu'il avait revient au joueur
                boolean swap = !t.tool.getStackInSlot(slot).isEmpty();
                fr.pioneers.society.village.job.JobService.give(player, JobTools.put(t, slot, one));
                h.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, one.copy());
                h.setDropChance(net.minecraft.world.entity.EquipmentSlot.MAINHAND, 0F);
                key = swap ? "habitant.pioneers.gift.tool_swap" : "habitant.pioneers.gift.tool";
            } else if (t.hasStorage(level) && t.store(level, one.copy()).isEmpty()) {
                t.setChanged();
                key = "habitant.pioneers.gift.stored";
            } else {
                return "habitant.pioneers.gift.refused";
            }
        }
        held.shrink(1);
        h.data().giftDay = today;
        h.voice("yes", 1F);
        return key;
    }

    /** Bloc metier (charge) de cet habitant, ou null. */
    @Nullable
    static JobTile job(ServerLevel level, HabitantEntity h) {
        BlockPos p = h.data().job;
        return p != null && level.isLoaded(p) && level.getBlockEntity(p) instanceof JobTile t && t.kind() != null ? t : null;
    }

    /** 1.1.0 (lot 20) : l'objet tenu est-il l'outil qui MANQUE a son metier (un simple clic droit le lui donne) ? */
    public static boolean wantsTool(ServerLevel level, HabitantEntity h, ItemStack held) {
        JobTile t = held.isEmpty() ? null : job(level, h);
        int slot = t == null ? -1 : JobTools.slotFor(level, t, held);
        return slot >= 0 && t.tool.getStackInSlot(slot).isEmpty();
    }

    // ------------------------------------------------------------------ ordres

    static void order(ServerPlayer player, CompoundTag t) {
        HabitantEntity h = target(player, t, 64);
        if (h == null) {
            return;
        }
        apply(h, t.getString("order"), player);
        player.displayClientMessage(Component.translatable("habitant.pioneers.order_msg." + (h.data().order.isEmpty() ? "none" : h.data().order),
              h.getName()), true);
        fr.pioneers.society.village.Villagers.refresh(player.serverLevel(), player, h);
    }

    /** Donne l'ordre (vide = reprendre sa journee). */
    public static void apply(HabitantEntity h, String order, ServerPlayer player) {
        HabitantData d = h.data();
        if (FOLLOW.equals(order) || STAY.equals(order)) {
            d.order = order;
            d.orderPlayer = player.getUUID();
            d.orderUntil = h.level().getGameTime() + ORDER_TICKS;
            d.stayPos = h.blockPosition().immutable();
        } else {
            d.order = "";
            d.orderPlayer = null;
            d.stayPos = null;
        }
    }

    /** L'ordre en cours (vide s'il n'y en a pas ou s'il a expire). */
    public static String current(HabitantEntity h) {
        HabitantData d = h.data();
        if (!d.order.isEmpty() && h.level().getGameTime() > d.orderUntil) {
            d.order = "";
            d.orderPlayer = null;
            d.stayPos = null;
        }
        return d.order;
    }

    // ------------------------------------------------------------------ nom, fiche a distance

    static void rename(ServerPlayer player, CompoundTag t) {
        HabitantEntity h = target(player, t, 64);
        if (h == null) {
            return;
        }
        String n = t.getString("name").trim();
        if (n.isEmpty()) {
            return;
        }
        n = n.length() > 24 ? n.substring(0, 24) : n;
        fr.pioneers.society.village.VillagerLore lore = fr.pioneers.society.village.VillagerLore.get(h);
        lore.name = n;
        h.setCustomName(lore.displayName());
        fr.pioneers.society.village.Villagers.refresh(player.serverLevel(), player, h);
    }

    /** Fiche d'un habitant du village ouverte depuis le plan (charge, meme dimension, droit de gerer). */
    static void remote(ServerPlayer player, CompoundTag t) {
        if (!(player.level() instanceof ServerLevel level) || !t.hasUUID("id")) {
            return;
        }
        if (level.getEntity(t.getUUID("id")) instanceof HabitantEntity h && h.isAlive() && manages(level, player, h)) {
            fr.pioneers.society.village.Villagers.refresh(level, player, h);
        }
    }
}
