package com.sacdj.reachthrough;

/**
 * Nothing is drawn through walls: Item Glow, Break Indicators (other players' breaks), Mine Area, Layer Guard,
 * Fancy Select and the Snowball / Snow Boots marks all stay behind blocks like normal objects, and their
 * through-walls settings are hidden. Always on in the public build.
 */
public final class NoEsp {
    private NoEsp() {}

    public static boolean forced() {
        return true;
    }
}
