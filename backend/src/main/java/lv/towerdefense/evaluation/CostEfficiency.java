package lv.towerdefense.evaluation;

/**
 * S7 — cost efficiency of a single tower option, relative to the most efficient option of the scenario.
 * <p>
 * Efficiency of an option = S1 route coverage per currency unit, {@code e = coverage / price}. The best option
 * (largest {@code e}) gets {@value #SCALE}; every other option {@code round(1000 * e / e_best)}. Options covering
 * nothing get 0; if no option covers anything, every option gets 0 (no division by zero).
 * <p>
 * The layout value is the <b>sum</b> over built towers, not total benefit divided by total spending, so a single
 * cheap tower cannot beat a layout that adds further useful towers (each useful tower adds a positive amount).
 */
public final class CostEfficiency {

    public static final int SCALE = 1000;

    private CostEfficiency() {
    }

    /**
     * @param coverage     S1 of the option
     * @param price        price of the option (&gt; 0)
     * @param bestCoverage S1 of the most efficient option of the scenario
     * @param bestPrice    price of the most efficient option
     */
    public static int relative(int coverage, int price, int bestCoverage, int bestPrice) {
        if (coverage <= 0 || bestCoverage <= 0) {
            return 0;
        }
        // e / e_best = (coverage / price) / (bestCoverage / bestPrice)
        return (int) Math.round(SCALE * ((double) coverage * bestPrice) / ((double) price * bestCoverage));
    }

    /** True if {@code coverage1 / price1 > coverage2 / price2}, compared exactly in integers. */
    public static boolean moreEfficient(int coverage1, int price1, int coverage2, int price2) {
        return (long) coverage1 * price2 > (long) coverage2 * price1;
    }
}
