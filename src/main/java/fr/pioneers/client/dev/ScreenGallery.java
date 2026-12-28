package fr.pioneers.client.dev;

import fr.pioneers.Pioneers;
import fr.pioneers.core.common.projector.Projections;
import fr.pioneers.core.common.projector.ProjectedStructure;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;

/**
 * 1.0.7 : GALERIE DES ECRANS (outil de developpement, inerte en jeu normal). Active seulement si la variable d'environnement
 * {@code PIONEERS_GALLERY} donne un fichier de blocs (un id {@code pioneers:<bloc>} ou {@code <bloc>} par ligne) : au menu principal, le
 * client cree un monde plat creatif, puis pour chaque bloc le pose (un controleur de multibloc avec toute sa structure, d'apres son plan
 * de projection), ouvre son interface comme un clic droit, fait une capture ({@code screenshots/gallery_<bloc>.png}) et ecrit dans le
 * journal la place de l'interface ({@code GALERIE <bloc> <gauche> <haut> <largeur> <hauteur> <echelle>}) ; a la fin « GALERIE : FIN » et
 * le jeu se ferme. Script : {@code tools/screens/gallery.sh}.
 */
@Mod.EventBusSubscriber(modid = Pioneers.MODID, value = Dist.CLIENT)
public final class ScreenGallery {

    private static final String LIST = System.getenv("PIONEERS_GALLERY");
    private static final int SPACING = 48;

    private static List<String> queue;
    private static boolean created;
    private static int index, phase, wait, tries;
    private static volatile boolean multi;
    /** 1.0.7 : objet a ecran ({@code item:<objet>}, ou {@code item:<objet>:scan} : premier choix clique avant la capture). */
    private static boolean clicked;
    /**
     * 1.1.0 (lot 12) : curseur remis dans le coin apres l'ouverture de l'ecran (l'ouverture d'un ecran lache la souris au centre de la fenetre :
     * l'infobulle de ce qui s'y trouve passait sur la capture).
     */
    private static boolean cornered;

    private static boolean item(String id) {
        return id.startsWith("item:") || map(id);
    }

    /** 1.1.0 (lot 10) : {@code village:farm|field|house} : scene de village ({@link VillageGallery}) et son ecran. */
    private static boolean village(String id) {
        return id.startsWith("village:");
    }

    /** 1.1.0 (lot 16) : {@code plan:<id>} : un plan du village fourni avec le mod, bati d'un coup, vu dans le monde (sans interface). */
    private static boolean plan(String id) {
        return id.startsWith("plan:");
    }

    /** 1.1.0 (lot 17) : {@code jei:<categorie>} : la page JEI d'une categorie du mod (nom logique), tout l'ecran. */
    private static boolean jei(String id) {
        return id.startsWith("jei:");
    }

    /** 1.1.0 (lot 17) : ouvre une categorie JEI par son nom logique (pose par le greffon JEI ; null sans JEI). */
    @javax.annotation.Nullable
    public static java.util.function.Consumer<String> jeiPage;

    /** 1.0.7 : {@code map:deposits} : carte plein ecran, onglet Filons, avec les filons proches connus. */
    private static boolean map(String id) {
        return id.startsWith("map:");
    }

