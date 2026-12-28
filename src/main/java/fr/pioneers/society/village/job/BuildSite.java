package fr.pioneers.society.village.job;

import fr.pioneers.logistics.robotics.works.WorksPlan;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.entity.BannerBlockEntity;
import net.minecraft.world.level.block.entity.BedBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.items.IItemHandler;

/**
 * 1.1.0 (lot 16) : le chantier d'un bloc Chantier. Il porte un plan de travaux du planificateur de la robotique ({@link WorksPlan} : vider un
 * volume, coller un plan de la Bibliotheque, tracer une route) et le mene en quatre etapes :
 * <ol>
 *   <li>RELEVE : chaque case du plan est comparee au monde, par tranches (aucun pic) : ce qui reste a retirer, a poser, ce qui gene
 *   (coffre plein, machine) et le DEVIS (materiaux restants, avec la couche la plus basse ou chacun sert : les demandes suivent l'ordre
 *   des poses) ;</li>
 *   <li>RETRAITS, couche par couche du haut vers le bas ;</li>
 *   <li>POSES, couche par couche du bas vers le haut ; une case sans materiau est sautee (le reste de la couche avance) et la passe
 *   reprend du bas apres une attente, le temps que le Coursier ou le Batisseur apporte ce qui manque ;</li>
 *   <li>FINI : un releve de verification a trouve le plan fait ; « Entretenir » refait un releve toutes les 5 minutes (reparations).</li>
 * </ol>
 * Une couche n'avance que lorsqu'une passe entiere n'y a rien trouve a faire (les cases reservees par un Batisseur comptent comme a
 * faire). Les recherches sont bornees par appel ({@link #SCAN} cases, {@link #SURVEY} au releve).
 */
public final class BuildSite {

    public static final int SURVEYING = 0, CLEARING = 1, BUILDING = 2, DONE = 3;
    public static final String[] PHASES = {"survey", "clear", "build", "done"};
    /** Cases lues par appel : recherche de la prochaine case, releve. */
    static final int SCAN = 4096, SURVEY = 16384;
    /** Attente entre deux passes de poses incompletes ; reservation d'une case ; verification d'un chantier entretenu. */
    static final long WAIT = 400, CLAIM = 600, CHECK_EVERY = 6000;
    /** Limites d'un plan de chantier : envergure au sol, hauteur, distance au bloc Chantier (au sol). */
    public static final int MAX_SPAN = 64, MAX_HEIGHT = 48, MAX_REACH = 96;

    public WorksPlan plan;
    public String name;
    /** Le chantier defait un batiment (bouton « Demolir ») : pas de parcelle tracee a la fin. */
    public boolean demolition;
    public int phase = SURVEYING;
    /** Avancement : blocs poses et retires depuis le debut du plan (sauves). */
    public int placed, removed;
    public long doneAt, nextCheck;
    /** La parcelle de la maison finie a ete tracee (ou essayee) : une seule fois par plan. */
    public boolean parcelTried;
    /** Un bloc a ete pose ou retire depuis la derniere fin (journal : construit, repare) ; fins deja annoncees. */
    public boolean worked;
    public int builds;

    //Dernier releve, tenu a jour a chaque geste
    public final Map<Item, Integer> bill = new LinkedHashMap<>();
    /** Couche la plus basse ou chaque materiau sert (ordre des demandes). */
    public final Map<Item, Integer> first = new HashMap<>();
    public int toPlace, toRemove, blocked;

    //Releve en cours (transitoire)
    private int sIndex;
    private final Map<Item, Integer> sBill = new LinkedHashMap<>();
    private final Map<Item, Integer> sFirst = new HashMap<>();
    private int sPlace, sRemove, sBlocked;

    //Curseur des retraits et des poses (transitoire)
    private int layer = Integer.MAX_VALUE, cursor;
    private boolean found;
    /** Poses sautees pendant la passe (materiau absent, case occupee ou hors d'atteinte). */
    private int postponed;
    public long waitUntil;
    /** Materiau qui a manque a la derniere passe (bulle, demande). */
    @Nullable
    public Item missing;
    private final Map<BlockPos, Long> claims = new HashMap<>();

    BuildSite(WorksPlan plan, String name) {
        this.plan = plan;
        this.name = name;
    }

