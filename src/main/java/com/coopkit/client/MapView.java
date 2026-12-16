package com.coopkit.client;

/** Screen/world transform shared by terrain, markers and map input. */
record MapView(int left, int top, int right, int bottom, double x, double z, double scale,
               float degrees, boolean rotating, double cos, double sin) {
    MapView(int left, int top, int right, int bottom, double x, double z, double scale,
            float yaw, boolean rotating) {
        this(left, top, right, bottom, x, z, scale, rotating ? 180 - yaw : 0, rotating,
                rotating ? Math.cos(Math.toRadians(180 - yaw)) : 1,
                rotating ? Math.sin(Math.toRadians(180 - yaw)) : 0);
    }

    static MapView atAngle(int left, int top, int right, int bottom, double x, double z, double scale, float angle) {
        return new MapView(left, top, right, bottom, x, z, scale, angle, true,
                Math.cos(Math.toRadians(angle)), Math.sin(Math.toRadians(angle)));
    }

    double middleX() { return (left + right) * 0.5; }
    double middleY() { return (top + bottom) * 0.5; }

    int screenX(double worldX, double worldZ) {
        return (int) Math.round(middleX() + ((worldX - x) * cos - (worldZ - z) * sin) * scale);
    }

    int screenY(double worldX, double worldZ) {
        return (int) Math.round(middleY() + ((worldX - x) * sin + (worldZ - z) * cos) * scale);
    }

    double worldDx(double dx, double dy) { return (dx * cos + dy * sin) / scale; }
    double worldDz(double dx, double dy) { return (dy * cos - dx * sin) / scale; }

    boolean contains(double sx, double sy) {
        return sx >= left && sx < right && sy >= top && sy < bottom;
    }
}
