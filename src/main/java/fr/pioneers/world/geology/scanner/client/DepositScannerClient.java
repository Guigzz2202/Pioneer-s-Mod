package fr.pioneers.world.geology.scanner.client;

import fr.pioneers.core.Texts;
import fr.pioneers.world.geology.DepositType;
import fr.pioneers.world.geology.DepositTypes;
import fr.pioneers.world.geology.ProspectorHammerItem;
import fr.pioneers.world.geology.scanner.PacketDepositScan;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import org.jetbrains.annotations.Nullable;

/**
 * 1.0.7 : cote client du scanner de gisements : ouvre l'ecran ({@link DepositScannerScreen}) et recoit l'avancement et le resultat du
 * balayage. Un gisement trouve rejoint les filons connus du joueur (serveur : J:world/geology/known/KnownDeposits ; calque « Filons » de la
 * minimap et de la carte) et donne une ligne du tchat. Le dernier etat reste affiche a la reouverture de l'ecran.
 */
public final class DepositScannerClient {

    private DepositScannerClient() {
    }

    /** Balayage en cours (en attente du resultat) ; oublie sans nouvelles du serveur depuis 3 s (balayage abandonne). */
    private static boolean busy;
    private static long heard;
    static int percent;
    @Nullable
    static ResourceLocation lastType;
    /** Deux lignes d'etat de l'ecran. */
    static Component status = Component.empty(), detail = Component.empty();
    static int statusColor = DepositScannerScreen.GREEN;

    public static void open(InteractionHand hand) {
        Minecraft.getInstance().setScreen(new DepositScannerScreen(hand));
    }

    static boolean busy() {
        return busy && net.minecraft.Util.getMillis() - heard < 3000;
    }

    static void requested(ResourceLocation type) {
        busy = true;
        heard = net.minecraft.Util.getMillis();
        percent = 0;
        lastType = type;
        status = Component.translatable("geology.pioneers.scanner.scanning", name(type), pct(0));
        detail = Component.empty();
        statusColor = DepositScannerScreen.GREEN;
    }

    public static void receive(PacketDepositScan.Result r) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            return;
        }
        Component name = name(r.type());
        boolean screen = mc.screen instanceof DepositScannerScreen;
        switch (r.status()) {
            case PacketDepositScan.PROGRESS -> {
                busy = true;
                heard = net.minecraft.Util.getMillis();
                percent = r.percent();
                lastType = r.type();
                status = Component.translatable("geology.pioneers.scanner.scanning", name, pct(r.percent()));
                detail = Component.translatable("geology.pioneers.scanner.range", Texts.grouped(r.range()));
                statusColor = DepositScannerScreen.GREEN;
                if (!screen) {
                    mc.player.displayClientMessage(status.copy().withStyle(ChatFormatting.GREEN), true);
                }
            }
            case PacketDepositScan.FOUND -> {
                busy = false;
                String dir = ProspectorHammerItem.direction(mc.player.blockPosition(), r.x(), r.z());
                status = Component.translatable("geology.pioneers.scanner.found", name, Texts.grouped(r.distance()),
                      Component.translatable("geology.pioneers.dir." + dir));
                detail = Component.translatable("geology.pioneers.scanner.at_marked", r.x(), r.y(), r.z());
                statusColor = DepositScannerScreen.GREEN;
                mc.player.displayClientMessage(Component.translatable("geology.pioneers.scanner.chat_found", name, Texts.grouped(r.distance()),
                      Component.translatable("geology.pioneers.dir." + dir), r.x(), r.y(), r.z()).withStyle(ChatFormatting.AQUA), false);
            }
            case PacketDepositScan.NONE -> {
                busy = false;
                status = Component.translatable("geology.pioneers.scanner.none", name, Texts.grouped(r.range()));
                detail = Component.translatable("geology.pioneers.scanner.none_hint");
                statusColor = DepositScannerScreen.AMBER;
                mc.player.displayClientMessage(status.copy().withStyle(ChatFormatting.GRAY), false);
            }
            case PacketDepositScan.NO_ENERGY -> {
                busy = false;
                status = Component.translatable("geology.pioneers.scanner.no_energy", Texts.grouped(r.distance()));
                detail = Component.translatable("geology.pioneers.scanner.no_energy_hint");
                statusColor = DepositScannerScreen.RED;
                if (!screen) {
                    mc.player.displayClientMessage(status.copy().withStyle(ChatFormatting.RED), true);
                }
            }
            case PacketDepositScan.BUSY -> {
                status = Component.translatable("geology.pioneers.scanner.busy");
                statusColor = DepositScannerScreen.AMBER;
            }
            default -> {
                busy = false;
                status = Component.translatable("geology.pioneers.scanner.unknown");
                detail = Component.empty();
                statusColor = DepositScannerScreen.RED;
            }
        }
    }

    @Nullable
    static DepositType type(ResourceLocation id) {
        for (DepositType t : DepositTypes.all()) {
            if (t.id().equals(id)) {
                return t;
            }
        }
        return null;
    }

    /** « 35 % » (espace insecable fine en francais, rien en anglais). */
    private static String pct(int p) {
        return p + (Minecraft.getInstance().getLanguageManager().getSelected().startsWith("fr") ? "\u202f%" : "%");
    }

    static Component name(ResourceLocation id) {
        DepositType t = type(id);
        return t == null ? Component.literal(id.getPath()) : Component.translatable(t.translationKey());
    }
}
