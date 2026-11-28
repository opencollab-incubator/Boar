package ac.boar.anticheat.player.data;

import ac.boar.anticheat.Boar;
import ac.boar.anticheat.collision.DepenetrationState;
import ac.boar.anticheat.compensated.CompensatedInventory;
import ac.boar.anticheat.data.vanilla.Attribute;
import ac.boar.anticheat.data.EntityDimensions;
import ac.boar.anticheat.data.Fluid;
import ac.boar.anticheat.data.block.BoarBlockState;
import ac.boar.anticheat.data.effect.Effect;
import ac.boar.anticheat.data.enchantment.Enchantment;
import ac.boar.anticheat.data.input.PredictionData;
import ac.boar.anticheat.data.vanilla.AttributeInstance;
import ac.boar.anticheat.data.vanilla.StatusEffect;
import ac.boar.anticheat.player.data.tracker.FlagTracker;
import ac.boar.anticheat.prediction.engine.data.Vector;
import ac.boar.anticheat.util.math.Box;
import ac.boar.anticheat.util.math.Vec3;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.Setter;
import org.cloudburstmc.math.vector.Vector2f;
import org.cloudburstmc.math.vector.Vector3f;
import org.cloudburstmc.math.vector.Vector3i;
import org.cloudburstmc.protocol.bedrock.data.Ability;
import org.cloudburstmc.protocol.bedrock.data.AttributeData;
import org.cloudburstmc.protocol.bedrock.data.GameType;
import org.cloudburstmc.protocol.bedrock.data.InputMode;
import org.cloudburstmc.protocol.bedrock.data.InputInteractionModel;
import org.cloudburstmc.protocol.bedrock.data.PlayerAuthInputData;
import org.cloudburstmc.protocol.bedrock.data.attribute.AttributeModifierData;
import org.cloudburstmc.protocol.bedrock.data.attribute.AttributeOperation;
import org.cloudburstmc.protocol.bedrock.data.entity.EntityFlag;
import org.cloudburstmc.protocol.bedrock.data.inventory.ItemData;
import org.cloudburstmc.protocol.bedrock.packet.SetEntityDataPacket;
import org.cloudburstmc.protocol.bedrock.packet.UpdateAttributesPacket;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

@RequiredArgsConstructor
public class PlayerData {

    // apparently this is exactly what the client uses (SharedModifiers::SPRINTING_BOOST) and it also allows for the client
    // to predict it's own stop sprinting as well. more server softwares should implement this!
    public final static AttributeModifierData SPRINTING_SPEED_BOOST = new AttributeModifierData("D208FC00-42AA-4AAD-9276-D5446530DE43",
            "Sprinting speed boost",
            0.3F, AttributeOperation.MULTIPLY_TOTAL, 2, false);

    public final static float JUMP_HEIGHT = 0.42F;
    public final static float STEP_HEIGHT = 0.5625F;
    public final static float GRAVITY = 0.08F;

    // Mappings related
    public final BlockMappingInfo mappingInfo;

    @Getter
    @Setter
    private Set<PlayerAuthInputData> inputData = new HashSet<>();

    // Boar's own tick counter, +1 for every PlayerAuthInput. Use this for all timing, never the client's claimed tick.
    public long tick = -1; // Allow tick id 0.
    // The tick the client claims in PlayerAuthInput. Only use it to stamp packets the client matches to its own frames
    // (corrections, rewind packets). The client can send any value here.
    public long simulationFrame;
    public long sinceAuthInput = System.currentTimeMillis();

    public Integer currentLoadingScreen = null;
    public boolean inLoadingScreen;
    public long loadingScreenStartMs;
    public int sinceLoadingScreen;

    public int pendingDimensionSwitches;
    public boolean insideUnloadedChunk;

    public boolean dead;

    public GameType gameType = GameType.DEFAULT;
    public InputMode inputMode = InputMode.UNDEFINED;
    public InputInteractionModel interactionModel = InputInteractionModel.TOUCH;

    // Position, rotation, other.
    public float yaw, pitch, prevYaw, prevPitch;
    public Vec3 unvalidatedPosition = Vec3.ZERO, prevUnvalidatedPosition = Vec3.ZERO;

    public Vector2f interactRotation = Vector2f.ZERO, prevInteractRotation = Vector2f.ZERO;
    public boolean prevInteractRotUnchanged = false;

