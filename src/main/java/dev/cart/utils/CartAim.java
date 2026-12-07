package dev.cart.utils;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * Arrow ballistics and look angles.
 *
 * <p>An arrow ticks as {@code pos += velocity; velocity *= 0.99; velocity.y -= 0.05}, and vanilla adds the
 * shooter's own movement to the shot ({@code Projectile#shootFromRotation}), so a player who is running or
 * falling misses by roughly a block when the solver assumes a standing shot. This solver simulates the real
 * initial velocity, shifts the aim point by that movement so the arrow still meets the cart, and only
 * accepts trajectories whose tick segments actually cross the cart's hitbox - a trajectory that passes
 * half a block over the cart is a miss, not a hit.
 */
public final class CartAim {
    /** Full charge bow: 3.0 blocks per tick. */
    public static final double BOW_SPEED = 3.0;
    /** Charged crossbow: 3.15 blocks per tick. */
    public static final double CROSSBOW_SPEED = 3.15;

    private static final double DRAG = 0.99;
    private static final double GRAVITY = 0.05;

    /** Every spot is within reach, so a shot that needs more ticks than this is never the shot we want. */
    private static final int MAX_TICKS = 4;
    private static final double COARSE_STEP = 0.25;
    private static final double FINE_RANGE = 0.75;
    private static final double FINE_STEP = 0.05;

    /**
     * Pitch offsets around the straight-line pitch that are searched, widening only when the narrower one
     * finds nothing. The ballistic solution is within a few degrees of the straight line for ordinary shots;
     * a fast fall needs a wider window and only an extreme angle needs the whole range.
     */
    private static final double[] SEARCH_WINDOWS = {12.0, 30.0, 85.0};

    private CartAim() {
    }

    /** A look direction that puts the arrow through the cart. */
    public record Aim(double yaw, double pitch) {
    }

    /** A block the arrow flies through, and how far it travels inside it. */
    public record PathCell(BlockPos pos, double contact) {
    }

    /**
     * Solves a shot from the eyes through the middle of a cart that occupies {@code cartBox}.
     *
     * @param motion the shooter's own movement, which the arrow inherits
     */
    public static Aim solve(Vec3 eye, AABB cartBox, double speed, Vec3 motion) {
        Vec3 aimPoint = cartBox.getCenter();

        // The server spawns the arrow where it thinks we are once this tick's movement packet lands.
        Vec3 from = eye.add(motion);

        // Aim where the cart has to be for the inherited movement to cancel out over the flight.
        double flight = Math.max(1.0, Math.ceil(from.distanceTo(aimPoint) / speed));
        double yaw = yawTo(from, aimPoint.subtract(motion.scale(flight)));

        double flat = flatPitch(from, aimPoint);
        Shot best = null;

        for (double window : SEARCH_WINDOWS) {
            best = scan(from, aimPoint, cartBox, speed, motion, yaw, flat, window);
            if (best != null) break;
        }

        if (best == null) return new Aim(yaw, flat);

        return refine(from, aimPoint, cartBox, speed, motion, best);
    }

    /** Coarse scan around the straight-line pitch; the earliest centred hit wins. */
    private static Shot scan(Vec3 from, Vec3 aimPoint, AABB cartBox, double speed, Vec3 motion, double yaw, double flat, double window) {
        Shot best = null;

        for (double offset = -window; offset <= window; offset += COARSE_STEP) {
            double pitch = flat + offset;
            if (pitch < -89.5 || pitch > 89.5) continue;

            Shot shot = test(from, aimPoint, cartBox, speed, motion, yaw, pitch);
            if (shot != null && isBetter(shot, best)) best = shot;
        }

        return best;
    }

