package fr.pioneers.society.habitant;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;

/**
 * 1.1.0 (lot 1) : ce que la fiche du villageois montre en plus pour un Habitant (sous-cle {@code habitant} du paquet de la fiche) : role,
 * age, etat, humeur et besoins, traits, conjoint et enfants.
 */
public final class HabitantView {

    private HabitantView() {
    }

    public static CompoundTag tag(ServerLevel level, HabitantEntity h) {
        HabitantData d = h.data();
        CompoundTag t = new CompoundTag();
        t.putString("role", h.role().id());
        t.putString("age", h.ageStage());
        t.putString("state", d.state.id());
        //1.1.0 (lot 9) : raison d'arret de son activite (fiche)
        if (!h.data().jobStatus.isEmpty()) {
            t.putString("jobStatus", h.data().jobStatus);
        }
        t.putInt("mood", h.mood());
        t.putIntArray("needs", d.needs.clone());
        ListTag tr = new ListTag();
        for (HabitantData.Trait x : d.traits) {
            tr.add(StringTag.valueOf(x.id()));
        }
        t.put("traits", tr);
        if (d.spouse != null) {
            Entity s = level.getEntity(d.spouse);
            t.putString("spouse", Component.Serializer.toJson(s != null ? s.getName() : Component.literal("?")));
        }
        t.putInt("children", d.children.size());
        return t;
    }
}
