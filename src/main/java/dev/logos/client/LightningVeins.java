package dev.logos.client;

/**
 * The lightning vein's two looks (see VEIN_VFX.md): passing over the ground, an electric slash riding the head with a
 * bolt chaining behind it and a scorched streak left on the ground ({@link LightningSurgeVeinVisual}); and when it
 * lingers, the ground left charged, a crackling strip with arcs leaping over it and tall bolts snapping up out of it
 * ({@link LightningLingeringVeinVisual}).
 */
final class LightningVeins {
    private LightningVeins() {}

    /** The look of a head of a lightning vein: of one that leaves what it crawled over behind if it {@code lingers}. */
    static VeinVisual create(boolean lingers) {
        return lingers ? new LightningLingeringVeinVisual() : new LightningSurgeVeinVisual();
    }
}