    /**
     * Refines the winner in pitch, then in yaw, then in a small square, so the arrow goes through the middle
     * of the cart. Pitch and yaw tune almost independently at these ranges, which is why the old full grid
     * of yaw and pitch offsets is not needed.
     */
    private static Aim refine(Vec3 from, Vec3 aimPoint, AABB cartBox, double speed, Vec3 motion, Shot best) {
        Shot shot = best;

        for (double offset = -FINE_RANGE; offset <= FINE_RANGE; offset += FINE_STEP) {
            Shot candidate = test(from, aimPoint, cartBox, speed, motion, best.yaw(), best.pitch() + offset);
            if (candidate != null && candidate.missSq() < shot.missSq()) shot = candidate;
        }

        double pitch = shot.pitch();

        for (double offset = -FINE_RANGE; offset <= FINE_RANGE; offset += FINE_STEP) {
            Shot candidate = test(from, aimPoint, cartBox, speed, motion, best.yaw() + offset, pitch);
            if (candidate != null && candidate.missSq() < shot.missSq()) shot = candidate;
        }

        Shot anchor = shot;
        Shot centre = shot;

        for (double yawOffset = -0.1; yawOffset <= 0.1; yawOffset += 0.05) {
            for (double pitchOffset = -0.1; pitchOffset <= 0.1; pitchOffset += 0.05) {
                Shot candidate = test(from, aimPoint, cartBox, speed, motion, anchor.yaw() + yawOffset, anchor.pitch() + pitchOffset);
                if (candidate != null && candidate.missSq() < centre.missSq()) centre = candidate;
            }
        }

        return new Aim(centre.yaw(), centre.pitch());
    }

    /**
     * The blocks the arrow crosses before it enters the cart, in flight order. The last entry is the cell it
     * leaves just before the cart, which is where fire has to go so the arrow is burning when it hits.
     *
     * <p>The path is the simulated one, not the straight line from the eyes: over a two or three tick flight
     * the arrow drops below that line by enough to cross a different cell at an angle.
     */
    public static List<PathCell> pathCells(Vec3 eye, AABB cartBox, double speed, Vec3 motion, Aim aim) {
        List<PathCell> cells = new ArrayList<>();
        BlockPos current = null;
        double contact = 0;

        for (Segment segment : segments(eye, cartBox, speed, motion, aim)) {
            double px = segment.from().x;
            double py = segment.from().y;
            double pz = segment.from().z;

            double x = segment.to().x;
            double y = segment.to().y;
            double z = segment.to().z;

            double dx = x - px;
            double dy = y - py;
            double dz = z - pz;
            double length = Math.sqrt(dx * dx + dy * dy + dz * dz);
            int steps = Math.max(1, (int) Math.ceil(length / 0.05));
            double stepLength = length / steps;

            // Stop at the first tick that touches the cart, including a shot that only clips a corner.
            double entry = segmentEntry(px, py, pz, x, y, z, cartBox);

            for (int i = 1; i <= steps; i++) {
                double t = i / (double) steps;
                if (entry >= 0 && t > entry) break;

                double sx = px + dx * t;
                double sy = py + dy * t;
                double sz = pz + dz * t;

                BlockPos cell = BlockPos.containing(sx, sy, sz);

                if (!cell.equals(current)) {
                    if (current != null && contact > 0) cells.add(new PathCell(current, contact));
                    current = cell;
                    contact = 0;
                }

                contact += stepLength;
            }

            if (entry >= 0) {
                if (current != null && contact > 0) cells.add(new PathCell(current, contact));
                return cells;
            }
        }

        if (current != null && contact > 0) cells.add(new PathCell(current, contact));

        return cells;
    }

    /**
     * Where the arrow is at each tick, from its spawn point to the tick it reaches the cart. Anything that
     * has to stay out of the shot's way can clip against the segments between these points.
     */
    public static List<Vec3> flightPath(Vec3 eye, AABB cartBox, double speed, Vec3 motion, Aim aim) {
        List<Segment> segments = segments(eye, cartBox, speed, motion, aim);
        List<Vec3> points = new ArrayList<>(segments.size() + 1);

        points.add(segments.get(0).from());
        for (Segment segment : segments) points.add(segment.to());

        return points;
    }

    /** The simulated tick movements, up to and including the one that enters the cart. */
    private static List<Segment> segments(Vec3 eye, AABB cartBox, double speed, Vec3 motion, Aim aim) {
        double[] velocity = velocity(aim.yaw(), aim.pitch(), speed);

        velocity[0] += motion.x;
        velocity[1] += motion.y;
        velocity[2] += motion.z;

        Vec3 from = eye.add(motion);
        List<Segment> segments = new ArrayList<>();

        for (int tick = 1; tick <= MAX_TICKS + 2; tick++) {
            Vec3 to = from.add(velocity[0], velocity[1], velocity[2]);

            velocity[0] *= DRAG;
            velocity[1] *= DRAG;
            velocity[2] *= DRAG;
            velocity[1] -= GRAVITY;

            segments.add(new Segment(from, to));

            if (segmentEntry(from.x, from.y, from.z, to.x, to.y, to.z, cartBox) >= 0) break;

            from = to;
        }

        return segments;
    }