    public Vec3 position = Vec3.ZERO, prevPosition = Vec3.ZERO;
    // Keep accepted packet origin Y separately since the feet conversion can lose float precision - yes, I tested that out
    public float nativeOriginY, unvalidatedNativeOriginY;
    public Vector3f rotation = Vector3f.ZERO;

    // Sprinting, sneaking, swimming and other status.
    @Getter
    private final FlagTracker flagTracker = new FlagTracker();

    public float sneakingAttributeModifier;
    public float hunger = 20;
    public long ackDebugUntilTick = Long.MIN_VALUE;

    public boolean clientSprintIntent;
    // Server metadata turned off a sprint the client started itself. The client lets that win for one tick, then turns
    // sprint back on by itself if it still can (SprintTriggerSystem::doIntentTick), without sending START_SPRINTING
    public boolean serverClearedSprint;
    public long serverClearedSprintTick;
    // Tick of the last kept collision retry, for its cooldown.
    public long lastCollisionRetryTick = Long.MIN_VALUE;
    public float sneakingEyeHeightReduction = 0.35F;

    public int glideBoostTicks;
    public int ticksSinceCrawling, ticksSinceCanSlowdown;
    // ViewT<StrictEntityContext, Include<InterpolateMovementNeededComponent>, SwimAmountComponent, ActorDataFlagComponent const>::each<void (*)(StrictEntityContext const&, SwimAmountComponent&, ActorDataFlagComponent const&)>
    // The swimAmount rises toward 1 while swimming or crawling. Otherwise, it falls toward 0
    public float swimAmount;

    public float vanillaOffsetY = 0.0F, previousVanillaOffsetY = 0.0F;
    public float headSampleOffsetY = 0.0F;
    public boolean headInWater;

    public boolean doingInventoryAction;
    public AtomicLong desyncedFlag = new AtomicLong(-1);

    public boolean clientNeedsMovementSpeedAttributeUpdate = false;
    public volatile AttributeData lastMovementAttribute;
    public volatile UpdateAttributesPacket correctionAttributesPacket;
    public volatile EnumMap<EntityFlag, Boolean> lastServerFlags;
    public volatile SetEntityDataPacket correctionMetadataPacket;

    // Effect status related
    @Getter
    private final Map<Effect, StatusEffect> activeEffects = new ConcurrentHashMap<>();

    public boolean hasEffect(final Effect effect) {
        return this.activeEffects.containsKey(effect);
    }
    public StatusEffect getEffect(final Effect effect) {
        return this.activeEffects.get(effect);
    }

    // Movement related, (movement input, player EOT, ...)
    public Vec3 input = Vec3.ZERO;
    public Vec3 unvalidatedTickEnd = Vec3.ZERO, prevUnvalidatedTickEnd = Vec3.ZERO;

    public Vector2f clientMotion = Vector2f.ZERO;
    public boolean prevUsingItemFlag;
    public long lastItemUseStateChangeTick = Long.MIN_VALUE / 4;

    public Vector certainVelocity;

    // Attribute related, abilities
    public final Map<String, AttributeInstance> attributes = new HashMap<>();
    public Map<String, AttributeInstance> cloneAttributes() {
        final Map<String, AttributeInstance> map = new HashMap<>();
        attributes.forEach((k, v) -> map.put(k, v.clone()));
        return map;
    }

    public final Set<Ability> abilities = new HashSet<>();

    // Riptide related
    public boolean dirtyRiptide, dirtySpinStop, thisTickSpinAttack;
    public int autoSpinAttackTicks, sinceTridentUse;
    public ItemData riptideItem = ItemData.AIR;
    public void setDirtyRiptide(int j, ItemData data) {
        if (j < 10 || !CompensatedInventory.getEnchantments(data).containsKey(Enchantment.RIPTIDE)) {
            return;
        }

        this.riptideItem = data;
        this.dirtyRiptide = true;
    }
    public void stopRiptide() {
        this.dirtyRiptide = this.dirtySpinStop = false;
        this.autoSpinAttackTicks = 0;
        this.riptideItem = ItemData.AIR;

        this.getFlagTracker().set(EntityFlag.DAMAGE_NEARBY_MOBS, false);
    }

    // Prediction related
    public EntityDimensions dimensions = EntityDimensions.changing(0.6F, 1.8F).withEyeHeight(1.62F);
    public Box boundingBox = Box.EMPTY;

    public Vec3 velocity = Vec3.ZERO, lastTickFinalVelocity = Vec3.ZERO;

