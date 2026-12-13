package fr.pioneers.api.multiblock;

import fr.pioneers.api.machine.StandardLayout.Part;
import fr.pioneers.api.machine.StandardLayout.Rect;
import fr.pioneers.api.machine.SlotGrid;
import fr.pioneers.api.machine.StandardLayout;
import fr.pioneers.tech.industry.IndustryMachine;
import fr.pioneers.tech.industry.recipe.Remanents;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * API Multibloc (lot 5) : DISPOSITION de l'interface v2 d'un controleur de multibloc, dans la grammaire de {@link StandardLayout} (maquette
 * validee scratchpad/api/planches/planche_multibloc.png et apilot1/planches/planche_api1_multibloc.png) : panneau de 196 au moins, zone
 * machine {@link StandardLayout#ZONE} (inventaire DANS le cadre dessous), colonne de gauche energie + thermometre + caloporteur, jauges
 * d'entree (fluides, gaz, donnees), cases d'entree (3 colonnes), case « Recette » au-dessus de la fleche, cases de sortie (2 colonnes, 3
 * au-dela de 6), jauges de sortie puis caloporteur use / vapeur ; ecran d'etat pleine largeur ({@link StandardLayout#screen}). Contenu
 * centre comme celui des ateliers.
 * <p>
 * Lot 6 : les reacteurs, la fusion et le calcul passent aussi a cette interface (« interface standard meme si speciale pour eux ») : memes
 * colonnes, jauges, cases, ecran et onglets ; parties speciales : la rangee de commandes {@link #controls} (reacteurs : pilote, barres, arret
 * d'urgence, rearmement, arret automatique ; fusion : chauffer, couper, risque) entre les jauges, raccourcies a {@link #CORE_GAUGE_H}, et
 * l'ecran d'etat ; aucune case « Recette » (pas de selecteur).
 */
public final class MultiblockLayout {

    public static final int THERMO_W = 8;
    /** Lot 6 : jauges des controleurs a commandes (reacteurs, fusion) ; rangee de commandes (haut, hauteur) ; largeur minimale. */
    public static final int CORE_GAUGE_H = 46, CONTROLS_Y = StandardLayout.TOP + CORE_GAUGE_H + 4, CONTROLS_H = 14, CORE_WIDTH = 264;

    public final Rect energy, thermometer, arrow, screen;
    /** Jauges du caloporteur frais et use (1.0.7 : null quand le multibloc ne demande jamais de refroidissement, {@link #cooling}). */
    @org.jetbrains.annotations.Nullable
    public final Rect coolant, coolantOut;
    /** 1.0.7 : jauges du caloporteur affichees (coeurs, ou chaleur par operation au-dessus de {@link #SLOW_HEAT}). */
    public final boolean cooling;
    /**
     * 1.0.7 : chaleur par operation (catalogue) au-dessous de laquelle un multibloc tient sans refroidissement jusqu'au MKIV
     * ({@code ControllerTile.heatPerOp} : broyeur, tamis, assembleur... ; CHANGELOG 1.10.1).
     */
    public static final int SLOW_HEAT = 60;
    public final List<Rect> fluidIn = new ArrayList<>(), gasIn = new ArrayList<>(), dataIn = new ArrayList<>(), fluidOut = new ArrayList<>(),
          gasOut = new ArrayList<>();
    public final List<int[]> itemIn = new ArrayList<>(), itemOut = new ArrayList<>();
    public final int recipeX, recipeY, width, height, inputs, outputs;
    /** 1.0.5-beta (lot 44) : case « Outil » des remanents (coin de l'objet), sous la fleche ; {@link #tool} : le controleur en a une. */
    public final int toolX, toolY;
    public final boolean tool;
    /** Lot 6 : rangee de commandes (reacteurs, fusion), sinon null ; hauteur des jauges ; case « Recette » (selecteur de recette). */
    public final Rect controls;
    public final int gaugeH;
    public final boolean recipe;

    private static final Map<IndustryMachine, MultiblockLayout> CACHE = new EnumMap<>(IndustryMachine.class);

    /** Lot 6 : controleur a coeur propre declare par sa fiche (reacteur, fusion, calcul) : pas de selecteur de recette. */
    public static boolean core(IndustryMachine m) {
        MultiblockSpec spec = MultiblockRegistry.of(m);
        return spec != null && ("reactor".equals(spec.process()) || "fusion".equals(spec.process()) || "compute".equals(spec.process()));
    }

    /** Lot 6 : controleur a rangee de commandes (reacteurs, fusion). */
    public static boolean controlled(IndustryMachine m) {
        MultiblockSpec spec = MultiblockRegistry.of(m);
        return spec != null && ("reactor".equals(spec.process()) || "fusion".equals(spec.process()));
    }

    public static MultiblockLayout of(IndustryMachine machine) {
        synchronized (CACHE) {
            return CACHE.computeIfAbsent(machine, MultiblockLayout::new);
        }
    }

    /**
     * Cases tampon d'objets : 2 piles par sorte d'objet de la machine (1.0.6, Guillaume, 17/11/2026 : « pourquoi autant de slots ? » ; avant :
     * 6, ou 9 pour trois sortes ; au plus 9) ; aucune si la machine n'en prend pas. Le lot en parallele s'ajuste a la place (RecipeMatch.possible).
     * Mondes d'avant : {@link fr.pioneers.tech.industry.IoMigration#BUFFER_ERA}.
     */
    public static int buffer(int kinds) {
        return kinds <= 0 ? 0 : Math.min(9, kinds * 2);
    }

    private MultiblockLayout(IndustryMachine m) {
        boolean controlled = controlled(m), coreLogic = core(m);
        recipe = !coreLogic;
        //1.0.7 : un multibloc qui ne chauffe jamais assez pour demander un refroidissement (chaleur <= 60 : aucun jusqu'au MKIV) n'a plus les
        //jauges du caloporteur ; ailleurs, caloporteur frais et use l'un a cote de l'autre dans la colonne de gauche (avant : use a droite)
        cooling = coreLogic || m.heat < 0 || m.heat > SLOW_HEAT;
        boolean leftOut = cooling && !coreLogic;
        int top = StandardLayout.TOP, gh = controlled ? CORE_GAUGE_H : StandardLayout.GAUGE_H, gw = StandardLayout.GAUGE_W, slot = StandardLayout.SLOT;
        gaugeH = gh;
        inputs = m.kind == IndustryMachine.Kind.DRILL ? 0 : buffer(m.itemsIn);
        outputs = m.kind == IndustryMachine.Kind.DRILL ? 9 : buffer(m.itemsOut);
        int x = 8;
        energy = new Rect(x, top, gw, gh);
        x += gw + 4;
        Rect thermo = new Rect(x, top, THERMO_W, gh);
        x += THERMO_W + 4;
        Rect cool = null, coolLeft = null;
        if (cooling) {
            cool = new Rect(x, top, gw, gh);
            x += gw + (leftOut ? 3 : 8);
            if (leftOut) {
                coolLeft = new Rect(x, top, gw, gh);
                x += gw + 8;
            }
        } else {
            x += 4;
        }
        List<Rect> fi = new ArrayList<>(), gi = new ArrayList<>(), di = new ArrayList<>(), fo = new ArrayList<>(), go = new ArrayList<>();
        List<int[]> ii = new ArrayList<>(), io = new ArrayList<>();
        //1.0.6 : jauges partagees (liquide ou gaz) : le reservoir de liquide i et celui de gaz i ont la meme jauge (ResourceRows)
        //1.0.7 : au-dela de 3 jauges d'un cote, deux rangees de demi-hauteur (StandardLayout.gauges)
        boolean pin = fr.pioneers.api.machine.resource.ResourceRows.pairedIn(m), pout = fr.pioneers.api.machine.resource.ResourceRows.pairedOut(m);
        int gasN = pin ? 0 : m.gasesIn, data = "synthesizer".equals(m.key) ? 3 : 0;
        List<Rect> in = StandardLayout.gauges(m.fluidsIn + gasN + data, x, top, gh);
        for (int i = 0; i < in.size(); i++) {
            if (i < m.fluidsIn) {
                fi.add(in.get(i));
                if (pin) {
                    gi.add(in.get(i));
                }
            } else if (i < m.fluidsIn + gasN) {
                gi.add(in.get(i));
            } else {
                di.add(in.get(i));
            }
        }
        x += StandardLayout.gaugesWidth(in.size());
        if (!in.isEmpty()) {
            x += 4;
        }
        //1.0.7 : grilles equilibrees (SlotGrid : 4 cases = 2 x 2, 8 = 4 x 2, 9 = 3 x 3) ; jauges raccourcies des controleurs a commandes : 2 rangees
        int maxRows = controlled ? 2 : StandardLayout.GRID_ROWS;
        ii.addAll(SlotGrid.place(inputs, StandardLayout.IN_COLS, maxRows, x, top, gh, slot));
        if (inputs > 0) {
            x += SlotGrid.width(inputs, StandardLayout.IN_COLS, maxRows) + 4;
        }
        int arrowX = x;
        x += 32;
        int outCols = outputs > 6 ? 3 : StandardLayout.OUT_COLS;
        io.addAll(SlotGrid.place(outputs, outCols, maxRows, x, top, gh, slot));
        if (outputs > 0) {
            x += SlotGrid.width(outputs, outCols, maxRows) + 6;
        }
        boolean tank = m.kind == IndustryMachine.Kind.TANK;
        x = StandardLayout.side(tank ? 0 : m.fluidsOut, tank || pout ? 0 : m.gasesOut, pout, x, top, gh, fo, go);
        Rect coolOut = null;
        if (cooling && !leftOut) {
            coolOut = new Rect(x, top, gw, gh);
            x += gw;
        }
        width = Math.max(controlled ? CORE_WIDTH : StandardLayout.WIDTH, x + 8);
        //Centrage du contenu (sauf la colonne de gauche : energie, thermometre, caloporteur) dans la place qui reste a droite
        int dx = Math.max(0, (width - (x + 8)) / 2);
        for (List<Rect> list : List.of(fi, gi, di, fo, go)) {
            list.replaceAll(r -> new Rect(r.x() + dx, r.y(), r.w(), r.h()));
        }
        fluidIn.addAll(fi);
        gasIn.addAll(gi);
        dataIn.addAll(di);
        fluidOut.addAll(fo);
        gasOut.addAll(go);
        ii.forEach(p -> itemIn.add(new int[]{p[0] + dx, p[1]}));
        io.forEach(p -> itemOut.add(new int[]{p[0] + dx, p[1]}));
        thermometer = thermo;
        coolant = cool;
        coolantOut = coolLeft != null ? coolLeft : coolOut == null ? null : new Rect(coolOut.x() + dx, coolOut.y(), coolOut.w(), coolOut.h());
        arrow = new Rect(arrowX + dx, top + gh / 2 - 4, 28, 8);
        recipeX = arrow.x() + (arrow.w() - 16) / 2;
        recipeY = top + 4;
        //1.0.6 (audit des cases) : une machine dont l'outil est la seule entree d'objet (catalyseur du craqueur) garde sa case Outil
        tool = recipe && Remanents.hasToolSlot(m.key);
        toolX = recipeX;
        toolY = top + gh - 20;
        screen = StandardLayout.screen(width);
        controls = controlled ? new Rect(8, CONTROLS_Y, width - 16, CONTROLS_H) : null;
        height = StandardLayout.ZONE;
    }

    /** Onglet Structure / Infos : par-dessus la zone machine seulement. */
    public Rect panel() {
        return new Rect(4, 16, width - 8, StandardLayout.ZONE - 18);
    }

    /** Elements de l'ecran (geometrie controlee par tools/check_machine_api.py : rien ne se chevauche, tout dans la zone machine). */
    public List<Part> parts() {
        List<Part> out = new ArrayList<>();
        out.add(new Part("energy", new Rect(energy.x() - 1, energy.y() - 1, energy.w() + 2, energy.h() + 2)));
        out.add(new Part("thermometer", new Rect(thermometer.x() - 1, thermometer.y() - 1, thermometer.w() + 2, thermometer.h() + 2)));
        if (coolant != null) {
            out.add(new Part("coolant", new Rect(coolant.x() - 1, coolant.y() - 1, coolant.w() + 2, coolant.h() + 2)));
        }
        java.util.Set<Rect> seen = new java.util.HashSet<>();   //1.0.6 : une jauge partagee (liquide ou gaz) n'est qu'un element
        for (List<Rect> list : List.of(fluidIn, gasIn, dataIn, fluidOut, gasOut)) {
            for (Rect r : list) {
                if (seen.add(r)) {
                    out.add(new Part("gauge", new Rect(r.x() - 1, r.y() - 1, r.w() + 2, r.h() + 2)));
                }
            }
        }
        if (coolantOut != null) {
            out.add(new Part("coolant_out", new Rect(coolantOut.x() - 1, coolantOut.y() - 1, coolantOut.w() + 2, coolantOut.h() + 2)));
        }
        for (int[] p : itemIn) {
            out.add(new Part("slot_in", StandardLayout.slotFrame(p[0], p[1])));
        }
        for (int[] p : itemOut) {
            out.add(new Part("slot_out", StandardLayout.slotFrame(p[0], p[1])));
        }
        if (recipe) {
            out.add(new Part("recipe", StandardLayout.slotFrame(recipeX, recipeY)));
        }
        if (tool) {
            out.add(new Part("slot_tool", StandardLayout.slotFrame(toolX, toolY)));
        }
        if (controls != null) {
            out.add(new Part("controls", controls));
        }
        out.add(new Part("arrow", arrow));
        out.add(new Part("screen", screen));
        return out;
    }
}
