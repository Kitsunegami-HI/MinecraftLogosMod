package dev.logos.runtime;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

/**
 * Mana another mod lends a charge when the player's own pool runs short, such as a charm drawing on another magic
 * mod's mana. Whatever charges from the pool asks it: a wand's charge (a chant charm's repeats and 言出法随 included)
 * and a staff's fill. The pool always pays first, and only what it lacks is drawn, from the reserves in the order
 * they were added. What a reserve gives is Logos mana from then on: a charge broken off sets it free with the rest.
 * <p>Add-ons hand theirs over with {@link Charging#addReserve}, once, at mod construction.
 */
public interface ManaReserve {
    /** How much Logos mana it could give {@code player} charging {@code caster} (the wand or staff in use) right now. */
    double available(ServerPlayer player, ItemStack caster);

    /** Takes up to {@code amount} Logos mana from it for {@code player} charging {@code caster}; returns what it gave. */
    double draw(ServerPlayer player, ItemStack caster, double amount);
}
