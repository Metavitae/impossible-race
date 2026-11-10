package com.metavitae.impossiblerace.engine;

/** Everything a pickup can give. Power-ups act on you or the ghost; ammo is fired forward. */
public enum Item {
    WARP("Warp", false), SHIELD("Shield", false), GRIP("Grip tires", false), SLOW_GHOST("Slow the ghost", false),
    SLICK("Slick shot", true), ICE("Ice shot", true), GLUE("Glue shot", true), METEOR("Meteor rock", true), ROCKET("Rocket", true);

    public final String label; public final boolean ammo;
    Item(String label, boolean ammo) { this.label = label; this.ammo = ammo; }

    /** Shots that slide and stay (rockets do not stay). */
    public boolean staysOnTrack() { return this == SLICK || this == ICE || this == GLUE || this == METEOR; }
}
