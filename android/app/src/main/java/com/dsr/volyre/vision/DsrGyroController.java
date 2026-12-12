package com.dsr.volyre.vision;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Build;
import android.view.Surface;
import android.view.WindowManager;

/**
 * MW3-Grade 1-Euro Adaptive Hardware Gyroscope Controller for Dark Souls Remastered.
 */
final class DsrGyroController implements SensorEventListener {
    interface Listener {
        void onGyroRate(float yawRadPerSec, float pitchRadPerSec);
    }

    private final Context context;
    private final SensorManager sensorManager;
    private final Sensor gyroSensor;
    private final Listener listener;

    private boolean running = false;
    private long lastTimestampNs = 0L;
    private boolean hasFilterState = false;
    private float filtYaw = 0f, filtPitch = 0f, derivYaw = 0f, derivPitch = 0f;

    DsrGyroController(Context context, Listener listener) {
        this.context = context;
        this.listener = listener;
        this.sensorManager = (SensorManager) context.getSystemService(Context.SENSOR_SERVICE);
        this.gyroSensor = sensorManager != null ? sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE) : null;
    }

    boolean isAvailable() {
        return gyroSensor != null;
    }

    void start() {
        if (running || gyroSensor == null || sensorManager == null) return;
        resetFilter();
        boolean ok = false;
        try {
            ok = sensorManager.registerListener(this, gyroSensor, SensorManager.SENSOR_DELAY_FASTEST)
                    || sensorManager.registerListener(this, gyroSensor, SensorManager.SENSOR_DELAY_GAME);
        } catch (SecurityException ignored) {
            try {
                ok = sensorManager.registerListener(this, gyroSensor, SensorManager.SENSOR_DELAY_GAME);
            } catch (Throwable ignored2) { }
        }
        running = ok;
    }

    void stop() {
        if (!running) return;
        running = false;
        try {
            if (sensorManager != null) sensorManager.unregisterListener(this);
        } catch (Throwable ignored) { }
        resetFilter();
        if (listener != null) listener.onGyroRate(0f, 0f);
    }

    private void resetFilter() {
        lastTimestampNs = 0L;
        hasFilterState = false;
        filtYaw = 0f;
        filtPitch = 0f;
        derivYaw = 0f;
        derivPitch = 0f;
    }

    @SuppressWarnings("deprecation")
    private int currentRotation() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && context.getDisplay() != null) {
                return context.getDisplay().getRotation();
            }
            WindowManager wm = (WindowManager) context.getSystemService(Context.WINDOW_SERVICE);
            if (wm != null && wm.getDefaultDisplay() != null) return wm.getDefaultDisplay().getRotation();
        } catch (Throwable ignored) { }
        return Surface.ROTATION_90;
    }

    private static float smoothingAlpha(float dt, float cutoffHz) {
        float c = Math.max(0.1f, cutoffHz);
        float rc = 1.0f / (2.0f * (float) Math.PI * c);
        float a = dt / (rc + dt);
        return Math.max(0.01f, Math.min(1.0f, a));
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        if (!running || listener == null) return;
        long ts = event.timestamp;
        float dt = (lastTimestampNs > 0L && ts > lastTimestampNs)
                ? Math.max(0.001f, Math.min(0.050f, (ts - lastTimestampNs) * 1e-9f))
                : 0.005f;
        lastTimestampNs = ts;

        float sign = currentRotation() == Surface.ROTATION_270 ? -1f : 1f;
        float rawYaw = -event.values[0] * sign;
        float rawPitch = event.values[1] * sign;

        if (!hasFilterState) {
            hasFilterState = true;
            filtYaw = rawYaw;
            filtPitch = rawPitch;
            derivYaw = 0f;
            derivPitch = 0f;
        } else {
            float dAlpha = smoothingAlpha(dt, 1.2f);
            float instDYaw = (rawYaw - filtYaw) / dt;
            float instDPitch = (rawPitch - filtPitch) / dt;
            derivYaw += (instDYaw - derivYaw) * dAlpha;
            derivPitch += (instDPitch - derivPitch) * dAlpha;

            float minCutoff = 2.4f;
            float beta = 0.022f;
            float cutYaw = minCutoff + beta * Math.abs(derivYaw);
            float cutPitch = minCutoff + beta * Math.abs(derivPitch);

            filtYaw += (rawYaw - filtYaw) * smoothingAlpha(dt, cutYaw);
            filtPitch += (rawPitch - filtPitch) * smoothingAlpha(dt, cutPitch);
        }

        float outYaw = Math.abs(filtYaw) < 0.004f ? 0f : filtYaw;
        float outPitch = Math.abs(filtPitch) < 0.004f ? 0f : filtPitch;
        listener.onGyroRate(outYaw, outPitch);
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) { }
}
