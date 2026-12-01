package ac.boar.anticheat.compensated.cache.entity;

import ac.boar.anticheat.player.data.VehicleType;

import java.util.Locale;

// The client's height offset for the vanilla actor class it builds (Boat, Minecart, FallingBlockActor, PrimedTnt, ItemActor).
public final class ClientActorOffset {

    private ClientActorOffset() {
    }

    public static float of(final String runtimeIdentifier, final float height) {
        if (VehicleType.isBoat(runtimeIdentifier)) {
            return VehicleType.BOAT_OFFSET;
        }
        if (VehicleType.isMinecart(runtimeIdentifier)) {
            return height * 0.5F;
        }

        return switch (runtimeIdentifier.toLowerCase(Locale.ROOT)) {
            // Both set their size to 0.98 first.
            case "minecraft:falling_block", "minecraft:tnt" -> 0.98F * 0.5F;
            // It sets its size to 0.25 first.
            case "minecraft:item" -> 0.25F * 0.5F;
            default -> 0;
        };
    }
}
