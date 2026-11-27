package com.barabar.insight;

/** Lets tests in other packages reach the package-private percentage arithmetic. */
public final class InsightServiceTestAccess {

    private InsightServiceTestAccess() {
    }

    public static int[] basisPoints(long[] amounts) {
        return InsightService.basisPoints(amounts);
    }
}
