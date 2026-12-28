package fr.pioneers.society.village.job;

import fr.pioneers.logistics.rail.track.TrackBlock;
import fr.pioneers.logistics.rail.track.TrackPlacement;
import fr.pioneers.logistics.robotics.RoboticsScheduler;
import fr.pioneers.logistics.robotics.RoboticsWorld;
import fr.pioneers.logistics.robotics.works.WorksPlan;
import fr.pioneers.society.village.hall.PlayerVillages;
import fr.pioneers.society.village.parcel.Parcel;
import fr.pioneers.society.village.parcel.ParcelData;
import fr.pioneers.society.village.parcel.ParcelLogic;
import fr.pioneers.society.village.parcel.ParcelType;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.level.BlockEvent;

/**
 * 1.1.0 (lot 16) : le Batisseur du Chantier. Il mene le plan confie au bloc ({@link BuildSite}) : il l'etudie au Chantier (releve), retire
 * ce qui gene du haut vers le bas (deblais au stockage si « Garder les deblais »), puis pose du bas vers le haut avec les materiaux qu'il
 * PORTE : quand il lui en faut, il va les charger au stockage du Chantier (4 piles, le materiau voulu d'abord puis les suivants du devis) ;
 * ce qui manque au stockage devient une demande (Coursier, entrepot, autre metier) et il va lui-meme le chercher s'il le peut. Il pose de
 * loin (un toit depuis le sol), jamais sur quelqu'un (il s'ecarte s'il est sur la case). Fini : la parcelle d'une maison est tracee seule.
 */
public final class BuildActivity implements Activity {

    static final BuildActivity INSTANCE = new BuildActivity();
    /** Duree d'un geste au niveau 1 : poser, retirer ; piles chargees par voyage. */
    static final int PLACE = 16, BREAK = 24, LOAD_STACKS = 4;

    private BuildActivity() {
    }

    @Override
    public @Nullable Task next(Ctx c) {
        SiteData data = SiteData.get(c.level);
        BuildSite s = data.site(c.tile.getBlockPos());
        SimpleContainer inv = c.h.getInventory();
        long now = c.now();
        if (s == null) {
            if (carries(inv)) {
                return unload(c);
            }
            c.status = "no_plan";
            return null;
        }
        if (s.phase == BuildSite.DONE && c.tile.settings.getBoolean("maintain") && now >= s.nextCheck) {
            //entretien : un releve de verification (ce qui a ete casse sera repose)
            s.nextCheck = now + BuildSite.CHECK_EVERY;
            s.resurvey();
        }
        if (s.phase == BuildSite.SURVEYING) {
            //il etudie le plan au Chantier (releve par tranches)
            return new Task(c.tile.getBlockPos(), 20, x -> study(x, s));
        }
        if (s.phase == BuildSite.DONE) {
            if (carries(inv)) {
                return unload(c);
            }
            c.status = "site_done";
            return null;
        }
        if (!c.tile.hasTool()) {
            c.status = "no_tool";
            return null;
        }
        //un materiau arrive (porte, ou livre au stockage) leve l'attente des poses
        if (s.waitUntil > now && s.missing != null && (count(inv, s.missing) > 0 || c.tile.count(c.level, x -> x.is(s.missing)) > 0)) {
            s.waitUntil = 0;
        }
        if (s.waitUntil > now) {
            if (carries(inv) && !carriesNeeded(inv, s)) {
                return unload(c);
            }
            c.status = s.missing != null ? "site_materials" : "site_wait";
            return null;
        }
        boolean keep = !c.tile.settings.getBoolean("no_debris");
        if (s.phase == BuildSite.CLEARING && keep && !c.tile.canStore(c.level, new ItemStack(Items.COBBLESTONE, 16))) {
            c.status = "storage_full";
            return null;
        }
        Map<Item, Boolean> memo = new HashMap<>();
        BuildSite.Step st = s.next(c.level, it -> memo.computeIfAbsent(it, i -> count(inv, i) > 0 || c.tile.count(c.level, x -> x.is(i)) > 0),
              p -> c.tile.skipped(p, now), now);
        if (st == null) {
            if (s.waitUntil > now) {
                c.status = s.missing != null ? "site_materials" : "site_wait";
                return null;
            }
            //etape changee (retraits finis, passe de poses finie : releve) : on enchaine
            return think(c);
        }
        if (st == BuildSite.MORE) {
            return think(c);
        }
        if (st.remove()) {
            return new Task(st.pos(), JobLevels.ticks(BREAK, c.level()), x -> remove(x, s), false, true);
        }
        if (!st.need().isEmpty() && count(inv, st.need().getItem()) == 0) {
            //le materiau est au stockage : il va le charger (la case sera retrouvee au retour)
            s.release(st.pos());
            Item first = st.need().getItem();
            return new Task(c.tile.getBlockPos(), 10, x -> load(x, s, first));
        }
        return new Task(st.pos(), JobLevels.ticks(PLACE, c.level()), x -> place(x, s), false, true);
    }

