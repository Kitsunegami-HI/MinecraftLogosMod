package dev.logos.client;

/**
 * The fire vein's two looks (see VEIN_VFX.md): passing over the ground, a flaming blade slashing along it that leaves
 * the ground seared ({@link FireSlashVeinVisual}); and what the ground keeps when it lingers, crystals of fire thrust
 * up out of it ({@link FireLingeringVeinVisual}).
 */
final class FireVeins {
    private FireVeins() {}

    /** The look of a head of a fire vein: of one that leaves what it crawled over behind if it {@code lingers}. */
    static VeinVisual create(boolean lingers) {
        return lingers ? new FireLingeringVeinVisual() : new FireSlashVeinVisual();
    }
}