    // ------------------------------------------------------------------ limites

    /** Raison pour laquelle ce plan ne convient pas a ce Chantier (cle {@code village.pioneers.site.fault.<raison>}), ou null. */
    @Nullable
    public static String fault(WorksPlan plan, BlockPos site) {
        AABB box = plan.bounds();
        if (box == null || !plan.isValid()) {
            return plan.isEmpty() ? "empty" : "too_big";
        }
        if (box.getXsize() > MAX_SPAN || box.getZsize() > MAX_SPAN || box.getYsize() > MAX_HEIGHT) {
            return "too_big";
        }
        double cx = site.getX() + 0.5, cz = site.getZ() + 0.5;
        if (Math.max(Math.abs(box.minX - cx), Math.abs(box.maxX - cx)) > MAX_REACH || Math.max(Math.abs(box.minZ - cz), Math.abs(box.maxZ - cz)) > MAX_REACH) {
            return "too_far";
        }
        return null;
    }

    // ------------------------------------------------------------------ regles des cases

    /** Faut-il retirer le bloc en place (il n'est pas celui du plan et la pose ne le remplace pas d'elle-meme) ? */
    static boolean needsRemoval(BlockState current, BlockState target) {
        if (current.isAir() || current.getBlock() instanceof LiquidBlock || current.is(Blocks.BEDROCK)) {
            return false;
        }
        return !(!target.isAir() && current.canBeReplaced()) && !WorksPlan.convertible(current, target);
    }

    /** Faut-il poser ici (la place est libre ou remplacable) ? */
    static boolean needsPlacement(BlockState current, BlockState target) {
        return !target.isAir() && !(target.getBlock() instanceof LiquidBlock)
               && (current.isAir() || current.canBeReplaced() || WorksPlan.convertible(current, target));
    }

    /**
     * Le Batisseur peut-il retirer ce bloc ? Tout bloc cassable sans entite de bloc, plus les lits, panneaux, bannieres et les coffres ou
     * tonneaux VIDES ; jamais un bloc metier, une machine ni un rangement plein (« gene » : a retirer a la main).
     */
    public static boolean canRemove(ServerLevel level, BlockPos pos, BlockState state) {
        if (state.isAir() || state.getBlock() instanceof LiquidBlock || state.getDestroySpeed(level, pos) < 0) {
            return false;
        }
        if (!state.hasBlockEntity()) {
            return true;
        }
        BlockEntity be = level.getBlockEntity(pos);
        if (be == null || be instanceof BedBlockEntity || be instanceof SignBlockEntity || be instanceof BannerBlockEntity) {
            return true;
        }
        if (be instanceof net.minecraft.world.level.block.entity.ChestBlockEntity || be instanceof net.minecraft.world.level.block.entity.BarrelBlockEntity) {
            IItemHandler h = be.getCapability(ForgeCapabilities.ITEM_HANDLER, null).orElse(null);
            if (h == null) {
                return false;
            }
            for (int i = 0; i < h.getSlots(); i++) {
                if (!h.getStackInSlot(i).isEmpty()) {
                    return false;
                }
            }
            return true;
        }
        return false;
    }

    /** Quelqu'un (habitant, joueur, bete) se tient-il sur la case ? */
    static boolean occupied(ServerLevel level, BlockPos pos) {
        return !level.getEntitiesOfClass(LivingEntity.class, new AABB(pos), LivingEntity::isAlive).isEmpty();
    }

    // ------------------------------------------------------------------ releve

    /** Volume englobant du plan, en cases. */
    long volume() {
        AABB box = plan.bounds();
        return box == null ? 0 : (long) box.getXsize() * (long) box.getYsize() * (long) box.getZsize();
    }

    /** Avancement du releve en cours (0..100). */
    public int surveyPct() {
        long v = volume();
        return v <= 0 ? 100 : (int) Math.min(100, sIndex * 100L / v);
    }

    /** Repart d'un releve (nouveau plan, reparation, verification) : les compteurs du devis repartent de zero. */
    public void resurvey() {
        phase = SURVEYING;
        sIndex = 0;
        sBill.clear();
        sFirst.clear();
        sPlace = sRemove = sBlocked = 0;
        layer = Integer.MAX_VALUE;
        cursor = 0;
        found = false;
        postponed = 0;
        waitUntil = 0;
        missing = null;
        claims.clear();
    }

