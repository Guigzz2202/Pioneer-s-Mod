package fr.pioneers.api.machine;

import java.util.ArrayList;
import java.util.List;

/**
 * 1.0.7 (Guillaume, 13/12/2026 : « certaines cases sont mal disposees : 3 cases d'item sur la premiere ligne puis 1 en bas au lieu de 2 x 2 ») :
 * GRILLE EQUILIBREE d'un groupe de cases (entrees, sorties, reserves), commune a toutes les interfaces (machines compactes, controleurs de
 * multiblocs, postes de la ferme). Regles (permanentes, controlees par {@code tools/check_machine_api.py}) :
 * <ul>
 *   <li>on choisit le nombre de colonnes qui laisse le moins de places vides, puis la grille la plus carree, puis la moins haute
 *   (4 cases = 2 x 2, 5 = 3 + 2, 7 = 4 + 3, 3 sorties dans une colonne de 2 au plus = une colonne de 3) ;</li>
 *   <li>les rangees ne different jamais de plus d'une case, les plus longues en haut ; une rangee plus courte est CENTREE ;</li>
 *   <li>au plus {@code maxRows} rangees (3 dans une zone de jauges de 60) ; s'il le faut, plus de colonnes.</li>
 * </ul>
 */
public final class SlotGrid {

    private SlotGrid() {
    }

    /** Taille de chaque rangee (de haut en bas) pour {@code n} cases, au plus {@code maxCols} colonnes et {@code maxRows} rangees. */
    public static int[] rows(int n, int maxCols, int maxRows) {
        if (n <= 0) {
            return new int[0];
        }
        maxCols = Math.max(1, maxCols);
        maxRows = Math.max(1, maxRows);
        int bestC = -1, bestScore = Integer.MAX_VALUE;
        for (int c = 1; c <= maxCols; c++) {
            int r = (n + c - 1) / c;
            if (r > maxRows) {
                continue;
            }
            //places vides d'abord, puis l'ecart a une grille carree ; a egalite, la plus large (moins de rangees)
            int score = (r * c - n) * 10 + Math.abs(c - r);
            if (score <= bestScore) {
                bestScore = score;
                bestC = c;
            }
        }
        if (bestC < 0) {
            bestC = (n + maxRows - 1) / maxRows;
        }
        int r = (n + bestC - 1) / bestC;
        int[] out = new int[r];
        int base = n / r, extra = n % r;
        for (int i = 0; i < r; i++) {
            out[i] = base + (i < extra ? 1 : 0);
        }
        return out;
    }

    /** Nombre de colonnes de la grille (rangee la plus longue). */
    public static int cols(int[] rows) {
        int c = 0;
        for (int r : rows) {
            c = Math.max(c, r);
        }
        return c;
    }

    /**
     * Coins des objets (16 x 16) des {@code n} cases, dans l'ordre (de gauche a droite puis de haut en bas) : la grille commence a {@code x}
     * (bord gauche de la premiere colonne, cadre compris), centree en hauteur dans {@code [top, top + height]} ; {@code stepY} : pas vertical
     * (18 pour des cases, plus pour des cases a barre d'avancement).
     */
    public static List<int[]> place(int n, int maxCols, int maxRows, int x, int top, int height, int stepY) {
        int[] rows = rows(n, maxCols, maxRows);
        int cols = cols(rows);
        int slot = StandardLayout.SLOT;
        int gridH = rows.length == 0 ? slot : rows.length * stepY - (stepY - slot);
        int y0 = top + (height - gridH) / 2 + 1;
        List<int[]> out = new ArrayList<>();
        for (int r = 0; r < rows.length; r++) {
            //rangee plus courte : centree (demi-case quand l'ecart est impair)
            int x0 = x + 1 + (cols - rows[r]) * slot / 2;
            for (int i = 0; i < rows[r]; i++) {
                out.add(new int[]{x0 + i * slot, y0 + r * stepY});
            }
        }
        return out;
    }

    /** Largeur occupee par la grille de {@code n} cases (cadres compris). */
    public static int width(int n, int maxCols, int maxRows) {
        return n <= 0 ? 0 : cols(rows(n, maxCols, maxRows)) * StandardLayout.SLOT;
    }
}
