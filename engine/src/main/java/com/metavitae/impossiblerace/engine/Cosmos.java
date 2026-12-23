package com.metavitae.impossiblerace.engine;

/**
 * The Six Suns and their planets: plain data, kept apart from the race code so later games can reuse it.
 * Each Sun has one signature force felt on all its planets; each planet adds its own twist and look.
 * Suns go from the kindest (gold) to the harshest (dark green). Their pictures are real NOAA GOES-19 SUVI images
 * (one wavelength each), bundled in the app as assets/suns/sun_<wavelength>.jpg.
 * Names are working names.
 */
public final class Cosmos {
    private Cosmos() {}

    /** What a planet's (or a Sun's) ground does to the race. Every twist has a visible sign on the track. */
    public enum Twist {
        NONE("Clear track", "Nothing in the way: learn the lines."),
        PULL("Pull", "Arrows on the floor: the ship slides one lane their way. Steer back."),
        ICE("Ice", "Frosted floor: corners hold less, braking is slow."),
        GLUE("Glue pools", "Green pools on one lane slow you down. Change lane."),
        GUST("Gusts", "Streaks across the track: a gust pushes you a lane when it blows."),
        HEAT("Heat bursts", "A lane glows orange, then flares: be in another lane."),
        RINGS("Rings", "The planet's ring lies along the long straight: ride it on step 2 or 3 and it carries you."),
        ECLIPSE("Eclipse", "Announced darkness: the floors go dark, corners hold a little less.");
        public final String label, how;
        Twist(String label, String how) { this.label = label; this.how = how; }
    }

    public static final class Sun {
        public final int index; public final String name; public final int wavelength;
        /** The Sun's own colour (for glow, light and the HUD). */
        public final float[] color;
        public final Twist signature;
        /** 1 = gentle ... 3 = harsh: how strong the signature and the planet twists are. */
        public final int harshness;
        public final Planet[] planets = new Planet[5];
        Sun(int index, String name, int wavelength, float[] color, Twist signature, int harshness) {
            this.index = index; this.name = name; this.wavelength = wavelength; this.color = color; this.signature = signature; this.harshness = harshness;
        }
        private static final String[] FORCE = {"Calm", "Wind", "Engine heat", "Deep cold", "Twin pulls", "Darkness"};
        private static final String[] FORCE_HOW = {
            "Good grip and calm skies: the fair one to learn on.",
            "A wind that turns: behind you it helps, in your face it slows, from the side it pushes you a lane.",
            "Too long at full speed overheats the engine. Ease off to cool it.",
            "Everything slides: brake early, change lanes early.",
            "The twin Suns pull to one side, then to the other. Learn the beat.",
            "The light goes out now and then: follow your ship's lights."};
        /** What this Sun does to the whole race (Climate), in a word and in a sentence. */
        public String force() { return FORCE[index]; }
        public String forceHow() { return FORCE_HOW[index]; }
        public String texture() { return String.format(java.util.Locale.US, "suns/sun_%03d.jpg", wavelength); }
    }

    public static final class Planet {
        public final Sun sun; public final int index; public final String name; public final Twist twist;
        /** The fixed track of this planet (the same number always makes the same track). */
        public final long seed;
        /** Surface colour, band colour, and whether it has rings. */
        public final float[] color, band; public final boolean rings;
        Planet(Sun sun, int index, String name, Twist twist, long seed, float[] color, float[] band, boolean rings) {
            this.sun = sun; this.index = index; this.name = name; this.twist = twist; this.seed = seed; this.color = color; this.band = band; this.rings = rings;
        }
        /** How strong the ground pulls (1 = normal). Light worlds make long, floating leaps (founder, Nov 12). CC's choice per twist. */
        public float gravity() {
            switch (twist) { case RINGS: return 0.55f; case ICE: return 0.75f; case ECLIPSE: return 0.85f; case GUST: return 0.9f;
                case GLUE: return 1.1f; case HEAT: return 1.2f; default: return 1f; }
        }
        /** "Auren · 3 Escarcha" */
        public String title() { return sun.name + " · " + (index + 1) + " " + name; }
        /** GP order 0..29. */
        public int number() { return sun.index * 5 + index; }
    }

    private static float[] c(float r, float g, float b) { return new float[]{r, g, b}; }

