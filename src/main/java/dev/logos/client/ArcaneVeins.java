package dev.logos.client;

/**
 * The arcane vein's two looks (see VEIN_VFX.md): passing over the ground, a spell written along it behind a turning
 * seal ({@link ArcaneRuneVeinVisual}); lingering, clear crystals on enchanted ground ({@link ArcaneLingeringVeinVisual}).
 */
final class ArcaneVeins {
    private ArcaneVeins() {}

    /** The look of a head of an arcane vein: of one that leaves what it crawled over behind if it {@code lingers}. */
    static VeinVisual create(boolean lingers) {
        return lingers ? new ArcaneLingeringVeinVisual() : new ArcaneRuneVeinVisual();
    }
}
