package fr.pioneers.society.village;

import fr.pioneers.Pioneers;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.common.Mod;

/** 1.9 (MAJ RP, bloc 3) : chargement des villages (registres, donnees, regles). */
@Mod.EventBusSubscriber(modid = Pioneers.MODID)
public final class VillageBootstrap {

    private VillageBootstrap() {
    }

    public static void init(IEventBus modBus) {
        VillageBlocks.init();
        //1.1.0 (lot 1) : l'Habitant remplace le villageois vanilla
        fr.pioneers.society.habitant.HabitantTypes.init(modBus);
        //1.1.0 (lot 2) : hotel de ville, parcelles
        fr.pioneers.society.village.hall.HallBlocks.init();
        fr.pioneers.society.village.hall.HallService.init();
        //1.1.0 (lot 3) : blocs metier et blocs de zone
        fr.pioneers.society.village.job.JobBlocks.init();
        //1.1.0 (lot 8) : recrutement, voyageurs
        fr.pioneers.society.village.hall.VillageLife.init();
        VillageItems.init();
        Villagers.init();
        Villages.init();
    }

    @net.minecraftforge.eventbus.api.SubscribeEvent
    public static void reload(net.minecraftforge.event.AddReloadListenerEvent event) {
        event.addListener(VillageCatalog.VillageListener.INSTANCE);
        event.addListener(VillageCatalog.DialogueListener.INSTANCE);
        event.addListener(VillageCatalog.DictonListener.INSTANCE);
    }
}
