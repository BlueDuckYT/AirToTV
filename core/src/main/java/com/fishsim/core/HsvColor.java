package com.fishsim.core;

import com.badlogic.gdx.graphics.Color;

/** Minimal HSV to RGB conversion — LibGDX's {@link Color} has no built-in HSV support. */
final class HsvColor {

    private HsvColor() {
    }

    static void toRgb(float hueDegrees, float saturation, float value, Color out) {
        float c = value * saturation;
        float h = (hueDegrees % 360f) / 60f;
        float x = c * (1 - Math.abs(h % 2 - 1));
        float r;
        float g;
        float b;
        if (h < 1) {
            r = c;
            g = x;
            b = 0;
        } else if (h < 2) {
            r = x;
            g = c;
            b = 0;
        } else if (h < 3) {
            r = 0;
            g = c;
            b = x;
        } else if (h < 4) {
            r = 0;
            g = x;
            b = c;
        } else if (h < 5) {
            r = x;
            g = 0;
            b = c;
        } else {
            r = c;
            g = 0;
            b = x;
        }
        float m = value - c;
        out.set(r + m, g + m, b + m, 1f);
    }
}