    /** Geste immediat sur place : la recherche continue au prochain appel (couche suivante, etape suivante). */
    private static Task think(Ctx c) {
        return new Task(c.h.blockPosition(), 2, x -> {
        });
    }

    private static Task unload(Ctx c) {
        return new Task(c.tile.getBlockPos(), 10, Supply::unload);
    }

    // ------------------------------------------------------------------ inventaire du Batisseur

    static boolean carries(SimpleContainer inv) {
        for (int i = 0; i < inv.getContainerSize(); i++) {
            if (!inv.getItem(i).isEmpty()) {
                return true;
            }
        }
        return false;
    }

    static boolean carriesNeeded(SimpleContainer inv, BuildSite s) {
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack it = inv.getItem(i);
            if (!it.isEmpty() && s.bill.containsKey(it.getItem())) {
                return true;
            }
        }
        return false;
    }

    static int count(SimpleContainer inv, Item item) {
        int n = 0;
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack it = inv.getItem(i);
            if (it.is(item)) {
                n += it.getCount();
            }
        }
        return n;
    }

    // ------------------------------------------------------------------ gestes

    /** Releve : une tranche au Chantier ; fini, le chantier passe a ses retraits, ses poses, ou il est fait. */
    static void study(Ctx c, BuildSite s) {
        if (s.phase != BuildSite.SURVEYING) {
            return;
        }
        if (s.survey(c.level, BuildSite.SURVEY, c.now()) && s.phase == BuildSite.DONE) {
            finished(c.level, c.tile, s);
        }
        SiteData.get(c.level).setDirty();
    }

    /**
     * Charge au stockage le materiau voulu puis les suivants du devis (ordre des poses), {@link #LOAD_STACKS} piles au plus ; ce qu'il
     * portait d'abord retourne au stockage (le chargement repart de zero, rien ne s'accumule).
     */
    static void load(Ctx c, BuildSite s, Item first) {
        Supply.unload(c);
        SimpleContainer inv = c.h.getInventory();
        List<Item> order = new ArrayList<>();
        order.add(first);
        for (Item it : s.bill.keySet()) {
            if (it != first) {
                order.add(it);
            }
        }
        int stacks = 0;
        for (Item it : order) {
            if (stacks >= LOAD_STACKS) {
                break;
            }
            int want = Math.min(it.getMaxStackSize(), Math.max(1, s.bill.getOrDefault(it, 1))) - count(inv, it);
            if (want <= 0) {
                continue;
            }
            ItemStack got = c.tile.take(c.level, x -> x.is(it), want);
            if (got.isEmpty()) {
                continue;
            }
            ItemStack rest = inv.addItem(got);
            if (!rest.isEmpty()) {
                c.tile.store(c.level, rest);
                break;
            }
            stacks++;
        }
    }

    static void place(Ctx c, BuildSite s) {
        BlockPos pos = c.target.immutable();
        s.release(pos);
        BlockState target = s.plan.target(pos);
        if (target == null) {
            return;
        }
        BlockState current = c.level.getBlockState(pos);
        if (WorksPlan.matches(current, target) || !BuildSite.needsPlacement(current, target)) {
            return;
        }
        //jamais de bloc sur quelqu'un : le Batisseur s'ecarte, un autre attend que la case se libere
        if (BuildSite.occupied(c.level, pos)) {
            if (c.h.getBoundingBox().intersects(new AABB(pos))) {
                stepAside(c, s, pos);
            } else {
                c.tile.skip.put(pos, c.now() + 100);
            }
            return;
        }
        ItemStack need = WorksPlan.requiredItem(c.level, pos, target, current);
        if (!need.isEmpty()) {
            SimpleContainer inv = c.h.getInventory();
            int slot = -1;
            for (int i = 0; i < inv.getContainerSize() && slot < 0; i++) {
                if (inv.getItem(i).is(need.getItem())) {
                    slot = i;
                }
            }
            if (slot < 0) {
                return;
            }
            inv.removeItem(slot, 1);
        }
        BlockState placed = WorksPlan.placedState(target);
        c.level.setBlock(pos, placed, Block.UPDATE_ALL | Block.UPDATE_KNOWN_SHAPE);
        if (placed.getBlock() instanceof TrackBlock) {
            //une voie posee se raccorde aux voies du monde hors du plan (comme les unites de la robotique)
            TrackPlacement.worksChanged(c.level, pos, false, p -> s.plan.target(p) != null);
        }
        CompoundTag config = s.plan.configAt(pos);
        if (config != null) {
            RoboticsScheduler.applyConfig(c.level, pos, config);
        }
        SoundType sound = placed.getSoundType(c.level, pos, c.h);
        c.level.playSound(null, pos, sound.getPlaceSound(), SoundSource.BLOCKS, (sound.getVolume() + 1) / 2F, sound.getPitch() * 0.8F);
        s.placedOne(need.isEmpty() ? null : need.getItem());
        c.tile.addXp(1);
        SiteData.get(c.level).setDirty();
    }

    static void remove(Ctx c, BuildSite s) {
        BlockPos pos = c.target.immutable();
        s.release(pos);
        BlockState target = s.plan.target(pos);
        BlockState current = c.level.getBlockState(pos);
        if (target == null || WorksPlan.matches(current, target) || !BuildSite.needsRemoval(current, target) || !BuildSite.canRemove(c.level, pos, current)) {
            return;
        }
        boolean keep = !c.tile.settings.getBoolean("no_debris");
        ItemStack tool = c.tile.tool.getStackInSlot(0).copy();
        List<ItemStack> drops = new ArrayList<>(Block.getDrops(current, c.level, pos, c.level.getBlockEntity(pos), c.h, tool));
        //moitie d'un bloc double (lit, porte, grande plante) : son objet, sinon il se perdrait avec l'autre moitie
        if (drops.isEmpty() && (current.getBlock() instanceof BedBlock || current.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF))) {
            drops.add(new ItemStack(current.getBlock().asItem()));
        }
        if (keep) {
            for (ItemStack d : drops) {
                if (!d.isEmpty() && !c.tile.canStore(c.level, d)) {
                    return;
                }
            }
        }
        //accord des mods de protection (comme un joueur qui casse le bloc)
        FakePlayer fake = RoboticsWorld.fakePlayer(c.level);
        fake.setPos(c.h.getX(), c.h.getY(), c.h.getZ());
        if (MinecraftForge.EVENT_BUS.post(new BlockEvent.BreakEvent(c.level, pos, current, fake))) {
            c.tile.skip.put(pos, c.now() + 6000);
            return;
        }
        c.level.destroyBlock(pos, false, c.h);
        if (current.getBlock() instanceof TrackBlock) {
            TrackPlacement.worksChanged(c.level, pos, true, p -> s.plan.target(p) != null);
        }
        if (keep) {
            //les deblais comptent comme production du Chantier : le Coursier emporte a l'entrepot ce qui ne sert pas au plan
            for (ItemStack d : drops) {
                c.produce(d);
            }
        }
        c.tile.wear(c.level, c.level.random);
        s.removedOne();
        c.tile.addXp(1);
        SiteData.get(c.level).setDirty();
    }

    /** Le Batisseur est sur la case a poser : il passe sur la place libre la plus proche (sol porteur, hors des poses du plan). */
    static void stepAside(Ctx c, BuildSite s, BlockPos pos) {
        BlockPos best = null;
        double bestD = Double.MAX_VALUE;
        for (int dy = 2; dy >= -1; dy--) {
            for (int dx = -3; dx <= 3; dx++) {
                for (int dz = -3; dz <= 3; dz++) {
                    BlockPos p = pos.offset(dx, dy, dz);
                    if (p.equals(pos) || !c.level.getBlockState(p).getCollisionShape(c.level, p).isEmpty()
                        || !c.level.getBlockState(p.above()).getCollisionShape(c.level, p.above()).isEmpty()
                        || !c.level.getBlockState(p.below()).isFaceSturdy(c.level, p.below(), Direction.UP)) {
                        continue;
                    }
                    BlockState t = s.plan.target(p), t2 = s.plan.target(p.above());
                    if (t != null && !t.isAir() || t2 != null && !t2.isAir()) {
                        continue;
                    }
                    double d = p.distSqr(pos);
                    if (d < bestD) {
                        bestD = d;
                        best = p;
                    }
                }
            }
        }
        BlockPos to = best != null ? best : c.tile.getBlockPos().above();
        c.h.getNavigation().stop();
        c.h.teleportTo(to.getX() + 0.5, to.getY(), to.getZ() + 0.5);
    }

    /**
     * Echafaudage : une case ou se tenir pour atteindre {@code target} quand le chemin n'y mene pas (haut d'un mur, toit d'une tour) : sol
     * porteur, deux cases libres, a 4 blocs au plus a l'horizontale et de 1 a 9 blocs sous la cible ; la plus proche. Null si aucune.
     */
    @Nullable
    public static BlockPos perch(ServerLevel level, BlockPos target) {
        BlockPos best = null;
        double bestD = Double.MAX_VALUE;
        for (int dy = -1; dy >= -9; dy--) {
            for (int dx = -4; dx <= 4; dx++) {
                for (int dz = -4; dz <= 4; dz++) {
                    if (dx == 0 && dz == 0 && dy == -1) {
                        continue;
                    }
                    BlockPos p = target.offset(dx, dy, dz);
                    if (!level.isLoaded(p) || !level.getBlockState(p).getCollisionShape(level, p).isEmpty()
                        || !level.getBlockState(p.above()).getCollisionShape(level, p.above()).isEmpty()
                        || !level.getBlockState(p.below()).isFaceSturdy(level, p.below(), Direction.UP)) {
                        continue;
                    }
                    double d = p.distSqr(target);
                    if (d < bestD) {
                        bestD = d;
                        best = p;
                    }
                }
            }
        }
        return best;
    }

    /** Chantier fini : journal, et la parcelle d'une maison (lits) tracee seule si le reglage le permet. */
    static void finished(ServerLevel level, JobTile tile, BuildSite s) {
        if (!s.worked) {
            //verification d'entretien sans rien a reprendre : rien a annoncer
            return;
        }
        s.worked = false;
        tile.records.add(level, s.demolition ? "site_demolished" : s.builds == 0 ? "site_built" : "site_repaired", Component.literal(s.name));
        s.builds++;
        if (!s.demolition && !s.parcelTried && !tile.settings.getBoolean("no_parcel") && s.hasBeds()) {
            s.parcelTried = true;
            Component r = houseParcel(level, tile, s);
            if (r != null) {
                tile.records.add(level, "site_parcel_fail", r);
            }
        }
        tile.setChanged();
    }

    /** Trace la Maison du plan fini (emprise de ses blocs pleins) ; rend la raison d'un echec, ou null. */
    @Nullable
    static Component houseParcel(ServerLevel level, JobTile tile, BuildSite s) {
        PlayerVillages.Village v = PlayerVillages.get(level.getServer()).at(level, tile.getBlockPos());
        if (v == null) {
            return Component.translatable("parcel.pioneers.fault.no_village");
        }
        int x0 = Integer.MAX_VALUE, y0 = Integer.MAX_VALUE, z0 = Integer.MAX_VALUE, x1 = Integer.MIN_VALUE, z1 = Integer.MIN_VALUE;
        for (WorksPlan.Op op : s.plan.ops) {
            for (BlockPos p : op.blocks.keySet()) {
                BlockState t = s.plan.target(p);
                if (t == null || t.isAir()) {
                    continue;
                }
                x0 = Math.min(x0, p.getX());
                y0 = Math.min(y0, p.getY());
                z0 = Math.min(z0, p.getZ());
                x1 = Math.max(x1, p.getX());
                z1 = Math.max(z1, p.getZ());
            }
        }
        if (x0 == Integer.MAX_VALUE) {
            return null;
        }
        int base = y0 + 1;
        Parcel q = new Parcel(-1, v.founder, x0, base - ParcelType.HOUSE.down, z0, x1, base + ParcelType.HOUSE.up, z1, base);
        String fault = ParcelLogic.createFault(level, v, q);
        if (fault != null) {
            return Component.translatable("parcel.pioneers.fault." + fault);
        }
        Parcel p = ParcelData.get(level).add(v.founder, q.x0, q.y0, q.z0, q.x1, q.y1, q.z1, base);
        p.beds = ParcelData.countBeds(level, p);
        tile.records.add(level, "site_parcel", Component.translatable("parcel.pioneers.type." + p.type().id()));
        return null;
    }
}
