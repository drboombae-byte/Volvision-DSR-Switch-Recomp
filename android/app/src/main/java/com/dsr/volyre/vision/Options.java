package com.dsr.volyre.vision;

/** Option tables shared by the launcher and the in-game menu, so both show the same choices. */
final class Options {
    private Options() {}

    static final String[] ONOFF = {"1", "0"}, ONOFF_SHOWN = {"ON", "OFF"};

    /**
     * Frame rate caps this runtime can really keep: the game's frame limiter (hooks.cpp) paces between 30 and
     * 60 and clamps the game's time step to 1/60..1/30 s. 90 / 120 / unlimited are not offered because the
     * game simulation would run too fast or be unstable there.
     */
    static final String[] FPS = {"30", "45", "60"}, FPS_SHOWN = {"30 FPS", "45 FPS", "60 FPS"};

    static final String[] FPS_POS = {"tl", "tc", "tr", "bl", "bc", "br"};
    static final String[] FPS_POS_SHOWN = {"TOP LEFT", "TOP CENTER", "TOP RIGHT", "BOTTOM LEFT", "BOTTOM CENTER", "BOTTOM RIGHT"};
    static final String[] FPS_SIZE = {"12", "16", "20", "26", "32"}, FPS_SIZE_SHOWN = {"SMALL", "MEDIUM", "LARGE", "X-LARGE", "HUGE"};
    static final String[] FPS_COLOR = {"bone", "white", "gold", "green", "red", "cyan"};
    static final String[] FPS_COLOR_SHOWN = {"BONE", "WHITE", "GOLD", "GREEN", "RED", "CYAN"};
    static final int[] FPS_COLOR_RGB = {0xD9D0BC, 0xFFFFFF, 0xC9A55C, 0x6FCF6F, 0xE0584A, 0x5FD0E0};
    static final String[] FPS_ALPHA = {"30", "50", "70", "90", "100"}, FPS_ALPHA_SHOWN = {"30%", "50%", "70%", "90%", "100%"};
    static final String[] FPS_STYLE = {"normal", "bold", "mono", "shadow"};
    static final String[] FPS_STYLE_SHOWN = {"NORMAL", "BOLD", "MONOSPACE", "SHADOW"};
    static final String[] FPS_INTERVAL = {"250", "500", "1000", "2000"};
    static final String[] FPS_INTERVAL_SHOWN = {"0.25 S", "0.5 S", "1 S", "2 S"};

    static final String[] TOUCH_OPACITY = {"30", "45", "60", "80", "100"};
    static final String[] TOUCH_OPACITY_SHOWN = {"30%", "45%", "60%", "80%", "100%"};
    static final String[] TOUCH_SCALE = {"80", "100", "115", "130"};
    static final String[] TOUCH_SCALE_SHOWN = {"80%", "100%", "115%", "130%"};

    static final String[] DISPLAY = {"fit", "ultrawide", "stretch"};
    static final String[] DISPLAY_SHOWN = {"ORIGINAL 16:9", "21:9 (STRETCHED)", "STRETCH TO FILL"};

    // Graphics presets: each sets texture quality (tex_bias), filtering (aniso) and the scaling filter together.
    static final String[] QUALITY = {"verylow", "low", "medium", "high", "ultra"};
    static final String[] QUALITY_SHOWN = {"VERY LOW", "LOW", "MEDIUM", "HIGH", "ULTRA"};
    static final String[] QUALITY_BIAS = {"1.50", "1.00", "0.50", "0.00", "-0.25"};
    static final String[] QUALITY_ANISO = {"1", "2", "4", "8", "16"};

    static final String[] TEX_BIAS = QUALITY_BIAS, TEX_BIAS_SHOWN = QUALITY_SHOWN;
    static final String[] ANISO = {"0", "1", "2", "4", "8", "16"};
    static final String[] ANISO_SHOWN = {"AS GAME", "OFF", "2X", "4X", "8X", "16X"};
    static final String[] SCALE_FILTER = {"linear", "nearest"}, SCALE_FILTER_SHOWN = {"SMOOTH", "SHARP (NEAREST)"};

    static final String[] CAM_SENS = {"50", "75", "100", "150", "200", "300"};
    static final String[] CAM_SENS_SHOWN = {"50%", "75%", "100%", "150%", "200%", "300%"};

    /** Name of the preset the current texture / filtering options match, or null (custom). */
    static String matchingPreset(Config c) {
        for (int i = 0; i < QUALITY.length; i++)
            if (QUALITY_BIAS[i].equals(c.get("tex_bias")) && QUALITY_ANISO[i].equals(c.get("aniso"))) return QUALITY[i];
        return null;
    }

    static int colorOf(String name) {
        for (int i = 0; i < FPS_COLOR.length; i++) if (FPS_COLOR[i].equals(name)) return FPS_COLOR_RGB[i];
        return FPS_COLOR_RGB[0];
    }
}
