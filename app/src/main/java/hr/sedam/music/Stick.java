package hr.sedam.music;

/**
 * Joystick direction from a drag: 0 inside the dead zone, else 1..8 clockwise from up. A locked direction is kept
 * while the finger stays within about a quarter of a sector of it.
 */
final class Stick {
    Stick() {
    }

    static int pick(float dx, float dy, int locked) {
        if ((dx * dx) + (dy * dy) < (locked == 0 ? 576 : 256)) {
            return 0;
        }
        double angle = (Math.atan2(dx, -dy) * 4.0d) / 3.141592653589793d;
        if (locked > 0) {
            double distance = Math.abs(angle - (locked - 1)) % 8.0d;
            if (Math.min(distance, 8.0d - distance) < 0.64d) {
                return locked;
            }
        }
        return ((((int) Math.round(angle)) + 8) % 8) + 1;
    }
}
