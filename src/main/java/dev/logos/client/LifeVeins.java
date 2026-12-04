package dev.logos.client;

/**
 * The life vein's two looks (see VEIN_VFX.md): passing over the ground, and what the ground keeps when it lingers.
 * Passing is a wave of growth that leaves the ground blooming for a moment ({@link LifeBloomVeinVisual}); lingering
 * grows thorny vines ({@link LifeLingeringVeinVisual}).
 */
final class LifeVeins {
    private LifeVeins() {}

    /** The look of a head of a life vein: of one that leaves what it crawled over behind if it {@code lingers}. */
    static VeinVisual create(boolean lingers) {
        return lingers ? new LifeLingeringVeinVisual() : new LifeBloomVeinVisual();
    }
}