    public PredictionData predictionResult = new PredictionData(Vec3.ZERO, Vec3.ZERO, Vec3.ZERO);
    public Vector bestPossibility = Vector.NONE;
    public Vec3 beforeCollision = Vec3.ZERO, afterCollision = Vec3.ZERO;
    public boolean edgeBackedOffX, edgeBackedOffZ;

    public boolean onGround;

    public Vec3 stuckSpeedMultiplier = Vec3.ZERO;

    public float fallDistance = 0;

    public boolean touchingWater;
    public Fluid selectedFluid = Fluid.EMPTY;
    public boolean horizontalCollision, verticalCollision;
    public final DepenetrationState depenetrationState = new DepenetrationState(new Vec3(.01F, .01F, .01F));

    public final Map<Fluid, Float> fluidHeight = new HashMap<>();
    public float getFluidHeight(Fluid tagKey) {
        return this.fluidHeight.getOrDefault(tagKey, 0F);
    }

    public BoarBlockState inBlockState;
    public boolean scaffoldDescend;

    public VehicleData vehicleData = null;
    public final StaticSeatTracker staticSeatTracker = new StaticSeatTracker();
    public StaticSeatData staticSeat;

    public Vector3i bedPosition = null;

    // Prediction related method
    public final float getPosAcceptanceThreshold() {
        return Boar.getConfig().acceptanceThreshold();
    }

    public final float getPositionUlp() {
        return Math.max(Math.max(Math.ulp(this.position.x), Math.ulp(this.position.z)), Math.max(Math.ulp(this.unvalidatedPosition.x), Math.ulp(this.unvalidatedPosition.z)));
    }

    // An offset below this is accepted: the acceptance threshold plus one float step at the position (getPositionUlp).
    public final float getPosAcceptanceLimit() {
        return this.getPosAcceptanceThreshold() + this.getPositionUlp();
    }

    // For an input where the player cannot move: no velocity, no certain velocity, a zero prediction result and no chosen possibility.
    public final void clearMovementForImmobileInput() {
        this.velocity = Vec3.ZERO.clone();
        this.certainVelocity = null;
        this.predictionResult = new PredictionData(Vec3.ZERO, Vec3.ZERO, Vec3.ZERO);
        this.bestPossibility = Vector.NONE;
    }

    public final void setSprinting(boolean sprinting) {
        this.getFlagTracker().set(EntityFlag.SPRINTING, sprinting);
        final AttributeInstance lv = this.attributes.get(Attribute.MOVEMENT.getIdentifier());
        if (lv == null) {
            // wtf?
            return;
        }

        lv.removeModifier(SPRINTING_SPEED_BOOST.getId());
        if (sprinting) {
            lv.addTemporaryModifier(SPRINTING_SPEED_BOOST);
        }
    }

    public boolean isInLava() {
        return this.tick != 1 && this.fluidHeight.getOrDefault(Fluid.LAVA, 0F) != 0.0;
    }

    public final float getEffectiveGravity(final Vec3 vec3) {
        return vec3.y < 0.0 && this.hasEffect(Effect.SLOW_FALLING) ? Math.min(GRAVITY, 0.01F) : GRAVITY;
    }

    public final float getEffectiveGravity() {
        return this.getEffectiveGravity(this.velocity);
    }

    public float getSpeed() {
        AttributeInstance movementAttr = this.attributes.get(Attribute.MOVEMENT.getIdentifier());
        return this.clientNeedsMovementSpeedAttributeUpdate ?
                movementAttr.getBaseValueWithModifiers() :
                movementAttr.getValue();
    }

    // Others (methods)
    public final void setPos(Vec3 vec3) {
        this.setPos(vec3, true);
    }

    public void setPos(Vec3 vec3, boolean prev) {
        if (prev) {
            this.prevPosition = this.position.clone();
        }

        this.position = vec3;
        if (this.vehicleData != null) {
            return;
        }

        this.setBoundingBox(vec3);

        this.inBlockState = null;
    }

    public void setDimensions(final EntityDimensions dimensions) {
        if (this.dimensions.width() != dimensions.width() || this.dimensions.height() != dimensions.height()) {
            this.depenetrationState.onSizeChanged();
        }
        this.dimensions = dimensions;
    }

    public final void setBoundingBox(Vec3 vec3) {
        this.boundingBox = this.dimensions.getBoxAt(vec3.x, vec3.y, vec3.z);
    }

    public int fromRawBlockId(int id) {
        return this.mappingInfo.toIntermediary().applyAsInt(id);
    }
}
