package fr.pioneers.world.geology.scanner;

import fr.pioneers.core.network.PiNetwork;
import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.PacketDistributor;

/**
 * 1.0.7 : paquets du scanner de gisements. {@link Request} (client -> serveur) : balayer pour ce type de gisement avec le scanner tenu dans
 * cette main ; {@link Result} (serveur -> client) : avancement, puis gisement trouve (coordonnees, distance) ou rien. Ajoutes EN FIN de
 * {@link PiNetwork}.
 */
public final class PacketDepositScan {

    private PacketDepositScan() {
    }

    /** Etats d'un {@link Result}. */
    public static final int PROGRESS = 0, FOUND = 1, NONE = 2, NO_ENERGY = 3, BUSY = 4, UNKNOWN = 5;

    static void send(ServerPlayer player, Result result) {
        PiNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), result);
    }

    /** Client -> serveur : balayer pour {@code type} (gisement fluide si {@code fluid}) avec le scanner de la main {@code offhand}. */
    public record Request(ResourceLocation type, boolean fluid, boolean offhand) {

        public void encode(FriendlyByteBuf buffer) {
            buffer.writeResourceLocation(type);
            buffer.writeBoolean(fluid);
            buffer.writeBoolean(offhand);
        }

        public static Request decode(FriendlyByteBuf buffer) {
            return new Request(buffer.readResourceLocation(), buffer.readBoolean(), buffer.readBoolean());
        }

        public void handle(Supplier<NetworkEvent.Context> context) {
            ServerPlayer player = context.get().getSender();
            if (player != null) {
                DepositLocator.request(player, offhand ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND, type, fluid);
            }
        }
    }

    /**
     * Serveur -> client : {@code status} ({@link #PROGRESS} avec {@code percent}, {@link #FOUND} avec la position et la distance,
     * {@link #NONE}, {@link #NO_ENERGY} avec le cout dans {@code distance}, {@link #BUSY}, {@link #UNKNOWN}) ; {@code range} : portee du
     * balayage.
     */
    public record Result(int status, ResourceLocation type, boolean fluid, int percent, int x, int y, int z, int distance, int range) {

        public void encode(FriendlyByteBuf buffer) {
            buffer.writeByte(status);
            buffer.writeResourceLocation(type);
            buffer.writeBoolean(fluid);
            buffer.writeByte(percent);
            buffer.writeInt(x);
            buffer.writeInt(y);
            buffer.writeInt(z);
            buffer.writeVarInt(distance);
            buffer.writeVarInt(range);
        }

        public static Result decode(FriendlyByteBuf buffer) {
            return new Result(buffer.readByte(), buffer.readResourceLocation(), buffer.readBoolean(), buffer.readByte(), buffer.readInt(), buffer.readInt(),
                  buffer.readInt(), buffer.readVarInt(), buffer.readVarInt());
        }

        public void handle(Supplier<NetworkEvent.Context> context) {
            DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> fr.pioneers.world.geology.scanner.client.DepositScannerClient.receive(this));
        }
    }
}
