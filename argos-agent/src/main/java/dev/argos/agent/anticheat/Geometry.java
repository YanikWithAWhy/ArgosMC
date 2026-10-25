package dev.argos.agent.anticheat;

/** The vector maths behind the combat and building checks, in Minecraft's coordinates and angles. */
final class Geometry {

    /**
     * Eye heights above the feet the player may have used: standing, sneaking, and swimming, gliding or crawling.
     * Checks take the most favourable one, so a pose the server got late never causes a flag.
     */
    static final double[] EYE_HEIGHTS = {1.62, 1.27, 0.4};
    static final double LOWEST_EYE = 0.4;
    static final double HIGHEST_EYE = 1.62;

    private Geometry() {
    }

    /** The unit vector the player looks along, as {@code {x, y, z}}. */
    static double[] direction(float yaw, float pitch) {
        double yawRadians = Math.toRadians(yaw);
        double pitchRadians = Math.toRadians(pitch);
        double horizontal = Math.cos(pitchRadians);
        return new double[] {-Math.sin(yawRadians) * horizontal, -Math.sin(pitchRadians),
                Math.cos(yawRadians) * horizontal};
    }

    /**
     * The shortest distance between the box and any eye position of a player standing at the feet position: the eye
     * may be anywhere between the lowest and the highest eye height.
     */
    static double distanceFromEyes(double x, double feetY, double z, TargetHistory.Box box) {
        double dx = Math.max(0, Math.max(box.minX() - x, x - box.maxX()));
        double dz = Math.max(0, Math.max(box.minZ() - z, z - box.maxZ()));
        double eyeLow = feetY + LOWEST_EYE;
        double eyeHigh = feetY + HIGHEST_EYE;
        double dy = eyeHigh < box.minY() ? box.minY() - eyeHigh : eyeLow > box.maxY() ? eyeLow - box.maxY() : 0;
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    /**
     * Whether a ray from the origin along the direction hits the box within the distance.
     *
     * @param direction a unit vector
     */
    static boolean rayHits(double ox, double oy, double oz, double[] direction, TargetHistory.Box box,
            double maxDistance) {
        double near = 0;
        double far = maxDistance;
        double[] origin = {ox, oy, oz};
        double[] min = {box.minX(), box.minY(), box.minZ()};
        double[] max = {box.maxX(), box.maxY(), box.maxZ()};
        for (int axis = 0; axis < 3; axis++) {
            if (Math.abs(direction[axis]) < 1e-9) {
                if (origin[axis] < min[axis] || origin[axis] > max[axis]) {
                    return false;
                }
                continue;
            }
            double t1 = (min[axis] - origin[axis]) / direction[axis];
            double t2 = (max[axis] - origin[axis]) / direction[axis];
            near = Math.max(near, Math.min(t1, t2));
            far = Math.min(far, Math.max(t1, t2));
            if (near > far) {
                return false;
            }
        }
        return true;
    }

    /** The angle in degrees between the direction and the line from the origin to the point. */
    static double angleTo(double ox, double oy, double oz, double[] direction, double px, double py, double pz) {
        double vx = px - ox;
        double vy = py - oy;
        double vz = pz - oz;
        double length = Math.sqrt(vx * vx + vy * vy + vz * vz);
        if (length < 1e-6) {
            return 0;
        }
        double cos = (vx * direction[0] + vy * direction[1] + vz * direction[2]) / length;
        return Math.toDegrees(Math.acos(Math.clamp(cos, -1, 1)));
    }
}
