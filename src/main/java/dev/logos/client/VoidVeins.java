package dev.logos.client;

/**
 * The void vein's two looks (see VEIN_VFX.md): passing over the ground, an eye of the void tearing a rift that seals
 * behind it ({@link VoidRiftVeinVisual}); lingering, a fissure onto the void that stays open and seals oldest first
 * ({@link VoidLingeringVeinVisual}).
 */
final class VoidVeins {
    private VoidVeins() {}

    /** The look of a head of a void vein: of one that leaves what it crawled over behind if it {@code lingers}. */
    static VeinVisual create(boolean lingers) {
        return lingers ? new VoidLingeringVeinVisual() : new VoidRiftVeinVisual();
    }
}
