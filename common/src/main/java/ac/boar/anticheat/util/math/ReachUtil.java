package ac.boar.anticheat.util.math;

import ac.boar.anticheat.compensated.cache.entity.EntityCache;
import ac.boar.anticheat.compensated.cache.entity.state.CachedEntityState;
import ac.boar.anticheat.data.block.BoarBlockState;
import ac.boar.anticheat.player.BoarPlayer;
import ac.boar.anticheat.util.MathUtil;
import ac.boar.anticheat.util.Pair;
import ac.boar.mappings.block.Blocks;
import org.cloudburstmc.math.GenericMath;
import org.cloudburstmc.math.vector.Vector3i;
import org.jetbrains.annotations.Nullable;

public class ReachUtil {
    private static final int STEPS = 10;
    private static final float STEPS_INC = 1f / STEPS;

    private static final float REACH_RAY_LENGTH = 7F;
    private static final float BOX_EXPANSION = 0.1F;

    private static final int MAX_OBSTRUCTION_STEPS = 32;

    public record Result(float distance, @Nullable Vector3i obstruction) {
        public static final Result MISS = new Result(Float.MAX_VALUE, null);
    }

    public static Result calculateReach(
            final BoarPlayer player,
            final Pair<Vec3, Vec3> attackPositions,
            final EntityCache entity,
            final Pair<Vec3, Vec3> prevTickEntityPositions,
            final float tolerance
    ) {
        final float toleranceSq = tolerance * tolerance;
        final Box[] boxes = targetBoxes(entity, prevTickEntityPositions);
        float distanceSq = Float.MAX_VALUE;
        float obstructedSq = Float.MAX_VALUE;
        Vector3i obstruction = null;

        // don't add by STEPS_INC because otherwise you get fucked up the ass and never run partialTicks=1 which causes FPs on certain hits
        for (int step = 0; step <= STEPS; step++) {
            final Vec3 reachStart = getEyePosition(player, attackPositions, step * STEPS_INC);
            for (final Box box : boxes) {
                final Vec3 hit = calculateHitResult(player, box, reachStart);
                if (hit == null) {
                    continue;
                }

                final float hitDistanceSq = hit.squaredDistanceTo(reachStart);
                if (hitDistanceSq <= toleranceSq) {
                    // the eye is inside the target box, so no blocks should be in between
                    final Vector3i blocker = hitDistanceSq > 0 ? findObstruction(player, reachStart, hit) : null;
                    if (blocker == null) {
                        return new Result((float) Math.sqrt(hitDistanceSq), null);
                    }
                    if (hitDistanceSq < obstructedSq) {
                        obstructedSq = hitDistanceSq;
                        obstruction = blocker;
                    }
                }
                distanceSq = Math.min(distanceSq, hitDistanceSq);
            }
        }

        if (obstruction != null) {
            return new Result((float) Math.sqrt(obstructedSq), obstruction);
        }
        return distanceSq == Float.MAX_VALUE ? Result.MISS : new Result((float) Math.sqrt(distanceSq), null);
    }

    private static Box[] targetBoxes(final EntityCache entity, final Pair<Vec3, Vec3> prevTickEntityPositions) {
        final CachedEntityState entityState = entity.getCurrent();
        return new Box[] {
                entityState.calculateBoundingBox(prevTickEntityPositions.b()).expand(BOX_EXPANSION),
                entityState.getBoundingBox().expand(BOX_EXPANSION)
        };
    }

    @Nullable
    private static Vec3 calculateHitResult(final BoarPlayer player, final Box box, final Vec3 eye) {
        final float x = MathUtil.clamp(eye.x, box.minX, box.maxX) - eye.x;
        final float y = MathUtil.clamp(eye.y, box.minY, box.maxY) - eye.y;
        final float z = MathUtil.clamp(eye.z, box.minZ, box.maxZ) - eye.z;
        final float closestSq = x * x + y * y + z * z;
        if (closestSq == 0) {
            return eye;
        }

        final float fromPitch = player.prevInteractRotation.getX(), toPitch = player.interactRotation.getX();
        final float fromYaw = player.prevInteractRotation.getY(), toYaw = fromYaw + MathUtil.wrapDegrees(player.interactRotation.getY() - fromYaw);
        final float middleYaw = (fromYaw + toYaw) / 2;

        final float closestPitch = (float) -Math.toDegrees(Math.asin(y / Math.sqrt(closestSq)));
        final float closestYaw = middleYaw + MathUtil.wrapDegrees((float) -Math.toDegrees(Math.atan2(x, z)) - middleYaw);
        final float pitch = MathUtil.clamp(closestPitch, Math.min(fromPitch, toPitch), Math.max(fromPitch, toPitch));
        final float yaw = MathUtil.clamp(closestYaw, Math.min(fromYaw, toYaw), Math.max(fromYaw, toYaw));

        if (pitch == closestPitch && yaw == closestYaw) {
            return eye.add(x, y, z);
        }
        return box.clip(eye, eye.add(MathUtil.getRotationVector(pitch, yaw).multiply(REACH_RAY_LENGTH))).orElse(null);
    }

    @Nullable
    private static Vector3i findObstruction(final BoarPlayer player, final Vec3 start, final Vec3 end) {
        final int eyeX = GenericMath.floor(start.x);
        final int eyeY = GenericMath.floor(start.y);
        final int eyeZ = GenericMath.floor(start.z);

        final Vector3i[] found = new Vector3i[1];
        VoxelRayTrace.blocksBetween(start, end, MAX_OBSTRUCTION_STEPS, (x, y, z) -> {
            if (x == eyeX && y == eyeY && z == eyeZ) {
                return true;
            }

            final BoarBlockState state = player.compensatedWorld.getBlockState(x, y, z, 0);
            if (state.isAir() || state.is(Blocks.BARRIER) || state.is(Blocks.INVISIBLE_BEDROCK)) {
                return true;
            }

            final Vector3i pos = Vector3i.from(x, y, z);
            for (Box box : state.findCollision(player, pos, null, false)) {
                if (box.clip(start, end).isPresent()) {
                    found[0] = pos;
                    return false;
                }
            }
            return true;
        });

        return found[0];
    }

    private static Vec3 getEyePosition(BoarPlayer player, Pair<Vec3, Vec3> pair, float f) {
        float lerpX = MathUtil.lerp(f, pair.a().x, pair.b().x);
        float lerpY = MathUtil.lerp(f, pair.a().y, pair.b().y) + player.dimensions.eyeHeight();
        float lerpZ = MathUtil.lerp(f, pair.a().z, pair.b().z);
        return new Vec3(lerpX, lerpY, lerpZ);
    }
}
