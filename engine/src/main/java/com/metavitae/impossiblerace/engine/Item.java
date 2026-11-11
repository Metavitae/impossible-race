package com.metavitae.impossiblerace.engine;

/** Everything a pickup can give. Power-ups act on you or the ghost; pools (oil, ice, glue) drop behind, the meteor rock and rockets go ahead. */
public enum Item {
    WARP("Warp", false), SHIELD("Shield", false), GRIP("Grip tires", false), SLOW_GHOST("Slow the ghost", false),
    SLICK("Oil plasma", true), ICE("Ice bomb", true), GLUE("Glue pool", true), METEOR("Meteor rock", true), ROCKET("Rocket", true);

    public final String label; public final boolean ammo;
    Item(String label, boolean ammo) { this.label = label; this.ammo = ammo; }

    /** Shots that slide and stay (rockets do not stay). */
    public boolean staysOnTrack() { return this == SLICK || this == ICE || this == GLUE || this == METEOR; }
}