    private ScreenGallery() {
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (LIST == null || event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (!created) {
            //menu principal (ou ecran d'accueil de la premiere ouverture), chargement fini
            if (mc.getOverlay() == null && mc.level == null && (mc.screen instanceof TitleScreen
                  || mc.screen instanceof net.minecraft.client.gui.screens.AccessibilityOnboardingScreen)) {
                created = true;
                start(mc);
            }
            return;
        }
        MinecraftServer server = mc.getSingleplayerServer();
        if (mc.player == null || mc.level == null || server == null) {
            return;
        }
        if (queue == null) {
            queue = read();
            Pioneers.LOGGER.info("GALERIE : {} ecran(s)", queue.size());
            wait = 100;
        }
        if (wait > 0) {
            wait--;
            return;
        }
        if (index >= queue.size()) {
            Pioneers.LOGGER.info("GALERIE : FIN");
            queue = List.of();
            index = Integer.MAX_VALUE / 2;
            mc.stop();
            return;
        }
        String id = queue.get(index);
        switch (phase) {
            case 0 -> {
                //ecran parasite (premiere connexion, carnet...) : ferme
                if (mc.screen != null) {
                    mc.setScreen(null);
                }
                multi = false;
                tries = 0;
                server.execute(() -> multi = place(server, mc, id));
                phase = 1;
                wait = 10;
            }
            case 1 -> {
                //multibloc : le temps que le controleur verifie sa structure
                phase = 2;
                wait = multi ? 80 : 0;
            }
            case 2 -> {
                cursorCorner(mc);
                cornered = false;
                if (map(id)) {
                    fr.pioneers.client.minimap.MinimapConfig.set(fr.pioneers.client.minimap.MinimapConfig.MAP_ZOOM, 1);
                    fr.pioneers.client.minimap.WorldMapScreen.tab(id.endsWith("fluids") ? 2 : 1);
                    mc.setScreen(new fr.pioneers.client.minimap.WorldMapScreen(null));
                } else if (item(id)) {
                    clicked = false;
                    mc.gameMode.useItem(mc.player, InteractionHand.MAIN_HAND);
                } else if ("village:map".equals(id)) {
                    //1.1.0 (lot 11) : plan du village (ecran client, vue demandee au serveur)
                    mc.setScreen(new fr.pioneers.society.village.client.VillageMapScreen(null));
                } else if ("village:notebook".equals(id)) {
                    fr.pioneers.society.rp.client.RpClient.openNotebook("village");
                } else if (jei(id)) {
                    if (jeiPage != null) {
                        jeiPage.accept(id.substring(4));
                    }
                } else if (plan(id)) {
                    //1.1.0 (lot 16) : rien a ouvrir ; le temps que les sections se dessinent, sans interface
                    mc.options.hideGui = true;
                    phase = 3;
                    wait = 160;
                    return;
                } else {
                    server.execute(() -> open(server, mc, id));
                    if (world(id)) {
                        phase = 3;
                        wait = 160;
                        return;
                    }
                }
                phase = 3;
                wait = 25;
            }
            case 3 -> {
                fr.pioneers.logistics.robotics.client.RoboticsScreen.noTooltips = true;
                if (world(id) && mc.screen != null) {
                    mc.setScreen(null);
                    wait = 20;
                    return;
                }
                if (plan(id) || world(id)) {
                    String name = id.replace(':', '_');
                    Pioneers.LOGGER.info("GALERIE {} 0 0 {} {} {}", name, mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight(),
                          mc.getWindow().getGuiScale());
                    Screenshot.grab(mc.gameDirectory, "gallery_" + name + ".png", mc.getMainRenderTarget(), c -> {
                    });
                    phase = 4;
                    wait = 2;
                    return;
                }
                if (jei(id) && mc.screen != null) {
                    String name = id.replace(':', '_');
                    Pioneers.LOGGER.info("GALERIE {} 0 0 {} {} {}", name, mc.screen.width, mc.screen.height, mc.getWindow().getGuiScale());
                    Screenshot.grab(mc.gameDirectory, "gallery_" + name + ".png", mc.getMainRenderTarget(), c -> {
                    });
                    phase = 4;
                    wait = 2;
                    return;
                }
                //1.1.0 (lot 17) : vue du Representant : l'onglet Recrutement
                if ("village:wild".equals(id) && mc.screen instanceof fr.pioneers.society.village.client.BoardScreen b) {
                    b.galleryTab(2);
                }
                if (village(id) && mc.screen != null && !cornered) {
                    cursorCorner(mc);
                    cornered = true;
                    wait = 3;
                    return;
                }
                //ecran parasite par-dessus (identite du joueur, carnet...) : ferme, puis l'interface est rouverte (3 essais)
                if (item(id) && mc.screen != null) {
                    if (id.endsWith(":scan") && !clicked && mc.screen instanceof fr.pioneers.world.geology.scanner.client.DepositScannerScreen sc) {
                        clicked = true;
                        sc.galleryClick(0);
                        wait = 100;
                        return;
                    }
                    String name = id.replace(':', '_');
                    Pioneers.LOGGER.info("GALERIE {} 0 0 {} {} {}", name, mc.screen.width, mc.screen.height, mc.getWindow().getGuiScale());
                    Screenshot.grab(mc.gameDirectory, "gallery_" + name + ".png", mc.getMainRenderTarget(), c -> {
                    });
                    phase = 4;
                    wait = 2;
                    return;
                }
                if (village(id) && mc.screen != null && !(mc.screen instanceof fr.pioneers.society.village.client.VillageScreen)
                    && !(mc.screen instanceof AbstractContainerScreen<?>)) {
                    //1.1.0 (lot 11) : hotel de ville, Carnet : tout l'ecran
                    String name = id.replace(':', '_');
                    Pioneers.LOGGER.info("GALERIE {} 0 0 {} {} {}", name, mc.screen.width, mc.screen.height, mc.getWindow().getGuiScale());
                    Screenshot.grab(mc.gameDirectory, "gallery_" + name + ".png", mc.getMainRenderTarget(), c -> {
                    });
                    phase = 4;
                    wait = 2;
                    return;
                }
                if (mc.screen instanceof fr.pioneers.society.village.client.VillageScreen vs) {
                    //1.1.0 (lot 10) : ecrans du village (sans menu) : la place de leur panneau
                    int[] r = vs.rect();
                    String name = id.replace(':', '_');
                    Pioneers.LOGGER.info("GALERIE {} {} {} {} {} {}", name, r[0], r[1], r[2], r[3], mc.getWindow().getGuiScale());
                    Screenshot.grab(mc.gameDirectory, "gallery_" + name + ".png", mc.getMainRenderTarget(), c -> {
                    });
                    phase = 4;
                    wait = 2;
                    return;
                }
                if (mc.screen != null && !(mc.screen instanceof AbstractContainerScreen<?>) && tries < 120) {
                    mc.setScreen(null);
                    tries += 40;
                    phase = 2;
                    wait = 5;
                    return;
                }
                if (mc.screen instanceof AbstractContainerScreen<?> s) {
                    Pioneers.LOGGER.info("GALERIE {} {} {} {} {} {}", id, s.getGuiLeft(), s.getGuiTop(), s.getXSize(), s.getYSize(),
                          mc.getWindow().getGuiScale());
                    Screenshot.grab(mc.gameDirectory, "gallery_" + id + ".png", mc.getMainRenderTarget(), c -> {
                    });
                    phase = 4;
                    wait = 2;
                } else if (++tries % 40 == 0) {
                    Pioneers.LOGGER.info("GALERIE {} SANS ECRAN ({})", id, mc.screen == null ? "aucun" : mc.screen.getClass().getSimpleName());
                    phase = 4;
                }
            }
            default -> {
                mc.options.hideGui = false;
                if (mc.screen != null) {
                    mc.player.closeContainer();
                    mc.setScreen(null);
                }
                index++;
                phase = 0;
                wait = 3;
            }
        }
    }

    /**
     * Curseur dans le coin, des images AVANT la capture : aucune infobulle (glfwSetCursorPos ne previent pas le jeu, GLFW ignore son propre
     * deplacement : on appelle le rappel de position du jeu).
     */
    private static void cursorCorner(Minecraft mc) {
        long handle = mc.getWindow().getWindow();
        //1.1.0 (lot 13) : le vrai curseur aussi (un evenement de GLFW le remettait au centre apres l'ouverture d'un ecran)
        org.lwjgl.glfw.GLFW.glfwSetCursorPos(handle, 1, 1);
        org.lwjgl.glfw.GLFWCursorPosCallback move = org.lwjgl.glfw.GLFW.glfwSetCursorPosCallback(handle, null);
        org.lwjgl.glfw.GLFW.glfwSetCursorPosCallback(handle, move);
        if (move != null) {
            move.invoke(handle, 1, 1);
        }
    }

    private static List<String> read() {
        List<String> out = new ArrayList<>();
        try {
            for (String line : Files.readAllLines(Path.of(LIST), StandardCharsets.UTF_8)) {
                String s = line.trim();
                if (!s.isEmpty() && !s.startsWith("#")) {
                    out.add(s.startsWith(Pioneers.MODID + ":") ? s.substring(Pioneers.MODID.length() + 1) : s);
                }
            }
        } catch (IOException e) {
            Pioneers.LOGGER.error("GALERIE : liste illisible {}", LIST, e);
        }
        return out;
    }

    /** Monde plat creatif, paisible, commandes permises. */
    private static void start(Minecraft mc) {
        //fenetre de 1280 x 720 (ecran virtuel) a l'echelle 2 : 640 x 360 unites, les plus grandes interfaces tiennent
        org.lwjgl.glfw.GLFW.glfwSetWindowSize(mc.getWindow().getWindow(), 1280, 720);
        mc.options.guiScale().set(2);
        mc.options.onboardAccessibility = false;
        mc.resizeDisplay();
        String name = "pi_gallery_" + System.currentTimeMillis();
        LevelSettings settings = new LevelSettings(name, GameType.CREATIVE, false, Difficulty.PEACEFUL, true, new GameRules(),
              WorldDataConfiguration.DEFAULT);
        mc.createWorldOpenFlows().createFreshLevel(name, settings, new WorldOptions(0L, false, false),
              access -> access.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions());
    }

    private static BlockPos spot(ServerPlayer p) {
        return new BlockPos(index * SPACING, p.getBlockY(), 0);
    }

    /** Pose le bloc (et la structure de son premier plan) ; vrai si c'est un multibloc. */
    private static boolean place(MinecraftServer server, Minecraft mc, String id) {
        ServerPlayer p = server.getPlayerList().getPlayer(mc.player.getUUID());
        if (map(id) && p != null) {
            fr.pioneers.core.profile.PioneerProfile profile = fr.pioneers.core.profile.PioneerCap.find(p);
            if (profile != null) {
                profile.initiated = true;
            }
            java.util.List<fr.pioneers.world.geology.Deposits.Deposit> found = new java.util.ArrayList<>();
            for (fr.pioneers.world.geology.Deposits.Nearest n : fr.pioneers.world.geology.Deposits.nearestTypes(p.serverLevel(), p.blockPosition(), 900,
                  14, false)) {
                found.add(n.deposit());
            }
            fr.pioneers.world.geology.known.KnownDeposits.discover(p, p.serverLevel(), found);
            //gisements fluides : le plus proche de chaque type a moins de 1 500 blocs
            java.util.List<fr.pioneers.world.geology.fluid.FluidDeposits.Deposit> fluids = new java.util.ArrayList<>();
            for (fr.pioneers.world.geology.fluid.FluidDepositType t : fr.pioneers.world.geology.fluid.FluidDepositTypes.all()) {
                if (t.dimension() == p.serverLevel().dimension()) {
                    var f = fr.pioneers.world.geology.scanner.DepositLocator.searchNow(
                          new fr.pioneers.world.geology.scanner.DepositLocator.Search(p.serverLevel(), t, p.blockPosition(), 1500));
                    if (f != null && f.deposit() instanceof fr.pioneers.world.geology.fluid.FluidDeposits.Deposit d) {
                        fluids.add(d);
                    }
                }
            }
            fr.pioneers.world.geology.known.KnownDeposits.discoverFluids(p, p.serverLevel(), fluids);
            return false;
        }
        if (item(id) && p != null) {
            String name = id.substring(5).replace(":scan", "");
            net.minecraft.world.item.Item it = ForgeRegistries.ITEMS.getValue(new ResourceLocation(Pioneers.MODID, name));
            fr.pioneers.core.profile.PioneerProfile profile = fr.pioneers.core.profile.PioneerCap.find(p);
            if (profile != null) {
                profile.initiated = true;
            }
            net.minecraft.world.item.ItemStack stack = new net.minecraft.world.item.ItemStack(it);
            fr.pioneers.equipment.gear.electric.ElectricCharge.setEnergy(stack, fr.pioneers.equipment.gear.electric.ElectricCharge.capacity(stack) * 3 / 4);
            p.setItemInHand(InteractionHand.MAIN_HAND, stack);
            return false;
        }
        if (plan(id) && p != null) {
            fr.pioneers.core.profile.PioneerProfile profile = fr.pioneers.core.profile.PioneerCap.find(p);
            if (profile != null) {
                profile.initiated = true;
            }
            if (!VillageGallery.plan(p, spot(p), id.substring(5))) {
                Pioneers.LOGGER.info("GALERIE {} PLAN INCONNU", id);
            }
            return false;
        }
        if (jei(id)) {
            return false;
        }
        if (village(id) && p != null) {
            fr.pioneers.core.profile.PioneerProfile profile = fr.pioneers.core.profile.PioneerCap.find(p);
            if (profile != null) {
                profile.initiated = true;
            }
            VillageGallery.setup(server, p, spot(p));
            if ("village:wild".equals(id) || "village:rep".equals(id)) {
                VillageGallery.wildBell(p);
            }
            return false;
        }
        Block block = ForgeRegistries.BLOCKS.getValue(new ResourceLocation(Pioneers.MODID, id));
        if (p == null || block == null || block == Blocks.AIR) {
            Pioneers.LOGGER.info("GALERIE {} BLOC INCONNU", id);
            return false;
        }
        //joueur deja « initie » : l'ecran de creation d'identite ne s'ouvre pas pendant la galerie
        fr.pioneers.core.profile.PioneerProfile profile = fr.pioneers.core.profile.PioneerCap.find(p);
        if (profile != null) {
            profile.initiated = true;
        }
        ServerLevel level = p.serverLevel();
        BlockPos pos = spot(p);
        BlockState state = block.defaultBlockState();
        level.setBlock(pos, state, 3);
        p.teleportTo(level, pos.getX() + 0.5, pos.getY(), pos.getZ() - 2.5, 0F, 20F);
        var options = Projections.options(block);
        if (options.isEmpty()) {
            return false;
        }
        var plan = options.get(0);
        Projections.Active active = Projections.place(plan.structure(), plan.variant(), level, pos, state, Direction.SOUTH);
        for (Map.Entry<BlockPos, ProjectedStructure.Ghost> e : active.layout().entrySet()) {
            BlockState s = e.getValue().state();
            if (s != null && !e.getKey().equals(pos) && s.getBlock() != block) {
                level.setBlock(e.getKey(), s, 3);
            }
        }
        return true;
    }

    /** Ouvre l'interface comme un clic droit main vide. */
    private static void open(MinecraftServer server, Minecraft mc, String id) {
        ServerPlayer p = server.getPlayerList().getPlayer(mc.player.getUUID());
        if (p == null) {
            return;
        }
        if (village(id)) {
            VillageGallery.open(p, id.substring(8));
            return;
        }
        ServerLevel level = p.serverLevel();
        BlockPos pos = spot(p);
        BlockState state = level.getBlockState(pos);
        state.use(level, p, InteractionHand.MAIN_HAND, new BlockHitResult(Vec3.atCenterOf(pos), Direction.NORTH, pos, false));
    }

    /** Vues du monde (pas d'ecran) : le Cordeau en main, les habitants. */
    private static boolean world(String id) {
        return "village:cord".equals(id) || "village:people".equals(id);
    }
}
