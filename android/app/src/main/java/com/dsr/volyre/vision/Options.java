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

    static int colorOf(String name) {
        for (int i = 0; i < FPS_COLOR.length; i++) if (FPS_COLOR[i].equals(name)) return FPS_COLOR_RGB[i];
        return FPS_COLOR_RGB[0];
    }
}
