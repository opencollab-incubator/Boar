package ac.boar.geyser;

import ac.boar.anticheat.Boar;
import ac.boar.anticheat.data.vanilla.AttributeInstance;
import ac.boar.anticheat.player.data.PlayerData;
import org.cloudburstmc.protocol.bedrock.data.AttributeData;
import org.cloudburstmc.protocol.bedrock.packet.UpdateAttributesPacket;
import org.geysermc.geyser.entity.attribute.GeyserAttributeType;
import org.geysermc.geyser.registry.Registries;
import org.geysermc.geyser.session.GeyserSession;
import org.geysermc.geyser.translator.protocol.java.entity.JavaUpdateAttributesTranslator;
import org.geysermc.geyser.util.AttributeUtils;
import org.geysermc.mcprotocollib.protocol.data.game.entity.attribute.Attribute;
import org.geysermc.mcprotocollib.protocol.data.game.entity.attribute.AttributeModifier;
import org.geysermc.mcprotocollib.protocol.data.game.entity.attribute.AttributeType;
import org.geysermc.mcprotocollib.protocol.data.game.entity.attribute.ModifierOperation;
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.entity.ClientboundUpdateAttributesPacket;

import java.util.ArrayList;
import java.util.List;

final class GeyserMovementAttributes extends JavaUpdateAttributesTranslator {
    private JavaUpdateAttributesTranslator originalTranslator;

    void register() {
        final var current = Registries.JAVA_PACKET_TRANSLATORS.get(ClientboundUpdateAttributesPacket.class);
        if ((current == null) || (current.getClass() != JavaUpdateAttributesTranslator.class)) {
            return;
        }

        this.originalTranslator = (JavaUpdateAttributesTranslator) current;
        Registries.JAVA_PACKET_TRANSLATORS.register(ClientboundUpdateAttributesPacket.class, this);
    }

    void unregister() {
        if (Registries.JAVA_PACKET_TRANSLATORS.get(ClientboundUpdateAttributesPacket.class) == this) {
            Registries.JAVA_PACKET_TRANSLATORS.register(ClientboundUpdateAttributesPacket.class, this.originalTranslator);
        }
    }

    @Override
    public void translate(GeyserSession session, ClientboundUpdateAttributesPacket packet) {
        final var player = session.getPlayerEntity();
        if ((packet.getEntityId() != player.javaId())
                || !player.isValid()
                || !Boar.getInstance().getPlayerManager().containsKey(session)) {
            super.translate(session, packet);
            return;
        }

        final var attributes = packet.getAttributes();
        final var movementAttributes = attributes.stream()
                .filter(attribute -> attribute.getType() == AttributeType.Builtin.MOVEMENT_SPEED)
                .toList();
        final AttributeData translatedMovement = (movementAttributes.size() == 1)
                ? translateMovement(movementAttributes.getFirst())
                : null;

        if (translatedMovement == null) {
            super.translate(session, packet);
            return;
        }

        if (attributes.size() > 1) {
            // Geyser maps both speeds to `minecraft:movement`, so it must apply them in packet order.
            final boolean hasFlyingSpeed = attributes.stream()
                    .anyMatch(attribute -> attribute.getType() == AttributeType.Builtin.FLYING_SPEED);
            if (hasFlyingSpeed) {
                super.translate(session, packet);
                return;
            }

            final var remainingAttributes = new ArrayList<>(attributes);
            remainingAttributes.remove(movementAttributes.getFirst());
            super.translate(session, packet.withAttributes(remainingAttributes));
        }

        player.getAttributes().put(GeyserAttributeType.MOVEMENT_SPEED, translatedMovement);

        final var update = new UpdateAttributesPacket();
        update.setRuntimeEntityId(player.geyserId());
        update.setAttributes(List.of(translatedMovement));
        session.sendUpstreamPacket(update);
    }

    static AttributeData translateMovement(Attribute movement) {
        final float currentSpeed = calculateMovementSpeed(movement);
        final AttributeData geyserAttribute = GeyserAttributeType.MOVEMENT_SPEED.getAttribute(currentSpeed);

        // MCJE: `LivingEntity#setSprinting` toggles the 1.3x `minecraft:sprinting` total multiplier.
        AttributeModifier sprintModifier = null;
        for (final var modifier : movement.getModifiers()) {
            if (!modifier.getId().asString().equals("minecraft:sprinting")) {
                continue;
            }

            if ((sprintModifier != null)
                    || (modifier.getOperation() != ModifierOperation.ADD_MULTIPLIED_TOTAL)
                    || ((float) modifier.getAmount() != PlayerData.SPRINTING_SPEED_BOOST.getAmount())) {
                return null;
            }

            sprintModifier = modifier;
        }

        float walkingSpeed = currentSpeed;
        if (sprintModifier != null) {
            // MCBE: `SprintTriggerSystem::setSprinting` removes only `SharedModifiers::SPRINTING_BOOST`, so fold the other modifiers into walking speed.
            final var walkingModifiers = new ArrayList<>(movement.getModifiers());
            walkingModifiers.remove(sprintModifier);

            final var walkingAttribute = new Attribute(movement.getType(), movement.getValue(), walkingModifiers);
            walkingSpeed = calculateMovementSpeed(walkingAttribute);
        } else if (walkingSpeed == geyserAttribute.getDefaultValue()) {
            return null;
        }

        return new AttributeData(
                geyserAttribute.getName(),
                geyserAttribute.getMinimum(), geyserAttribute.getMaximum(), currentSpeed,
                geyserAttribute.getDefaultMinimum(), geyserAttribute.getDefaultMaximum(), walkingSpeed,
                (sprintModifier == null) ? List.of() : List.of(PlayerData.SPRINTING_SPEED_BOOST)
        );
    }

    private static float calculateMovementSpeed(Attribute movement) {
        final var type = GeyserAttributeType.MOVEMENT_SPEED;
        final float value = (float) AttributeUtils.calculateValue(movement);
        return AttributeInstance.clampValue(value, type.getMinimum(), type.getMaximum());
    }
}
