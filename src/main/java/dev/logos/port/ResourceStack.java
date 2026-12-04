package dev.logos.port;

/** Stands in for 26.1's {@code net.neoforged.neoforge.transfer.resource.ResourceStack}: an amount of one {@link Resource}. */
public record ResourceStack<T extends Resource>(T resource, int amount) {
    public boolean isEmpty() {
        return resource.isEmpty() || amount <= 0;
    }

    @Override
    public String toString() {
        return amount + "x " + resource;
    }
}
