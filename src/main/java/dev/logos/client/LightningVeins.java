package dev.logos.client;

/**
 * The lightning vein's two looks (see VEIN_VFX.md): passing over the ground, a surge of current racing along it
 * ({@link LightningSurgeVeinVisual}); and when it lingers, the ground left charged, a crack of light with thunder runes
 * and arcs leaping along it ({@link LightningLingeringVeinVisual}).
 */
final class LightningVeins {
    private LightningVeins() {}

    /** The look of a head of a lightning vein: of one that leaves what it crawled over behind if it {@code lingers}. */
    static VeinVisual create(boolean lingers) {
        return lingers ? new LightningLingeringVeinVisual() : new LightningSurgeVeinVisual();
    }
}