    private record Segment(Vec3 from, Vec3 to) {
    }

    /** Absolute yaw (degrees) that points from {@code from} to {@code to}. */
    public static double yawTo(Vec3 from, Vec3 to) {
        return Math.toDegrees(Math.atan2(-(to.x - from.x), to.z - from.z));
    }

    /** Straight line pitch, used when no ballistic solution exists (for example when the target is obscured). */
    public static double flatPitch(Vec3 from, Vec3 to) {
        double dx = to.x - from.x;
        double dy = to.y - from.y;
        double dz = to.z - from.z;

        return Math.toDegrees(-Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
    }

    /** Soonest hit wins; ties go to the tighter trajectory. */
    private static boolean isBetter(Shot shot, Shot best) {
        return best == null
            || shot.ticks() < best.ticks()
            || (shot.ticks() == best.ticks() && shot.missSq() < best.missSq());
    }

    private static Shot test(Vec3 from, Vec3 aimPoint, AABB cartBox, double speed, Vec3 motion, double yaw, double pitch) {
        double[] velocity = velocity(yaw, pitch, speed);

        velocity[0] += motion.x;
        velocity[1] += motion.y;
        velocity[2] += motion.z;

        double x = from.x;
        double y = from.y;
        double z = from.z;

        for (int tick = 1; tick <= MAX_TICKS; tick++) {
            double px = x;
            double py = y;
            double pz = z;

            x += velocity[0];
            y += velocity[1];
            z += velocity[2];

            velocity[0] *= DRAG;
            velocity[1] *= DRAG;
            velocity[2] *= DRAG;
            velocity[1] -= GRAVITY;

            if (!segmentHitsBox(px, py, pz, x, y, z, cartBox)) continue;

            return new Shot(yaw, pitch, tick, segmentDistanceSq(px, py, pz, x, y, z, aimPoint));
        }

        return null;
    }

    private static double[] velocity(double yawDeg, double pitchDeg, double speed) {
        double yaw = Math.toRadians(yawDeg);
        double pitch = Math.toRadians(pitchDeg);

        return new double[]{
            -Math.sin(yaw) * Math.cos(pitch) * speed,
            -Math.sin(pitch) * speed,
            Math.cos(yaw) * Math.cos(pitch) * speed
        };
    }

    /** Slab test: does the tick's movement segment cross the cart's box? */
    private static boolean segmentHitsBox(double ax, double ay, double az, double bx, double by, double bz, AABB box) {
        return segmentEntry(ax, ay, az, bx, by, bz, box) >= 0;
    }

    /** Where along the tick's segment the arrow enters the cart's box, or -1 when it misses it. */
    private static double segmentEntry(double ax, double ay, double az, double bx, double by, double bz, AABB box) {
        double[] origin = {ax, ay, az};
        double[] delta = {bx - ax, by - ay, bz - az};
        double[] min = {box.minX, box.minY, box.minZ};
        double[] max = {box.maxX, box.maxY, box.maxZ};

        double tMin = 0.0;
        double tMax = 1.0;

        for (int axis = 0; axis < 3; axis++) {
            if (Math.abs(delta[axis]) < 1.0E-9) {
                if (origin[axis] < min[axis] || origin[axis] > max[axis]) return -1;
                continue;
            }

            double t1 = (min[axis] - origin[axis]) / delta[axis];
            double t2 = (max[axis] - origin[axis]) / delta[axis];

            if (t1 > t2) {
                double swap = t1;
                t1 = t2;
                t2 = swap;
            }

            tMin = Math.max(tMin, t1);
            tMax = Math.min(tMax, t2);

            if (tMin > tMax) return -1;
        }

        return tMin;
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

    private record Shot(double yaw, double pitch, int ticks, double missSq) {
    }
}
