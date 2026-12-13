package fr.pioneers.world.geology.scanner;

import fr.pioneers.Pioneers;
import fr.pioneers.equipment.gear.electric.ElectricCharge;
import fr.pioneers.world.geology.DepositType;
import fr.pioneers.world.geology.DepositTypes;
import fr.pioneers.world.geology.Deposits;
import fr.pioneers.world.geology.fluid.FluidDepositType;
import fr.pioneers.world.geology.fluid.FluidDepositTypes;
import fr.pioneers.world.geology.fluid.FluidDeposits;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.jetbrains.annotations.Nullable;

/**
 * 1.0.7 : balayage du scanner de gisements, comme un {@code /locate} : regions de gisements parcourues en anneaux autour du joueur (les plus
 * proches d'abord), jusqu'a ce qu'aucun anneau restant ne puisse contenir plus proche que le meilleur trouve, ou jusqu'a la portee. Seuls les
 * gisements du type demande et encore exploitables comptent. Le travail est etale sur les ticks du serveur ({@link #BUDGET_NS} par tick
 * pour tous les balayages ; une region = un tirage de biome, sans charger de chunk) ; le client recoit l'avancement puis le resultat
 * ({@link PacketDepositScan.Result}). Un balayage par joueur ; il s'arrete si le joueur part ou change de dimension.
 * <p>
 * 1.0.7 (le sismographe est fusionne dans le scanner) : il cherche aussi les gisements FLUIDES (petrole, gaz, saumure, eau, lave ;
 * regions de 12 x 12 chunks de {@link FluidDeposits}) ; un gisement fluide trouve donne le progres « Echo » de la chimie.
 */
@Mod.EventBusSubscriber(modid = Pioneers.MODID)
public final class DepositLocator {

    /** Temps de calcul accorde par tick a tous les balayages (ns). */
    public static final long BUDGET_NS = 3_000_000L;
    /** Avancement envoye au client toutes les {@code PROGRESS_TICKS} ticks. */
    private static final int PROGRESS_TICKS = 10;

    private static final Map<UUID, Search> JOBS = new LinkedHashMap<>();

    private DepositLocator() {
    }

    /** Gisement trouve : le gisement ({@link Deposits.Deposit} ou {@link FluidDeposits.Deposit}), sa distance, son chunk central. */
    public record Found(Object deposit, double distance, int centerX, int centerZ) {
    }

    /** Un balayage : anneaux de regions autour de {@code origin}, pour un minerai ({@code ore}) ou un gisement fluide ({@code fluid}). */
    public static final class Search {

        final ServerLevel level;
        @Nullable
        final DepositType ore;
        @Nullable
        final FluidDepositType fluid;
        final BlockPos origin;
        final int range, span;
        final int prx, prz, maxRing;
        final long total;
        int ring, index;
        long done;
        @Nullable
        Found best;
        boolean finished;

        public Search(ServerLevel level, DepositType ore, BlockPos origin, int range) {
            this(level, ore, null, origin, range);
        }

        public Search(ServerLevel level, FluidDepositType fluid, BlockPos origin, int range) {
            this(level, null, fluid, origin, range);
        }

        private Search(ServerLevel level, @Nullable DepositType ore, @Nullable FluidDepositType fluid, BlockPos origin, int range) {
            this.level = level;
            this.ore = ore;
            this.fluid = fluid;
            this.origin = origin;
            this.range = range;
            this.span = (fluid != null ? FluidDeposits.REGION : Deposits.REGION) * 16;
            this.prx = Math.floorDiv(origin.getX(), span);
            this.prz = Math.floorDiv(origin.getZ(), span);
            this.maxRing = (range + span - 1) / span + 1;
            this.total = (2L * maxRing + 1) * (2L * maxRing + 1);
        }

        public ResourceLocation typeId() {
            return fluid != null ? fluid.id() : ore.id();
        }

        public boolean isFluid() {
            return fluid != null;
        }

