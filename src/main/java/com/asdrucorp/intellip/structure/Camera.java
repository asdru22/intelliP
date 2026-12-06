package com.asdrucorp.intellip.structure;

/**
 * An orthographic camera orbiting a point: {@code yaw} turns around the vertical axis, {@code pitch} looks down from
 * above (positive), {@code scale} is pixels per block, {@code panX}/{@code panY} move the picture on screen. Screen
 * {@code y} grows downwards; depth grows towards the viewer.
 */
public record Camera(double yaw, double pitch, double scale, double centerX, double centerY, double centerZ,
                     double panX, double panY) {

    /** The usual view of a structure: from the south-east corner, 30° above. */
    public static Camera looking(StructureTemplate.Size size, int width, int height) {
        return new Camera(Math.toRadians(-35), Math.toRadians(30), fitScale(size, width, height),
                size.x() / 2.0, size.y() / 2.0, size.z() / 2.0, 0, 0);
    }

    /** Pixels per block that fit the whole structure into {@code width} × {@code height} from any angle. */
    public static double fitScale(StructureTemplate.Size size, int width, int height) {
        double diagonal = Math.sqrt((double) size.x() * size.x() + (double) size.y() * size.y()
                + (double) size.z() * size.z());
        return Math.max(0.01, Math.min(width, height) * 0.9 / Math.max(1, diagonal));
    }

    public Camera withAngles(double newYaw, double newPitch) {
        return new Camera(newYaw, Math.clamp(newPitch, -Math.PI / 2, Math.PI / 2), scale, centerX, centerY, centerZ,
                panX, panY);
    }

    public Camera withScale(double newScale) {
        return new Camera(yaw, pitch, newScale, centerX, centerY, centerZ, panX, panY);
    }

    public Camera withPan(double newPanX, double newPanY) {
        return new Camera(yaw, pitch, scale, centerX, centerY, centerZ, newPanX, newPanY);
    }

    /** A projection into a {@code width} × {@code height} picture. */
    public Projection projection(int width, int height) {
        return new Projection(this, width, height);
    }

    /** World to screen for one picture size. */
    public static final class Projection {
        private final double cosYaw, sinYaw, cosPitch, sinPitch, scale, cx, cy, cz, ox, oy;

        Projection(Camera camera, int width, int height) {
            cosYaw = Math.cos(camera.yaw);
            sinYaw = Math.sin(camera.yaw);
            cosPitch = Math.cos(camera.pitch);
            sinPitch = Math.sin(camera.pitch);
            scale = camera.scale;
            cx = camera.centerX;
            cy = camera.centerY;
            cz = camera.centerZ;
            ox = width / 2.0 + camera.panX;
            oy = height / 2.0 + camera.panY;
        }

        /** Writes screen x, screen y and depth (larger is nearer) of the point into {@code out} at {@code offset}. */
        public void project(double x, double y, double z, float[] out, int offset) {
            double dx = x - cx, dy = y - cy, dz = z - cz;
            double x1 = dx * cosYaw + dz * sinYaw;
            double z1 = -dx * sinYaw + dz * cosYaw;
            double y2 = dy * cosPitch - z1 * sinPitch;
            double z2 = dy * sinPitch + z1 * cosPitch;
            out[offset] = (float) (ox + x1 * scale);
            out[offset + 1] = (float) (oy - y2 * scale);
            out[offset + 2] = (float) z2;
        }
    }
}