    /**
     * Une tranche du releve ({@code budget} cases du volume, du bas vers le haut) ; vrai quand le releve est fini (l'etape suivante est
     * alors choisie : retraits, poses ou fini).
     */
    public boolean survey(ServerLevel level, int budget, long now) {
        AABB box = plan.bounds();
        if (box == null) {
            finishSurvey(now);
            return true;
        }
        int x0 = (int) Math.floor(box.minX), y0 = (int) Math.floor(box.minY), z0 = (int) Math.floor(box.minZ);
        int sx = (int) box.getXsize(), sy = (int) box.getYsize(), sz = (int) box.getZsize();
        long total = (long) sx * sy * sz;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int n = 0; n < budget && sIndex < total; n++, sIndex++) {
            int i = sIndex;
            int y = i / (sx * sz), rest = i % (sx * sz);
            pos.set(x0 + rest % sx, y0 + y, z0 + rest / sx);
            BlockState target = plan.target(pos);
            if (target == null || !level.isLoaded(pos)) {
                continue;
            }
            BlockState current = level.getBlockState(pos);
            if (WorksPlan.matches(current, target)) {
                continue;
            }
            boolean remove = needsRemoval(current, target);
            if (remove && !canRemove(level, pos, current)) {
                sBlocked++;
                continue;
            }
            if (remove) {
                sRemove++;
            }
            BlockState after = remove ? Blocks.AIR.defaultBlockState() : current;
            if (needsPlacement(after, target)) {
                ItemStack need = WorksPlan.requiredItem(level, pos, target, after);
                if (need.isEmpty() && !WorksPlan.isFreeHalf(target) && !WorksPlan.convertible(after, target)) {
                    sBlocked++;
                    continue;
                }
                sPlace++;
                if (!need.isEmpty()) {
                    sBill.merge(need.getItem(), 1, Integer::sum);
                    sFirst.merge(need.getItem(), pos.getY(), Math::min);
                }
            } else if (!remove && !target.isAir()) {
                //liquide ou bloc impossible a remplacer
                sBlocked++;
            }
        }
        if (sIndex >= total) {
            finishSurvey(now);
            return true;
        }
        return false;
    }

    private void finishSurvey(long now) {
        bill.clear();
        first.clear();
        //Devis dans l'ordre des poses (couche la plus basse d'abord)
        List<Map.Entry<Item, Integer>> order = new ArrayList<>(sBill.entrySet());
        order.sort((a, b) -> Integer.compare(sFirst.getOrDefault(a.getKey(), 0), sFirst.getOrDefault(b.getKey(), 0)));
        for (Map.Entry<Item, Integer> e : order) {
            bill.put(e.getKey(), e.getValue());
        }
        first.putAll(sFirst);
        toPlace = sPlace;
        toRemove = sRemove;
        blocked = sBlocked;
        layer = Integer.MAX_VALUE;
        cursor = 0;
        found = false;
        postponed = 0;
        if (toRemove > 0) {
            phase = CLEARING;
        } else if (toPlace > 0) {
            phase = BUILDING;
        } else {
            phase = DONE;
            doneAt = now;
            nextCheck = now + CHECK_EVERY;
        }
    }

    // ------------------------------------------------------------------ prochaine case

    /** Une case a traiter : a retirer, ou a poser avec son materiau (vide : moitie haute, terre faconnee sur place). */
    public record Step(BlockPos pos, boolean remove, ItemStack need) {
    }

    /** Rendu par {@link #next} quand la recherche n'a pas fini sa couche dans son budget : on cherche encore au prochain appel. */
    public static final Step MORE = new Step(BlockPos.ZERO, false, ItemStack.EMPTY);

    /**
     * La prochaine case a traiter (reservee pour {@link #CLAIM} ticks), {@link #MORE} si la recherche continue, ou null : rien a faire pour
     * l'instant (etape changee, attente de materiaux, fini). {@code has} : le materiau est-il a portee (porte par le Batisseur ou au
     * stockage) ? {@code postpone} : case laissee pour plus tard (hors d'atteinte : bloc metier, {@link JobTile#skipped}).
     */
    @Nullable
    public Step next(ServerLevel level, Predicate<Item> has, Predicate<BlockPos> postpone, long now) {
        if (phase != CLEARING && phase != BUILDING || now < waitUntil) {
            return null;
        }
        AABB box = plan.bounds();
        if (box == null) {
            resurvey();
            return null;
        }
        int x0 = (int) Math.floor(box.minX), z0 = (int) Math.floor(box.minZ), sx = (int) box.getXsize(), sz = (int) box.getZsize();
        int yTop = (int) Math.floor(box.maxY) - 1, yBottom = (int) Math.floor(box.minY);
        boolean removing = phase == CLEARING;
        if (layer == Integer.MAX_VALUE) {
            layer = removing ? yTop : yBottom;
            cursor = 0;
            found = false;
            if (!removing) {
                postponed = 0;
                missing = null;
            }
        }
        int size = sx * sz;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int n = 0; n < SCAN; n++) {
            if (cursor >= size) {
                //fin d'une passe de la couche : elle avance si rien n'y reste a faire
                cursor = 0;
                if (!found) {
                    layer += removing ? -1 : 1;
                    if (removing && layer < yBottom) {
                        phase = BUILDING;
                        layer = Integer.MAX_VALUE;
                        return null;
                    }
                    if (!removing && layer > yTop) {
                        layer = Integer.MAX_VALUE;
                        if (postponed > 0) {
                            //des poses ont attendu : nouvelle passe apres une attente (materiaux en route)
                            waitUntil = now + WAIT;
                        } else {
                            //verification : un releve dit si tout est fait (ou ce qui a ete defait entre-temps)
                            missing = null;
                            resurvey();
                        }
                        return null;
                    }
                }
                found = false;
                continue;
            }
            int index = cursor++;
            int row = index / sx, col = index % sx;
            if ((row & 1) == 1) {
                col = sx - 1 - col;
            }
            pos.set(x0 + col, layer, z0 + row);
            if (!level.isLoaded(pos)) {
                continue;
            }
            BlockState target = plan.target(pos);
            if (target == null) {
                continue;
            }
            BlockState current = level.getBlockState(pos);
            if (WorksPlan.matches(current, target)) {
                continue;
            }
            Long claim = claims.get(pos);
            if (claim != null && claim > now) {
                found = true;
                continue;
            }
            if (removing) {
                if (needsRemoval(current, target) && canRemove(level, pos, current)) {
                    if (postpone.test(pos)) {
                        continue;
                    }
                    found = true;
                    cursor--;
                    claims.put(pos.immutable(), now + CLAIM);
                    return new Step(pos.immutable(), true, ItemStack.EMPTY);
                }
            } else if (needsPlacement(current, target)) {
                ItemStack need = WorksPlan.requiredItem(level, pos, target, current);
                if (need.isEmpty() && !WorksPlan.isFreeHalf(target) && !WorksPlan.convertible(current, target)) {
                    continue;
                }
                if (!need.isEmpty() && !has.test(need.getItem())) {
                    postponed++;
                    missing = need.getItem();
                    continue;
                }
                if (postpone.test(pos)) {
                    postponed++;
                    continue;
                }
                found = true;
                cursor--;
                claims.put(pos.immutable(), now + CLAIM);
                return new Step(pos.immutable(), false, need);
            }
        }
        return MORE;
    }

    /** Fin du geste sur une case : sa reservation tombe. */
    public void release(BlockPos pos) {
        claims.remove(pos);
    }

    /** Un bloc pose : devis et avancement. */
    public void placedOne(@Nullable Item item) {
        placed++;
        worked = true;
        toPlace = Math.max(0, toPlace - 1);
        if (item != null && item != Items.AIR) {
            Integer n = bill.get(item);
            if (n != null) {
                if (n <= 1) {
                    bill.remove(item);
                } else {
                    bill.put(item, n - 1);
                }
            }
        }
    }

    public void removedOne() {
        removed++;
        worked = true;
        toRemove = Math.max(0, toRemove - 1);
    }

    /** Avancement (0..100) : fait / (fait + reste). */
    public int pct() {
        if (phase == DONE) {
            return 100;
        }
        int done = placed + removed, left = toPlace + toRemove;
        return done + left == 0 ? 0 : (int) (done * 100L / (done + left));
    }

    /** Couche en cours et nombre de couches (affichage), ou null hors retraits et poses. */
    @Nullable
    public int[] layerInfo() {
        AABB box = plan.bounds();
        if (box == null || phase != CLEARING && phase != BUILDING || layer == Integer.MAX_VALUE) {
            return null;
        }
        int yBottom = (int) Math.floor(box.minY), n = (int) box.getYsize();
        return new int[]{layer - yBottom + 1, n};
    }

    /** Ce que le chantier demande a avoir au stockage : les 6 premiers materiaux du devis (ordre des poses), une pile au plus chacun. */
    public Map<Item, Integer> needs() {
        Map<Item, Integer> out = new LinkedHashMap<>();
        if (phase == DONE) {
            return out;
        }
        for (Map.Entry<Item, Integer> e : bill.entrySet()) {
            if (out.size() >= 6) {
                break;
            }
            if (e.getValue() > 0) {
                out.put(e.getKey(), Math.min(e.getKey().getMaxStackSize(), e.getValue()));
            }
        }
        return out;
    }

    /** Le plan pose-t-il un lit (une Maison) ? */
    public boolean hasBeds() {
        for (WorksPlan.Op op : plan.ops) {
            for (Map.Entry<BlockPos, BlockState> e : op.blocks.entrySet()) {
                BlockState s = e.getValue();
                if (s.getBlock() instanceof BedBlock && s.getValue(BedBlock.PART) == BedPart.FOOT && s == plan.target(e.getKey())) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Plan inverse : chaque bloc plein que pose ce plan redevient de l'air (bouton « Demolir »). */
    public WorksPlan demolitionPlan() {
        Map<BlockPos, BlockState> out = new LinkedHashMap<>();
        for (WorksPlan.Op op : plan.ops) {
            for (BlockPos p : op.blocks.keySet()) {
                BlockState t = plan.target(p);
                if (t != null && !t.isAir()) {
                    out.put(p, Blocks.AIR.defaultBlockState());
                }
            }
        }
        WorksPlan w = new WorksPlan();
        if (!out.isEmpty()) {
            w.ops.add(WorksPlan.Op.place(WorksPlan.Kind.PASTE, out));
        }
        return w;
    }

    // ------------------------------------------------------------------ sauvegarde

    CompoundTag save() {
        CompoundTag t = new CompoundTag();
        t.put("plan", plan.save());
        t.putString("name", name);
        t.putBoolean("demolition", demolition);
        t.putBoolean("done", phase == DONE);
        t.putInt("placed", placed);
        t.putInt("removed", removed);
        t.putLong("doneAt", doneAt);
        t.putBoolean("parcel", parcelTried);
        t.putBoolean("worked", worked);
        t.putInt("builds", builds);
        //devis du dernier releve : l'ecran le montre des le chargement (un releve le refait aussitot)
        ListTag b = new ListTag();
        for (Map.Entry<Item, Integer> e : bill.entrySet()) {
            CompoundTag c = new CompoundTag();
            c.putString("item", BuiltInRegistries.ITEM.getKey(e.getKey()).toString());
            c.putInt("n", e.getValue());
            b.add(c);
        }
        t.put("bill", b);
        return t;
    }

    static BuildSite load(ServerLevel level, CompoundTag t) {
        BuildSite s = new BuildSite(WorksPlan.load(t.getCompound("plan"), WorksPlan.blocks(level)), t.getString("name"));
        s.demolition = t.getBoolean("demolition");
        s.placed = t.getInt("placed");
        s.removed = t.getInt("removed");
        s.doneAt = t.getLong("doneAt");
        s.parcelTried = t.getBoolean("parcel");
        s.worked = t.getBoolean("worked");
        s.builds = t.getInt("builds");
        for (Tag e : t.getList("bill", Tag.TAG_COMPOUND)) {
            CompoundTag c = (CompoundTag) e;
            Item it = BuiltInRegistries.ITEM.get(ResourceLocation.tryParse(c.getString("item")));
            if (it != Items.AIR) {
                s.bill.put(it, c.getInt("n"));
            }
        }
        if (t.getBoolean("done")) {
            s.phase = DONE;
            s.bill.clear();
        } else {
            //reprise : un releve retrouve l'etape (retraits ou poses) et le devis exact
            s.resurvey();
        }
        return s;
    }
}
