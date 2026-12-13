package fr.pioneers.world.geology.known.client;

import fr.pioneers.client.minimap.DepositLayer;
import fr.pioneers.world.geology.known.PacketKnownDeposits;
import java.util.List;

/** 1.0.7 : cote client des filons connus : la liste recue va au calque « Filons » de la minimap ({@link DepositLayer}). */
public final class KnownDepositsClient {

    private KnownDepositsClient() {
    }

    public static void receive(String dim, List<PacketKnownDeposits.Entry> entries) {
        DepositLayer.accept(dim, entries);
    }
}
