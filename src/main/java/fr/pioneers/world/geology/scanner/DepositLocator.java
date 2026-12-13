package fr.pioneers.world.geology.scanner;

import fr.pioneers.Pioneers;
import fr.pioneers.equipment.gear.electric.ElectricCharge;
import fr.pioneers.world.geology.DepositType;
import fr.pioneers.world.geology.DepositTypes;
import fr.pioneers.world.geology.Deposits;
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
 */
@Mod.EventBusSubscriber(modid = Pioneers.MODID)
public final class DepositLocator {

    /** Temps de calcul accorde par tick a tous les balayages (ns). */
    public static final long BUDGET_NS = 3_000_000L;
    /** Avancement envoye au client toutes les {@code PROGRESS_TICKS} ticks. */
    private static final int PROGRESS_TICKS = 10;
    private static final int SPAN = Deposits.REGION * 16;

    private static final Map<UUID, Search> JOBS = new LinkedHashMap<>();

    private DepositLocator() {
    }

    /** Un balayage : anneaux de regions autour de {@code origin}. */
    public static final class Search {

        final ServerLevel level;
        final DepositType type;
        final BlockPos origin;
        final int range;
        final int prx, prz, maxRing;
        final long total;
        int ring, index;
        long done;
        @Nullable
        Deposits.Nearest best;
        boolean finished;

        public Search(ServerLevel level, DepositType type, BlockPos origin, int range) {
            this.level = level;
            this.type = type;
            this.origin = origin;
            this.range = range;
            this.prx = Math.floorDiv(origin.getX(), SPAN);
            this.prz = Math.floorDiv(origin.getZ(), SPAN);
            this.maxRing = (range + SPAN - 1) / SPAN + 1;
            this.total = (2L * maxRing + 1) * (2L * maxRing + 1);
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
            Deposits.Deposit d = Deposits.peek(level, rx, rz);
            if (d != null && d.type() == type && d.left(level) > 0) {
                Deposits.Nearest n = Deposits.distance(d, origin);
                if (n.distance() <= range && (best == null || n.distance() < best.distance())) {
                    best = n;
                }
            }
            done++;
            index++;
            if (index >= Math.max(1, 8 * ring)) {
                //anneau fini : le suivant est au moins a ring * SPAN blocs
                if ((best != null && best.distance() <= (double) ring * SPAN) || ring >= maxRing) {
                    finished = true;
                    return;
                }
                ring++;
                index = 0;
            }
        }

        public int percent() {
            return finished ? 100 : (int) Math.min(99, done * 100 / Math.max(1, total));
        }

        @Nullable
        public Deposits.Nearest best() {
            return best;
        }
    }

    /** Recherche complete immediate (GameTests, commandes) : le gisement le plus proche du type, exploitable, dans la portee. */
    @Nullable
    public static Deposits.Nearest searchNow(ServerLevel level, DepositType type, BlockPos origin, int range) {
        Search s = new Search(level, type, origin, range);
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

    /** Demande du client : verifie le scanner en main, preleve l'energie et lance le balayage. */
    static void request(ServerPlayer player, InteractionHand hand, ResourceLocation id) {
        ItemStack stack = player.getItemInHand(hand);
        if (!(stack.getItem() instanceof DepositScannerItem scanner)) {
            return;
        }
        ServerLevel level = player.serverLevel();
        DepositType type = type(level.dimension(), id);
        if (type == null) {
            PacketDepositScan.send(player, new PacketDepositScan.Result(PacketDepositScan.UNKNOWN, id, 0, 0, 0, 0, 0, scanner.range()));
            return;
        }
        if (JOBS.containsKey(player.getUUID())) {
            PacketDepositScan.send(player, new PacketDepositScan.Result(PacketDepositScan.BUSY, id, 0, 0, 0, 0, 0, scanner.range()));
            return;
        }
        if (!player.getAbilities().instabuild && !ElectricCharge.use(stack, scanner.scanCost())) {
            PacketDepositScan.send(player, new PacketDepositScan.Result(PacketDepositScan.NO_ENERGY, id, 0, 0, 0, 0, (int) scanner.scanCost(),
                  scanner.range()));
            return;
        }
        level.playSound(null, player.blockPosition(), SoundEvents.BEACON_ACTIVATE, SoundSource.PLAYERS, 0.5F, 1.6F);
        JOBS.put(player.getUUID(), new Search(level, type, player.blockPosition(), scanner.range()));
        PacketDepositScan.send(player, new PacketDepositScan.Result(PacketDepositScan.PROGRESS, id, 0, 0, 0, 0, 0, scanner.range()));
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
                PacketDepositScan.send(player, new PacketDepositScan.Result(PacketDepositScan.PROGRESS, s.type.id(), s.percent(), 0, 0, 0, 0, s.range));
            }
        }
    }

    private static void finish(ServerPlayer player, Search s) {
        Deposits.Nearest best = s.best();
        if (best == null) {
            PacketDepositScan.send(player, new PacketDepositScan.Result(PacketDepositScan.NONE, s.type.id(), 100, 0, 0, 0, 0, s.range));
            return;
        }
        BlockPos c = Deposits.center(best.deposit(), 0);
        ServerLevel level = s.level;
        int y = level.hasChunk(c.getX() >> 4, c.getZ() >> 4) ? level.getHeight(Heightmap.Types.WORLD_SURFACE, c.getX(), c.getZ())
              : level.getChunkSource().getGenerator().getBaseHeight(c.getX(), c.getZ(), Heightmap.Types.WORLD_SURFACE_WG, level,
                    level.getChunkSource().randomState());
        int dist = (int) Math.round(Math.sqrt(player.blockPosition().distSqr(new BlockPos(c.getX(), player.getBlockY(), c.getZ()))));
        level.playSound(null, player.blockPosition(), SoundEvents.NOTE_BLOCK_CHIME.value(), SoundSource.PLAYERS, 0.8F, 1.4F);
        //le filon trouve rejoint les filons connus du joueur (carte et minimap)
        fr.pioneers.world.geology.known.KnownDeposits.discover(player, level, java.util.List.of(best.deposit()));
        PacketDepositScan.send(player, new PacketDepositScan.Result(PacketDepositScan.FOUND, s.type.id(), 100, c.getX(), y, c.getZ(), dist, s.range));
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
