package fr.pioneers.society.village.job;

import fr.pioneers.tech.forge.ForgeHeat;
import fr.pioneers.tech.kinetics.KineticTile;
import java.util.Locale;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.energy.IEnergyStorage;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.capability.IFluidHandler;

/**
 * 1.1.0 (lot 7) : l'energie d'un bloc metier avance (specification, Energie) : le bloc la prend a ses voisins a chaque geste, sans
 * jamais toucher a une machine. ROTATION : un arbre du reseau cinetique qui tourne (16 tr/min au moins) et dont le bout donne sur le bloc ;
 * CHALEUR : un foyer du mod allume a 800 degres au moins ({@link ForgeHeat.HeatSource}) ; VAPEUR : un reservoir voisin qui contient de la
 * vapeur (25 mB par geste) ; FE : un stockage d'energie voisin (200 FE par geste, ateliers MKI). Sans energie : etat « Pas d'energie ».
 */
public enum JobEnergy {
    NONE, ROTATION, HEAT, STEAM, FE;

    public static final double MIN_RPM = 16;
    public static final int MIN_HEAT_C = 800, STEAM_MB = 25, FE_PER_GESTURE = 200;

    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static boolean has(ServerLevel level, BlockPos pos, JobEnergy e) {
        return e == NONE || find(level, pos, e, false);
    }

    public static void consume(ServerLevel level, BlockPos pos, JobEnergy e) {
        if (e == STEAM || e == FE) {
            find(level, pos, e, true);
        }
    }

    private static boolean find(ServerLevel level, BlockPos pos, JobEnergy e, boolean take) {
        for (Direction d : Direction.values()) {
            BlockPos n = pos.relative(d);
            if (!level.isLoaded(n)) {
                continue;
            }
            BlockEntity be = level.getBlockEntity(n);
            if (be == null) {
                continue;
            }
            switch (e) {
                case ROTATION -> {
                    if (be instanceof KineticTile k && Math.abs(k.getSpeed()) >= MIN_RPM && k.shaftFactor(d.getOpposite()) != 0) {
                        return true;
                    }
                }
                case HEAT -> {
                    if (be instanceof ForgeHeat.HeatSource h && h.isLit() && h.heatC() >= MIN_HEAT_C) {
                        return true;
                    }
                }
                case STEAM -> {
                    IFluidHandler f = be.getCapability(ForgeCapabilities.FLUID_HANDLER, d.getOpposite()).orElse(null);
                    if (f != null) {
                        for (int i = 0; i < f.getTanks(); i++) {
                            FluidStack fs = f.getFluidInTank(i);
                            if (!fs.isEmpty() && fs.getAmount() >= STEAM_MB
                                && BuiltInRegistries.FLUID.getKey(fs.getFluid()).getPath().contains("steam")) {
                                if (take) {
                                    f.drain(new FluidStack(fs, STEAM_MB), IFluidHandler.FluidAction.EXECUTE);
                                }
                                return true;
                            }
                        }
                    }
                }
                case FE -> {
                    IEnergyStorage es = be.getCapability(ForgeCapabilities.ENERGY, d.getOpposite()).orElse(null);
                    if (es != null && es.extractEnergy(FE_PER_GESTURE, true) >= FE_PER_GESTURE) {
                        if (take) {
                            es.extractEnergy(FE_PER_GESTURE, false);
                        }
                        return true;
                    }
                }
                default -> {
                }
            }
        }
        return false;
    }
}