        /** Avance d'au plus {@code regions} regions ; vrai quand c'est fini. */
        public boolean step(int regions) {
            for (int i = 0; i < regions && !finished; i++) {
                visit();
            }
            return finished;
        }

        private void visit() {
            int rx, rz;
            if (ring == 0) {
                rx = prx;
                rz = prz;
            } else {
                int side = index / (2 * ring), t = index % (2 * ring);
                switch (side) {
                    case 0 -> {
                        rx = prx - ring + t;
                        rz = prz - ring;
                    }
                    case 1 -> {
                        rx = prx + ring;
                        rz = prz - ring + t;
                    }
                    case 2 -> {
                        rx = prx + ring - t;
                        rz = prz + ring;
                    }
                    default -> {
                        rx = prx - ring;
                        rz = prz + ring - t;
                    }
                }
            }
            if (fluid != null) {
                FluidDeposits.Deposit d = FluidDeposits.peek(level, rx, rz);
                if (d != null && d.type() == fluid && d.left(level) > 0) {
                    consider(d, FluidDeposits.distance(d, origin).distance(), d.centerX(), d.centerZ());
                }
            } else {
                Deposits.Deposit d = Deposits.peek(level, rx, rz);
                if (d != null && d.type() == ore && d.left(level) > 0) {
                    consider(d, Deposits.distance(d, origin).distance(), d.centerX(), d.centerZ());
                }
            }
            done++;
            index++;
            if (index >= Math.max(1, 8 * ring)) {
                //anneau fini : le suivant est au moins a ring * span blocs
                if ((best != null && best.distance() <= (double) ring * span) || ring >= maxRing) {
                    finished = true;
                    return;
                }
                ring++;
                index = 0;
            }
        }

        private void consider(Object deposit, double distance, int cx, int cz) {
            if (distance <= range && (best == null || distance < best.distance())) {
                best = new Found(deposit, distance, cx, cz);
            }
        }

        public int percent() {
            return finished ? 100 : (int) Math.min(99, done * 100 / Math.max(1, total));
        }

        @Nullable
        public Found best() {
            return best;
        }
    }

    /** Recherche complete immediate (GameTests) : le gisement le plus proche du type, exploitable, dans la portee. */
    @Nullable
    public static Found searchNow(Search s) {
        while (!s.step(4096)) {
            //rien
        }
        return s.best();
    }

    @Nullable
    public static DepositType type(ResourceKey<Level> dimension, ResourceLocation id) {
        for (DepositType t : DepositTypes.all()) {
            if (t.id().equals(id) && t.dimension() == dimension) {
                return t;
            }
        }
        return null;
    }

    @Nullable
    public static FluidDepositType fluidType(ResourceKey<Level> dimension, ResourceLocation id) {
        for (FluidDepositType t : FluidDepositTypes.all()) {
            if (t.id().equals(id) && t.dimension() == dimension) {
                return t;
            }
        }
        return null;
    }

