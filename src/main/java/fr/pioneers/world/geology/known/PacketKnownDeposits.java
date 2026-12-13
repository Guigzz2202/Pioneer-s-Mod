package fr.pioneers.world.geology.known;

import fr.pioneers.core.network.PacketRate;
import fr.pioneers.core.network.PiNetwork;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.PacketDistributor;

/**
 * 1.0.7 : paquets des filons connus ({@link KnownDeposits}) : {@link Sync} (serveur -> client : la liste de la dimension du joueur),
 * {@link Request} (client -> serveur : liste a jour, a l'ouverture de la carte), {@link Forget} (client -> serveur : oublier un filon).
 * Ajoutes EN FIN de {@link PiNetwork}.
 */
public final class PacketKnownDeposits {

    private PacketKnownDeposits() {
    }

    static void send(ServerPlayer player, Sync sync) {
        PiNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), sync);
    }

    /**
     * Un filon connu : region, minerai, chunk central, rayon (chunks), reserve restante et totale. 1.0.7 : {@code fluid} = gisement fluide
     * (reserves en mB, {@code pressure} en %).
     */
    public record Entry(boolean fluid, long region, ResourceLocation type, int centerX, int centerZ, int radius, int left, int reserve, int pressure) {

        void write(FriendlyByteBuf b) {
            b.writeBoolean(fluid);
            b.writeLong(region);
            b.writeResourceLocation(type);
            b.writeInt(centerX);
            b.writeInt(centerZ);
            b.writeByte(radius);
            b.writeVarInt(left);
            b.writeVarInt(reserve);
            b.writeByte(pressure);
        }

        static Entry read(FriendlyByteBuf b) {
            return new Entry(b.readBoolean(), b.readLong(), b.readResourceLocation(), b.readInt(), b.readInt(), b.readByte(), b.readVarInt(),
                  b.readVarInt(), b.readByte());
        }

        /** Bornes en blocs : x0, z0 (inclus), x1, z1 (exclus). */
        public int x0() {
            return (centerX - radius) << 4;
        }

        public int z0() {
            return (centerZ - radius) << 4;
        }

        public int x1() {
            return (centerX + radius + 1) << 4;
        }

        public int z1() {
            return (centerZ + radius + 1) << 4;
        }

        public int blockX() {
            return (centerX << 4) + 8;
        }

        public int blockZ() {
            return (centerZ << 4) + 8;
        }
    }

    /** Serveur -> client : les filons connus dans la dimension {@code dim}. */
    public record Sync(String dim, List<Entry> entries) {

        public void encode(FriendlyByteBuf buffer) {
            buffer.writeUtf(dim);
            buffer.writeVarInt(entries.size());
            for (Entry e : entries) {
                e.write(buffer);
            }
        }

        public static Sync decode(FriendlyByteBuf buffer) {
            String dim = buffer.readUtf();
            int n = Math.min(2 * KnownDeposits.MAX, buffer.readVarInt());
            List<Entry> list = new ArrayList<>(n);
            for (int i = 0; i < n; i++) {
                list.add(Entry.read(buffer));
            }
            return new Sync(dim, list);
        }

        public void handle(Supplier<NetworkEvent.Context> context) {
            DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> fr.pioneers.world.geology.known.client.KnownDepositsClient.receive(dim, entries));
        }
    }

    /** Client -> serveur : liste a jour (ouverture de la carte). */
    public record Request() {

        public void encode(FriendlyByteBuf buffer) {
        }

        public static Request decode(FriendlyByteBuf buffer) {
            return new Request();
        }

        public void handle(Supplier<NetworkEvent.Context> context) {
            ServerPlayer player = context.get().getSender();
            if (player != null && PacketRate.allow(player, PacketRate.DEPOSITS)) {
                KnownDeposits.sync(player);
            }
        }
    }

    /** Client -> serveur : oublier le filon (ou le gisement fluide) de cette region. */
    public record Forget(long region, boolean fluid) {

        public void encode(FriendlyByteBuf buffer) {
            buffer.writeLong(region);
            buffer.writeBoolean(fluid);
        }

        public static Forget decode(FriendlyByteBuf buffer) {
            return new Forget(buffer.readLong(), buffer.readBoolean());
        }

        public void handle(Supplier<NetworkEvent.Context> context) {
            ServerPlayer player = context.get().getSender();
            if (player != null) {
                KnownDeposits.forget(player, region, fluid);
            }
        }
    }
}