    public static final Sun[] SUNS = {
        new Sun(0, "Auren", 171, c(1.00f, 0.78f, 0.25f), Twist.PULL, 1),
        new Sun(1, "Cobre", 195, c(0.95f, 0.62f, 0.32f), Twist.GUST, 1),
        new Sun(2, "Brasa", 304, c(1.00f, 0.42f, 0.12f), Twist.HEAT, 2),
        new Sun(3, "Cian", 131, c(0.25f, 0.95f, 0.95f), Twist.ICE, 2),
        new Sun(4, "Albor", 284, c(0.60f, 0.80f, 1.00f), Twist.PULL, 3),
        new Sun(5, "Umbra", 94, c(0.30f, 0.80f, 0.55f), Twist.ECLIPSE, 3),
    };

    static {
        Twist N = Twist.NONE, P = Twist.PULL, I = Twist.ICE, G = Twist.GLUE, W = Twist.GUST, H = Twist.HEAT, R = Twist.RINGS, E = Twist.ECLIPSE;
        // per Sun: 5 planets {name, twist, rings?} with colours; seeds are fixed (1001.. in GP order)
        Object[][][] p = {
            {{"Lumen", N, false}, {"Miel", G, false}, {"Escarcha", I, false}, {"Roca", W, false}, {"Anillo", R, true}},
            {{"Polvo", W, false}, {"Charco", G, false}, {"Vidrio", I, false}, {"Imán", P, false}, {"Aro", R, true}},
            {{"Ceniza", H, false}, {"Lava", G, false}, {"Viento", W, false}, {"Horno", H, true}, {"Corona", R, true}},
            {{"Hielo", I, false}, {"Bruma", W, false}, {"Cristal", I, true}, {"Ancla", P, false}, {"Halo", R, true}},
            {{"Abismo", P, false}, {"Llama", H, false}, {"Nieve", I, false}, {"Aceite", G, false}, {"Órbita", R, true}},
            {{"Sombra", E, false}, {"Noche", I, false}, {"Tormenta", W, false}, {"Fragua", H, true}, {"Final", E, true}},
        };
        float[][][] col = {
            {c(0.55f, 0.75f, 0.95f), c(0.85f, 0.65f, 0.25f), c(0.85f, 0.95f, 1.0f), c(0.55f, 0.45f, 0.40f), c(0.80f, 0.70f, 0.50f)},
            {c(0.70f, 0.55f, 0.40f), c(0.45f, 0.60f, 0.40f), c(0.70f, 0.90f, 0.95f), c(0.55f, 0.50f, 0.65f), c(0.85f, 0.75f, 0.60f)},
            {c(0.45f, 0.42f, 0.42f), c(0.70f, 0.25f, 0.12f), c(0.80f, 0.70f, 0.55f), c(0.75f, 0.40f, 0.20f), c(0.95f, 0.70f, 0.40f)},
            {c(0.80f, 0.95f, 1.00f), c(0.60f, 0.70f, 0.80f), c(0.60f, 0.90f, 0.95f), c(0.40f, 0.50f, 0.70f), c(0.70f, 0.85f, 0.90f)},
            {c(0.30f, 0.30f, 0.55f), c(0.90f, 0.45f, 0.30f), c(0.92f, 0.95f, 1.00f), c(0.35f, 0.40f, 0.30f), c(0.65f, 0.70f, 0.90f)},
            {c(0.25f, 0.30f, 0.28f), c(0.30f, 0.35f, 0.50f), c(0.45f, 0.50f, 0.60f), c(0.60f, 0.30f, 0.20f), c(0.55f, 0.60f, 0.55f)},
        };
        for (int s = 0; s < 6; s++) for (int i = 0; i < 5; i++) {
            Object[] q = p[s][i]; float[] cc = col[s][i];
            float[] band = c(cc[0] * 0.6f + SUNS[s].color[0] * 0.15f, cc[1] * 0.6f + SUNS[s].color[1] * 0.15f, cc[2] * 0.6f + SUNS[s].color[2] * 0.15f);
            SUNS[s].planets[i] = new Planet(SUNS[s], i, (String) q[0], (Twist) q[1], 1001 + s * 5 + i, cc, band, (Boolean) q[2]);
        }
    }

    public static Planet planet(int number) { int n = Math.max(0, Math.min(29, number)); return SUNS[n / 5].planets[n % 5]; }
}
