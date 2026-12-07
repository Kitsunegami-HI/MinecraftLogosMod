package dev.logos.client;

/**
 * The frost vein's two looks (see VEIN_VFX.md): passing over the ground, and what the ground keeps when it lingers.
 * Passing is an icy slash that leaves the ground rimed for a moment ({@link FrostSlashVeinVisual}); lingering thrusts
 * up spikes of ice ({@link FrostLingeringVeinVisual}).
 */
final class FrostVeins {
    private FrostVeins() {}

    /** The look of a head of a frost vein: of one that leaves what it crawled over behind if it {@code lingers}. */
    static VeinVisual create(boolean lingers) {
        return lingers ? new FrostLingeringVeinVisual() : new FrostSlashVeinVisual();
    }
}
