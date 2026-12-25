package com.metavitae.impossiblerace.engine;

/**
 * The computer's pilots go to the marketplace too (founder, Dec 25: "rivals buy parts too"). What each one owns is worked out from
 * its own points in the Grand Prix: they win the same prizes, keep half of them (the other half is their team's), and pay the same prices, so a season already begun needs nothing new saved.
 */
public final class Shop {
    private Shop() { }
    /** What the next level of a part costs, for everyone. */
    public static final int[] PRICE = {500, 1000, 1700};
    /** What each ship buys first (0 engine, 1 steering, 2 weapons): Daybreak, Needle, Brick, Glide, Beetle, Arrow. Shields are the player's alone: rivals never carry one. */
    static final int[][] LIKES = {{0, 1, 2}, {1, 0, 2}, {2, 0, 1}, {1, 2, 0}, {0, 2, 1}, {0, 1, 2}};

    /** Money of its own so far. Prizes by place are 1200 to 200 and points 10 to 1: 125 a point and 75 a race come close to the prizes; it keeps half.
     *  Half is measured (Dec 25, whole seasons, the autopilot flying): it wins nearly all early races, about half in the middle, one in eight at the end.
     *  With all the money the middle was harder than the end; with no parts at all it still won 6 in 10 at the end. */
    public static int earned(int points, int races) { return (points * 125 + races * 75) / 2; }

    /** Levels (engine, steering, weapons, shield) that ship `who` owns after `races` races with `points` points: one level of each in turn, its favourite first. */
    public static int[] parts(int who, int points, int races) {
        int[] lv = new int[4]; int money = earned(points, races);
        for (int level = 0; level < 3; level++) for (int p : LIKES[Math.floorMod(who, 6)]) { if (money < PRICE[level]) return lv; money -= PRICE[level]; lv[p]++; }
        return lv;
    }
}
