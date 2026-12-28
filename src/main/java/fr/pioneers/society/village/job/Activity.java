package fr.pioneers.society.village.job;

import fr.pioneers.society.habitant.HabitantEntity;
import fr.pioneers.society.village.parcel.Parcel;
import java.util.List;
import java.util.function.Consumer;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;

/**
 * 1.1.0 (lot 3) : ce qu'un metier propose a son habitant (specification, L'IA : {@code Activity.nextTask(habitant)}). Une tache = une cible
 * ou se rendre, la duree du geste et son effet sur le monde. Pas de tache = une raison d'arret ({@link Ctx#status}), l'habitant rentre et
 * reessaie plus tard. Calculs bornes : chaque appel lit au plus quelques dizaines de colonnes a partir du curseur du bloc metier.
 */
public interface Activity {

    @Nullable
    Task next(Ctx c);

    /**
     * Une tache : marcher jusqu'a {@code target}, geste de {@code ticks}, puis {@code effect}. {@code climb} (lot 4) : la cible est dans
     * un puits, l'habitant y descend (et en remonte) par l'echelle ({@code Ctx.via} : haut de la colonne de l'echelle). {@code far} (lot 16) :
     * le geste se fait de plus loin (Batisseur : 4,5 blocs au sol, jusqu'a 9 au-dessus, 4 en dessous : un toit se pose depuis le sol).
     */
    record Task(BlockPos target, int ticks, Consumer<Ctx> effect, boolean climb, boolean far) {
        public Task(BlockPos target, int ticks, Consumer<Ctx> effect) {
            this(target, ticks, effect, false, false);
        }

        public Task(BlockPos target, int ticks, Consumer<Ctx> effect, boolean climb) {
            this(target, ticks, effect, climb, false);
        }
    }

    /** Ce que voit l'activite. {@code status} = cle de la raison d'arret quand aucune tache n'est proposee. */
    final class Ctx {
        public final ServerLevel level;
        public final HabitantEntity h;
        public final JobTile tile;
        public final JobKind kind;
        public final Parcel building;
        public final List<Parcel> works;
        public String status = "nothing";
        /** Cible de la tache dont l'effet s'applique (posee par le but de l'habitant). */
        public BlockPos target = BlockPos.ZERO;
        /** Puits (lot 4) : haut de la colonne de l'echelle (case de la bouche), ou null hors d'une mine. */
        @Nullable
        public BlockPos via;

        public Ctx(ServerLevel level, HabitantEntity h, JobTile tile, JobKind kind, Parcel building, List<Parcel> works) {
            this.level = level;
            this.h = h;
            this.tile = tile;
            this.kind = kind;
            this.building = building;
            this.works = works;
        }

        public int level() {
            return tile.level();
        }

        public long now() {
            return level.getGameTime();
        }

        /** 1.1.0 (lot 10) : une PRODUCTION (recolte, abattage, fabrication) : comptee au journal du bloc, puis rangee. */
        public void produce(ItemStack s) {
            tile.records.produce(level, s);
            store(s);
        }

        /** Range une pile au stockage ; le surplus tombe au pied de l'habitant (rien ne se perd). */
        public void store(ItemStack s) {
            if (s.isEmpty()) {
                return;
            }
            ItemStack rest = tile.store(level, s);
            if (!rest.isEmpty()) {
                level.addFreshEntity(new ItemEntity(level, h.getX(), h.getY() + 0.5, h.getZ(), rest));
            }
        }

        /** Applique le rendement de recolte du niveau (copies en plus, jamais sur une fabrication). */
        public int bonus(int count) {
            int pct = JobLevels.yieldBonus(level());
            if (pct <= 0 || count <= 0) {
                return count;
            }
            int extra = count * pct / 100;
            if (level.random.nextInt(100) < (count * pct) % 100) {
                extra++;
            }
            return count + extra;
        }
    }

    static Activity of(JobKind k) {
        return switch (k) {
            case LUMBER_CAMP -> LumberActivity.INSTANCE;
            case FARM -> FarmActivity.INSTANCE;
            case FISHING_HUT -> FishActivity.INSTANCE;
            case QUARRY_HUT -> QuarryActivity.INSTANCE;
            case MINE -> MineActivity.INSTANCE;
            case VILLAGE_WAREHOUSE -> CourierActivity.INSTANCE;
            case CARPENTER_WORKSHOP, MASON_WORKSHOP, POTTERY, TANNERY, VILLAGE_KITCHEN, MILL, FORGE_WORKSHOP, COPPERSMITHY, FOUNDRY_WORKSHOP,
                 TOOLSHOP, COMPONENTS_WORKSHOP, ELECTRIC_WORKSHOP -> CraftActivity.INSTANCE;
            case GUARD_POST -> GuardActivity.INSTANCE;
            case ANIMAL_PEN -> PenActivity.INSTANCE;
            case CONSTRUCTION_SITE -> BuildActivity.INSTANCE;
        };
    }
}
