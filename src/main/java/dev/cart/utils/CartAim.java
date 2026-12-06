package dev.cart.utils;

import net.minecraft.world.phys.Vec3;

/**
 * Arrow ballistics and look angles.
 *
 * <p>Minecraft arrows tick as {@code pos += velocity; velocity *= 0.99; velocity.y -= 0.05}, so a shot
 * crosses a cart-sized target between two ticks at full speed. The solver therefore measures the closest
 * approach along each tick's movement segment instead of only sampling arrow positions, and picks the
 * trajectory that reaches the target soonest - the flat shot, because the cart is placed before the arrow
 * arrives.
 */
public final class CartAim {
    /** Full charge bow: 3.0 blocks per tick. */
    public static final double BOW_SPEED = 3.0;
    /** Charged crossbow: 3.15 blocks per tick. */
    public static final double CROSSBOW_SPEED = 3.15;

    /** The cart hitbox is about 0.7 blocks tall and 0.98 wide, so half a block of miss still connects. */
    private static final double HIT_RADIUS_SQ = 0.25;
    private static final double DRAG = 0.99;
    private static final double GRAVITY = 0.05;
    private static final int MAX_TICKS = 300;

    private CartAim() {
    }

    /** Absolute yaw (degrees) that points from {@code from} to {@code to}. */
    public static double yawTo(Vec3 from, Vec3 to) {
        return Math.toDegrees(Math.atan2(-(to.x - from.x), to.z - from.z));
    }

    /** Pitch (degrees, positive is down) that lands an arrow on {@code target} soonest. */
    public static double pitchTo(Vec3 from, Vec3 to, double speed) {
        Solution best = null;

        for (double pitch = -85.0; pitch <= 85.0; pitch += 0.25) {
            Solution solution = simulate(from, to, speed, pitch);
            if (solution.missSq > HIT_RADIUS_SQ) continue;

            // Soonest hit wins; ties go to the tighter trajectory.
            if (best == null
                || solution.ticks < best.ticks
                || (solution.ticks == best.ticks && solution.missSq < best.missSq)) {
                best = solution;
            }
        }

        if (best == null) return flatPitch(from, to);
        return refine(from, to, speed, best);
    }

    /** Straight line pitch, used when no ballistic solution exists (for example when the target is obscured). */
    public static double flatPitch(Vec3 from, Vec3 to) {
        double dx = to.x - from.x;
        double dy = to.y - from.y;
        double dz = to.z - from.z;

        return Math.toDegrees(-Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
    }

    private static double refine(Vec3 from, Vec3 to, double speed, Solution around) {
        Solution best = around;

        for (double pitch = around.pitch - 0.3; pitch <= around.pitch + 0.3; pitch += 0.01) {
            Solution solution = simulate(from, to, speed, pitch);
            if (solution.missSq < best.missSq) best = solution;
        }

        return best.pitch;
    }

    private static Solution simulate(Vec3 from, Vec3 to, double speed, double pitchDeg) {
        double yaw = Math.toRadians(yawTo(from, to));
        double pitch = Math.toRadians(pitchDeg);

        double vx = -Math.sin(yaw) * Math.cos(pitch) * speed;
        double vz = Math.cos(yaw) * Math.cos(pitch) * speed;
        double vy = -Math.sin(pitch) * speed;

        double x = from.x;
        double y = from.y;
        double z = from.z;

        double bestMiss = Double.MAX_VALUE;
        int bestTicks = 0;

        for (int tick = 1; tick <= MAX_TICKS; tick++) {
            double px = x;
            double py = y;
            double pz = z;

            x += vx;
            y += vy;
            z += vz;

            vx *= DRAG;
            vy *= DRAG;
            vz *= DRAG;
            vy -= GRAVITY;

            double missSq = segmentDistanceSq(px, py, pz, x, y, z, to);

            if (missSq < bestMiss) {
                bestMiss = missSq;
                bestTicks = tick;
            }

            // Anything this far below the target can no longer come back up.
            if (y < to.y - 16 && vy < 0) break;
        }

        return new Solution(pitchDeg, bestMiss, bestTicks);
    }

    private static double segmentDistanceSq(double ax, double ay, double az, double bx, double by, double bz, Vec3 point) {
        double abx = bx - ax;
        double aby = by - ay;
        double abz = bz - az;

        double apx = point.x - ax;
        double apy = point.y - ay;
        double apz = point.z - az;

        double abLenSq = abx * abx + aby * aby + abz * abz;
        if (abLenSq < 1.0E-9) return apx * apx + apy * apy + apz * apz;

        double t = (apx * abx + apy * aby + apz * abz) / abLenSq;
        t = Math.max(0.0, Math.min(1.0, t));

        double dx = apx - abx * t;
        double dy = apy - aby * t;
        double dz = apz - abz * t;

        return dx * dx + dy * dy + dz * dz;
    }

    private record Solution(double pitch, double missSq, int ticks) {
    }
}