    /** Demande du client : verifie le scanner en main, preleve l'energie et lance le balayage. */
    static void request(ServerPlayer player, InteractionHand hand, ResourceLocation id, boolean fluid) {
        ItemStack stack = player.getItemInHand(hand);
        if (!(stack.getItem() instanceof DepositScannerItem scanner)) {
            return;
        }
        ServerLevel level = player.serverLevel();
        DepositType type = fluid ? null : type(level.dimension(), id);
        FluidDepositType ftype = fluid ? fluidType(level.dimension(), id) : null;
        if (type == null && ftype == null) {
            PacketDepositScan.send(player, new PacketDepositScan.Result(PacketDepositScan.UNKNOWN, id, fluid, 0, 0, 0, 0, 0, scanner.range()));
            return;
        }
        if (JOBS.containsKey(player.getUUID())) {
            PacketDepositScan.send(player, new PacketDepositScan.Result(PacketDepositScan.BUSY, id, fluid, 0, 0, 0, 0, 0, scanner.range()));
            return;
        }
        if (!player.getAbilities().instabuild && !ElectricCharge.use(stack, scanner.scanCost())) {
            PacketDepositScan.send(player, new PacketDepositScan.Result(PacketDepositScan.NO_ENERGY, id, fluid, 0, 0, 0, 0, (int) scanner.scanCost(),
                  scanner.range()));
            return;
        }
        level.playSound(null, player.blockPosition(), SoundEvents.BEACON_ACTIVATE, SoundSource.PLAYERS, 0.5F, 1.6F);
        JOBS.put(player.getUUID(), ftype != null ? new Search(level, ftype, player.blockPosition(), scanner.range())
              : new Search(level, type, player.blockPosition(), scanner.range()));
        PacketDepositScan.send(player, new PacketDepositScan.Result(PacketDepositScan.PROGRESS, id, fluid, 0, 0, 0, 0, 0, scanner.range()));
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || JOBS.isEmpty()) {
            return;
        }
        MinecraftServer server = event.getServer();
        long budget = BUDGET_NS / JOBS.size();
        boolean report = server.getTickCount() % PROGRESS_TICKS == 0;
        Iterator<Map.Entry<UUID, Search>> it = JOBS.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, Search> e = it.next();
            Search s = e.getValue();
            ServerPlayer player = server.getPlayerList().getPlayer(e.getKey());
            if (player == null || player.serverLevel() != s.level) {
                it.remove();
                continue;
            }
            long start = System.nanoTime();
            while (!s.finished && System.nanoTime() - start < budget) {
                s.step(8);
            }
            if (s.finished) {
                it.remove();
                finish(player, s);
            } else if (report) {
                PacketDepositScan.send(player, new PacketDepositScan.Result(PacketDepositScan.PROGRESS, s.typeId(), s.isFluid(), s.percent(), 0, 0, 0, 0, s.range));
            }
        }
    }

    private static void finish(ServerPlayer player, Search s) {
        Found best = s.best();
        if (best == null) {
            PacketDepositScan.send(player, new PacketDepositScan.Result(PacketDepositScan.NONE, s.typeId(), s.isFluid(), 100, 0, 0, 0, 0, s.range));
            return;
        }
        int bx = (best.centerX() << 4) + 8, bz = (best.centerZ() << 4) + 8;
        ServerLevel level = s.level;
        int y = level.hasChunk(bx >> 4, bz >> 4) ? level.getHeight(Heightmap.Types.WORLD_SURFACE, bx, bz)
              : level.getChunkSource().getGenerator().getBaseHeight(bx, bz, Heightmap.Types.WORLD_SURFACE_WG, level,
                    level.getChunkSource().randomState());
        int dist = (int) Math.round(Math.hypot(bx - player.getX(), bz - player.getZ()));
        level.playSound(null, player.blockPosition(), SoundEvents.NOTE_BLOCK_CHIME.value(), SoundSource.PLAYERS, 0.8F, 1.4F);
        //le gisement trouve rejoint les gisements connus du joueur (calques Filons ou Fluides de la carte et de la minimap)
        if (best.deposit() instanceof FluidDeposits.Deposit fd) {
            fr.pioneers.world.geology.known.KnownDeposits.discoverFluids(player, level, java.util.List.of(fd));
            fr.pioneers.tech.industry.IndustryEvents.award(level, player.blockPosition(), "chem_seismic");
        } else if (best.deposit() instanceof Deposits.Deposit d) {
            fr.pioneers.world.geology.known.KnownDeposits.discover(player, level, java.util.List.of(d));
        }
        PacketDepositScan.send(player, new PacketDepositScan.Result(PacketDepositScan.FOUND, s.typeId(), s.isFluid(), 100, bx, y, bz, dist, s.range));
    }

    /** Balayage en cours pour ce joueur (GameTests). */
    @Nullable
    public static Search running(UUID player) {
        return JOBS.get(player);
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        JOBS.remove(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        JOBS.clear();
    }
}
