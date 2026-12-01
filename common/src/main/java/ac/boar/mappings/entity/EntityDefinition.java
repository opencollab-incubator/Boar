package ac.boar.mappings.entity;

import ac.boar.anticheat.util.Referenced;

public interface EntityDefinition extends Referenced<EntityDefinition> {

    EntityType type();

    String identifier();

    float width();

    float height();

    float offset();

    // The vanilla actor the client builds for this entity: a custom entity's runtime_identifier from its behavior pack, else the identifier itself.
    default String runtimeIdentifier() {
        return this.identifier();
    }
}
