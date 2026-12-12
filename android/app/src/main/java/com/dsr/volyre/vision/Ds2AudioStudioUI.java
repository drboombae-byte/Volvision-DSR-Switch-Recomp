package com.dsr.volyre.vision;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaPlayer;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.io.File;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.ShortBuffer;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Volvision Audio Studio v3 (Standalone — Cleanly Separated from Video Studio):
 *  - Left: Interactive decoded stereo Waveform Visualizer with [In..Out] range shading, live playhead needle,
 *    direct touch scrubbing & transport bar (Play/Pause, -1s, +1s, [In, Out]).
 *  - Right: Compact Ds2StudioNav Drill-Down Tool Map + clickable Breadcrumbs:
 *      Trim & Speed (ms precision) | 5-Band Parametric EQ (7 presets) | Dynamics (Vol/Comp/Gate/Width/Norm) |
 *      Reverb & Reverse.
 *  - Header Export Modal with Original Quality (256 kbps AAC) default + live Processing Audio Export modal.
 */
final class Ds2AudioStudioUI {
    private Ds2AudioStudioUI() { }

    static final String[] AUDIO_BITRATE_LABELS = {
            "Original Quality (256 kbps AAC)", "Master (320 kbps AAC)", "Balanced (192 kbps AAC)", "Compact (128 kbps AAC)"
    };
    static final int[] AUDIO_BITRATE_VALUES = {256_000, 320_000, 192_000, 128_000};

    static final class AudioEditParams {
        long startMs = 0L;
        long endMs = 0L;
        float speed = 1.0f;
        int volume = 100;
        int eqPresetIdx = 0;
        int eq60 = 0, eq230 = 0, eq910 = 0, eq3600 = 0, eq12000 = 0;
        int compressor = 0, noiseGate = 0, stereoWidth = 100, reverb = 0;
        int fadeInMs = 0, fadeOutMs = 0;
        boolean normalize = false;
        boolean reverse = false;
        int bitrateIdx = 0; // Default: Original Quality (256 kbps)

        void reset() {
            speed = 1.0f; volume = 100; eqPresetIdx = 0;
            eq60 = 0; eq230 = 0; eq910 = 0; eq3600 = 0; eq12000 = 0;
            compressor = 0; noiseGate = 0; stereoWidth = 100; reverb = 0;
            fadeInMs = 0; fadeOutMs = 0; normalize = false; reverse = false;
        }
    }

    static void open(final Activity a, final DsGlassKit k, final FrameLayout overlayHost,
                     final File audioFile, final Runnable onSaved) {
        open(a, k, overlayHost, audioFile, onSaved, null);
    }

    static void open(final Activity a, final DsGlassKit k, final FrameLayout overlayHost,
                     final File audioFile, final Runnable onSaved,
                     final java.util.function.Consumer<File> onSavedFile) {
        openDraft(a, k, overlayHost, audioFile, null, null, onSaved, onSavedFile);
    }

    static void openDraft(final Activity a, final DsGlassKit k, final FrameLayout overlayHost,
                          final File audioFile, final String existingDraftId,
                          final AudioEditParams initialParams, final Runnable onSaved,
                          final java.util.function.Consumer<File> onSavedFile) {
        if (audioFile == null || !audioFile.isFile()) {
            Toast.makeText(a, "Audio file not found", Toast.LENGTH_SHORT).show();
            return;
        }
        final String[] activeDraftId = {existingDraftId};
        LauncherMusic.pushDuck();
        final boolean[] unducked = {false};

        final AudioEditParams p = initialParams != null ? initialParams : new AudioEditParams();
        final long[] durMs = {Math.max(1000L, Ds2MediaStore.videoMeta(audioFile).durationMs)};
        if (initialParams == null || p.endMs <= p.startMs) {
            p.startMs = 0L;
            p.endMs = durMs[0];
        } else {
            p.startMs = Math.max(0L, Math.min(durMs[0] - 100L, p.startMs));
            p.endMs = Math.max(p.startMs + 100L, Math.min(durMs[0], p.endMs));
        }

        final FrameLayout root = new FrameLayout(a);
        root.setBackgroundColor(0xFF06070B);
        root.setClickable(true);

        final Handler ui = new Handler(Looper.getMainLooper());
        final MediaPlayer[] mp = new MediaPlayer[1];
        final boolean[] prepared = {false};
        final boolean[] playing = {false};
        final boolean[] alive = {true};
        final long[] playheadMs = {0L};
        final Ds2StudioNav[] navRef = new Ds2StudioNav[1];

        LinearLayout shell = k.column();
        shell.setPadding(k.dp(10), k.dp(7), k.dp(10), k.dp(7));

        // Top Bar
        LinearLayout top = k.rowLayout();
        top.addView(k.title("Volvision Studio · Audio", 15f), k.weight(1));
        TextView expBtn = smallBtn(k, "Export", true);
        TextView closeBtn = smallBtn(k, "", false);
        Ds2StudioIcons.setLeftIcon(k, closeBtn, "close", DsGlassKit.BONE, 13);
        closeBtn.setCompoundDrawablePadding(0);
        top.addView(expBtn, k.wrap());
        addGap(top, k, closeBtn, 5);
        shell.addView(top, k.match());

        LinearLayout split = k.rowLayout();

        // LEFT: Interactive Waveform + Timecode + Transport
        LinearLayout left = k.column();
        left.setBackground(k.fill(DsGlassKit.PANEL, 14));
        left.setPadding(k.dp(12), k.dp(10), k.dp(12), k.dp(10));

        LinearLayout infoRow = k.rowLayout();
        final TextView timeReadout = k.text("00:00.000 / " + Ds2SmoothSlider.formatMsPrecise(durMs[0]), 12.5f, 2, DsGlassKit.GOLD_BRIGHT);
        infoRow.addView(timeReadout, k.weight(1));
        final TextView selChip = k.chip("Full Clip", DsGlassKit.ACCENT2);
        infoRow.addView(selChip, k.wrap());
        left.addView(infoRow, k.match());

        final WaveformView waveView = new WaveformView(a, k);
        waveView.setDurationMs(durMs[0]);
        waveView.setTrimRange(p.startMs, p.endMs);
        left.addView(waveView, k.gap(new LinearLayout.LayoutParams(-1, 0, 1f), 8));

        // Transport Bar
        LinearLayout tr = k.rowLayout();
        final TextView playBtn = smallBtn(k, "Play", true);
        TextView back1s = smallBtn(k, "−1s", false);
        TextView fwd1s = smallBtn(k, "+1s", false);
        TextView setInBtn = smallBtn(k, "[In", false);
        TextView setOutBtn = smallBtn(k, "Out]", false);
        tr.addView(playBtn, k.wrap());
        addGap(tr, k, back1s, 4);
        addGap(tr, k, fwd1s, 4);
        tr.addView(new View(a), new LinearLayout.LayoutParams(0, k.dp(1), 1f));
        tr.addView(setInBtn, k.wrap());
        addGap(tr, k, setOutBtn, 4);
        left.addView(tr, k.gap(k.match(), 8));

        split.addView(left, new LinearLayout.LayoutParams(0, -1, 1.25f));

        final Runnable updateHud = () -> {
            timeReadout.setText(Ds2SmoothSlider.formatMsPrecise(playheadMs[0]) + " / " + Ds2SmoothSlider.formatMsPrecise(durMs[0]));
            long trimDur = Math.max(100L, p.endMs - p.startMs);
            long effDur = Math.round(trimDur / (double) Math.max(0.25f, p.speed));
            selChip.setText("Out: " + Ds2VideoProject.fmtTimecode(effDur) + (p.reverse ? " · REV" : ""));
            waveView.setTrimRange(p.startMs, p.endMs);
            waveView.setPlayheadMs(playheadMs[0]);
        };

        final Runnable applyLivePlayerParams = () -> {
            MediaPlayer m = mp[0];
            if (m == null || !prepared[0]) return;
            float vol = Math.min(1f, p.volume / 100f);
            try { m.setVolume(vol, vol); } catch (Throwable ignored) { }
            try {
                if (Build.VERSION.SDK_INT >= 23) {
                    boolean wasP = m.isPlaying();
                    m.setPlaybackParams(m.getPlaybackParams().setSpeed(Math.max(0.5f, Math.min(2.0f, p.speed))));
                    if (!wasP && !playing[0]) m.pause();
                }
            } catch (Throwable ignored) { }
        };

        final Runnable tick = new Runnable() {
            @Override public void run() {
                if (!alive[0]) return;
                if (playing[0] && prepared[0] && mp[0] != null) {
                    try {
                        long pos = mp[0].getCurrentPosition();
                        if (pos >= p.endMs || !mp[0].isPlaying()) {
                            mp[0].seekTo((int) p.startMs);
                            playheadMs[0] = p.startMs;
                            if (!mp[0].isPlaying()) mp[0].start();
                        } else {
                            playheadMs[0] = pos;
                        }
                        updateHud.run();
                    } catch (Throwable ignored) { }
                }
                ui.postDelayed(this, 30);
            }
        };

        // Init live MediaPlayer & async real waveform peak decoder
        MediaPlayer player = new MediaPlayer();
        mp[0] = player;
        try {
            player.setDataSource(audioFile.getAbsolutePath());
            player.setOnPreparedListener(m -> {
                if (!alive[0]) { try { m.release(); } catch (Throwable ignored) { } return; }
                prepared[0] = true;
                long d = Math.max(500L, m.getDuration());
                durMs[0] = d;
                p.startMs = 0L;
                p.endMs = d;
                waveView.setDurationMs(d);
                applyLivePlayerParams.run();
                updateHud.run();
                if (navRef[0] != null) navRef[0].refreshCurrent();
            });
            player.prepareAsync();
        } catch (Throwable t) {
            Toast.makeText(a, "Cannot play audio: " + t.getMessage(), Toast.LENGTH_SHORT).show();
        }
        ui.post(tick);

        new Thread(() -> {
            float[] peaks = decodeWaveformPeaks(audioFile, 120);
            if (peaks != null && alive[0]) {
                ui.post(() -> { if (alive[0]) waveView.setPeaks(peaks); });
            }
        }, "ds2-wave-decode").start();

        waveView.setOnScrub(ms -> {
            playheadMs[0] = Math.max(0L, Math.min(durMs[0], ms));
            if (prepared[0] && mp[0] != null) {
                try { mp[0].seekTo((int) playheadMs[0]); } catch (Throwable ignored) { }
            }
            updateHud.run();
        });

        // RIGHT: Drill-Down Tool Map + Clickable Breadcrumbs
        final Ds2StudioNav nav = new Ds2StudioNav(a, k, overlayHost, "Audio Tools", (node, l) -> {
            final Runnable refresh = () -> navRef[0].refreshCurrent();
            String id = node.id;

            if ("root".equals(id)) {
                boolean trimOn = p.startMs > 50L || p.endMs < durMs[0] - 50L || Math.abs(p.speed - 1f) > 0.02f || p.fadeInMs > 0 || p.fadeOutMs > 0;
                boolean eqOn = p.eq60 != 0 || p.eq230 != 0 || p.eq910 != 0 || p.eq3600 != 0 || p.eq12000 != 0;
                boolean dynOn = p.volume != 100 || p.compressor > 0 || p.noiseGate > 0 || p.stereoWidth != 100 || p.normalize;
                boolean fxOn = p.reverb > 0 || p.reverse;

                List<Ds2StudioNav.ToolTile> t = new ArrayList<>();
                t.add(new Ds2StudioNav.ToolTile("aud_trim", "scissors", "Trim & Speed", "ms Trim, Fade, Tempo", trimOn, true,
                        () -> navRef[0].push("aud_trim", "Trim & Speed", "scissors", true)));
                t.add(new Ds2StudioNav.ToolTile("aud_eq", "levels", "5-Band EQ", Ds2MediaProcessor.EQ_PRESET_NAMES[p.eqPresetIdx], eqOn, true,
                        () -> navRef[0].push("aud_eq", "5-Band EQ", "levels", true)));
                t.add(new Ds2StudioNav.ToolTile("aud_dyn", "volume", "Dynamics & Gain", p.volume + "% · Comp, Gate", dynOn, false,
                        () -> navRef[0].push("aud_dyn", "Dynamics", "volume", false)));
                t.add(new Ds2StudioNav.ToolTile("aud_fx", "sparkles", "Reverb & Reverse", p.reverse ? "Reversed" : "Hall Reverb, FX", fxOn, false,
                        () -> navRef[0].push("aud_fx", "Reverb & FX", "sparkles", false)));
                Ds2StudioNav.addToolGrid(k, l, t, 2);

                TextView rstBtn = k.button("Reset All Audio Edits", false, () -> {
                    p.reset(); p.startMs = 0L; p.endMs = durMs[0];
                    applyLivePlayerParams.run(); updateHud.run(); refresh.run();
                });
                Ds2StudioIcons.setLeftIcon(k, rstBtn, "reset", DsGlassKit.BONE, 14);
                l.addView(rstBtn, k.gap(k.match(), 8));
            } else if ("aud_trim".equals(id)) {
                l.addView(Ds2SmoothSlider.timeMs(a, k, "Trim Start [In (ms)", 0L, Math.max(200L, durMs[0] - 100L), p.startMs, 0L, ms -> {
                    p.startMs = Math.min(p.endMs - 100L, ms); updateHud.run();
                }));
                l.addView(Ds2SmoothSlider.timeMs(a, k, "Trim End Out] (ms)", 100L, durMs[0], p.endMs, durMs[0], ms -> {
                    p.endMs = Math.max(p.startMs + 100L, Math.min(durMs[0], ms)); updateHud.run();
                }));
                l.addView(k.studioSlider("Speed / Tempo", 50, 200, Math.round(p.speed * 100f), 100,
                        v -> String.format(Locale.ROOT, "%.2fx", v / 100f), v -> {
                            p.speed = v / 100f; applyLivePlayerParams.run(); updateHud.run();
                        }));
                l.addView(k.studioSlider("Fade In", 0, 5000, p.fadeInMs, 0,
                        v -> String.format(Locale.ROOT, "%.2fs", v / 1000f), v -> p.fadeInMs = v));
                l.addView(k.studioSlider("Fade Out", 0, 5000, p.fadeOutMs, 0,
                        v -> String.format(Locale.ROOT, "%.2fs", v / 1000f), v -> p.fadeOutMs = v));
            } else if ("aud_eq".equals(id)) {
                LinearLayout apRow = k.rowLayout();
                apRow.addView(k.button("Save Preset", true, () ->
                        Ds2CustomLibrary.promptSavePresetName(a, "Save Audio EQ Preset", nm -> {
                            Ds2CustomLibrary.savePreset(a, "audio", Ds2CustomLibrary.encodeAudioPreset(nm, p));
                            Toast.makeText(a, "Saved Audio Preset: " + nm, Toast.LENGTH_SHORT).show();
                            refresh.run();
                        })), k.weight(1));
                addGapW(apRow, k, k.button("My Presets", false, () ->
                        Ds2CustomLibrary.openModal(a, k, overlayHost, Ds2CustomLibrary.TAB_PRESETS, "audio", new Ds2CustomLibrary.LibraryCallbacks() {
                            @Override public void onApplyAudioPreset(org.json.JSONObject po) {
                                Ds2CustomLibrary.applyAudioPreset(po, p); applyLivePlayerParams.run(); refresh.run();
                            }
                        })), 5);
                l.addView(apRow, k.match());
                l.addView(k.section("14 Pro EQ Presets"));
                for (int i = 0; i < Ds2MediaProcessor.EQ_PRESET_NAMES.length; i++) {
                    final int idx = i;
                    l.addView(pickRow(k, Ds2MediaProcessor.EQ_PRESET_NAMES[i], p.eqPresetIdx == i, () -> {
                        p.eqPresetIdx = idx;
                        int[] eq = Ds2MediaProcessor.EQ_PRESET_VALUES[idx];
                        p.eq60 = eq[0]; p.eq230 = eq[1]; p.eq910 = eq[2]; p.eq3600 = eq[3]; p.eq12000 = eq[4];
                        refresh.run();
                    }), k.gap(k.match(), 3));
                }
                l.addView(k.section("5-Band Parametric EQ"));
                l.addView(k.studioSlider("60 Hz (Sub-Bass)", -12, 12, p.eq60, 0, signedFmt(" dB"), v -> p.eq60 = v));
                l.addView(k.studioSlider("230 Hz (Warmth)", -12, 12, p.eq230, 0, signedFmt(" dB"), v -> p.eq230 = v));
                l.addView(k.studioSlider("910 Hz (Mid)", -12, 12, p.eq910, 0, signedFmt(" dB"), v -> p.eq910 = v));
                l.addView(k.studioSlider("3.6 kHz (Presence)", -12, 12, p.eq3600, 0, signedFmt(" dB"), v -> p.eq3600 = v));
                l.addView(k.studioSlider("12 kHz (Air)", -12, 12, p.eq12000, 0, signedFmt(" dB"), v -> p.eq12000 = v));
            } else if ("aud_dyn".equals(id)) {
                l.addView(k.studioSlider("Master Volume", 0, 250, p.volume, 100, DsGlassKit.PERCENT, v -> {
                    p.volume = v; applyLivePlayerParams.run();
                }));
                l.addView(k.studioSlider("Compressor", 0, 100, p.compressor, 0, DsGlassKit.PERCENT, v -> p.compressor = v));
                l.addView(k.studioSlider("Noise Gate", 0, 100, p.noiseGate, 0, DsGlassKit.PERCENT, v -> p.noiseGate = v));
                l.addView(k.studioSlider("Stereo Width", 0, 180, p.stereoWidth, 100, DsGlassKit.PERCENT, v -> p.stereoWidth = v));
                l.addView(k.row("Auto-Normalize Peak", "Boosts cleanly to -0.7 dBFS without clipping",
                        k.toggle(p.normalize, on -> p.normalize = on == 1)));
            } else if ("aud_fx".equals(id)) {
                l.addView(k.studioSlider("Hall Reverb", 0, 100, p.reverb, 0, DsGlassKit.PERCENT, v -> p.reverb = v));
                l.addView(k.row("Reverse Audio", "Plays audio backwards cleanly on export",
                        k.toggle(p.reverse, on -> { p.reverse = on == 1; updateHud.run(); })));
            }
        });
        navRef[0] = nav;
        nav.render();

        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(0, -1, 1f);
        rlp.leftMargin = k.dp(8);
        split.addView(nav.view(), rlp);
        shell.addView(split, k.gap(new LinearLayout.LayoutParams(-1, 0, 1f), 7));

        // Transport Wiring
        k.clickable(playBtn, () -> {
            if (!prepared[0] || mp[0] == null) return;
            if (playing[0]) {
                playing[0] = false;
                try { if (mp[0].isPlaying()) mp[0].pause(); } catch (Throwable ignored) { }
                playBtn.setText("Play");
            } else {
                playing[0] = true;
                if (playheadMs[0] < p.startMs || playheadMs[0] >= p.endMs) playheadMs[0] = p.startMs;
                try { mp[0].seekTo((int) playheadMs[0]); mp[0].start(); } catch (Throwable ignored) { }
                playBtn.setText("Pause");
            }
        });
        k.clickable(back1s, () -> {
            playheadMs[0] = Math.max(0L, playheadMs[0] - 1000L);
            if (prepared[0] && mp[0] != null) try { mp[0].seekTo((int) playheadMs[0]); } catch (Throwable ignored) { }
            updateHud.run();
        });
        k.clickable(fwd1s, () -> {
            playheadMs[0] = Math.min(durMs[0], playheadMs[0] + 1000L);
            if (prepared[0] && mp[0] != null) try { mp[0].seekTo((int) playheadMs[0]); } catch (Throwable ignored) { }
            updateHud.run();
        });
        k.clickable(setInBtn, () -> {
            p.startMs = Math.min(p.endMs - 100L, playheadMs[0]);
            updateHud.run(); nav.refreshCurrent();
        });
        k.clickable(setOutBtn, () -> {
            p.endMs = Math.max(p.startMs + 100L, playheadMs[0]);
            updateHud.run(); nav.refreshCurrent();
        });

        final LauncherActivity.StudioBackHandler[] backHandlerRef = new LauncherActivity.StudioBackHandler[1];
        final Runnable[] saveAudioDraftAndExitRef = new Runnable[1];

        final Runnable cleanup = () -> {
            LauncherActivity.popBackHandler(backHandlerRef[0]);
            alive[0] = false;
            playing[0] = false;
            ui.removeCallbacks(tick);
            if (navRef[0] != null) navRef[0].exitFullscreen();
            if (mp[0] != null) {
                try { mp[0].stop(); } catch (Throwable ignored) { }
                try { mp[0].release(); } catch (Throwable ignored) { }
                mp[0] = null;
            }
            if (!unducked[0]) { unducked[0] = true; LauncherMusic.popDuck(); }
            overlayHost.removeView(root);
        };

        final Runnable requestExit = () -> {
            if (playing[0]) playBtn.performClick();
            boolean hasEdits = p.startMs > 50L || p.endMs < durMs[0] - 50L || Math.abs(p.speed - 1f) > 0.02f
                    || p.volume != 100 || p.eq60 != 0 || p.eq230 != 0 || p.eq910 != 0 || p.eq3600 != 0 || p.eq12000 != 0
                    || p.compressor > 0 || p.noiseGate > 0 || p.reverb > 0 || p.reverse || p.normalize;
            String msg = hasEdits
                    ? "You have active audio edits. Leaving now will discard unsaved changes unless saved."
                    : "Exit Audio Studio and return to Volvision Studio?";
            String saveLbl = saveAudioDraftAndExitRef[0] != null ? "Save Draft & Exit" : null;
            k.showStudioExitDialog(overlayHost, "Leave Audio Studio?", msg,
                    saveLbl, saveAudioDraftAndExitRef[0],
                    hasEdits ? "Discard & Exit" : "Exit Editor", cleanup);
        };

        backHandlerRef[0] = () -> {
            int topIdx = overlayHost.getChildCount() - 1;
            if (topIdx >= 0 && overlayHost.getChildAt(topIdx) != root) {
                View topV = overlayHost.getChildAt(topIdx);
                if (!"vv_export_running".equals(topV.getTag())) overlayHost.removeViewAt(topIdx);
                return true;
            }
            if (navRef[0] != null && navRef[0].popBack()) return true;
            requestExit.run();
            return true;
        };
        LauncherActivity.pushBackHandler(backHandlerRef[0]);

        saveAudioDraftAndExitRef[0] = () -> {
            activeDraftId[0] = Ds2StudioDrafts.saveAudioDraft(a, activeDraftId[0], audioFile, null, p, false, null);
            cleanup.run();
            Toast.makeText(a, "Saved audio project to Drafts", Toast.LENGTH_SHORT).show();
            if (onSaved != null) onSaved.run();
        };

        k.clickable(closeBtn, requestExit);
        k.clickable(expBtn, () -> {
            if (playing[0]) playBtn.performClick();
            showAudioExportModal(a, k, overlayHost, audioFile, p, dst -> {
                activeDraftId[0] = Ds2StudioDrafts.saveAudioDraft(a, activeDraftId[0], audioFile, null, p, true, dst.getAbsolutePath());
                cleanup.run();
                runAudioExportModal(a, k, overlayHost, audioFile, dst, p, activeDraftId[0], () -> {
                    if (onSavedFile != null) onSavedFile.accept(dst);
                    if (onSaved != null) onSaved.run();
                });
            });
        });

        root.addView(shell, new FrameLayout.LayoutParams(-1, -1));
        overlayHost.addView(root, new FrameLayout.LayoutParams(-1, -1));
    }

    private static void showAudioExportModal(Activity a, DsGlassKit k, FrameLayout host, File src,
                                             AudioEditParams p, java.util.function.Consumer<File> onStart) {
        final FrameLayout scrim = new FrameLayout(a);
        scrim.setBackgroundColor(0xC804060D);
        scrim.setClickable(true);
        final Runnable close = () -> host.removeView(scrim);
        scrim.setOnClickListener(v -> close.run());

        LinearLayout card = k.column();
        card.setBackground(k.fill(DsGlassKit.PANEL_SOLID, 20));
        card.setPadding(k.dp(18), k.dp(16), k.dp(18), k.dp(14));
        card.setClickable(true);

        LinearLayout hdr = k.rowLayout();
        hdr.addView(k.title("Export Audio (.m4a)", 16.5f), k.weight(1));
        hdr.addView(k.chip("Original Default", DsGlassKit.GOLD_BRIGHT), k.wrap());
        card.addView(hdr, k.match());

        final boolean[] overwrite = {false};
        final FrameLayout body = new FrameLayout(a);
        final Runnable[] rebuild = new Runnable[1];
        rebuild[0] = () -> {
            final int keepScrollY = DsGlassKit.captureHostScrollY(body);
            body.removeAllViews();
            LinearLayout l = k.column();
            l.addView(k.section("Save Destination"));
            LinearLayout dstRow = k.rowLayout();
            dstRow.addView(smallBtnClick(k, "New Audio Clip", !overwrite[0], () -> { overwrite[0] = false; rebuild[0].run(); }), k.weight(1));
            addGapW(dstRow, k, smallBtnClick(k, "Replace Original", overwrite[0], () -> { overwrite[0] = true; rebuild[0].run(); }), 6);
            l.addView(dstRow, k.gap(k.match(), 4));

            l.addView(k.section("Audio Quality (Default: Original Quality)"));
            for (int i = 0; i < AUDIO_BITRATE_LABELS.length; i++) {
                final int idx = i;
                l.addView(pickRow(k, AUDIO_BITRATE_LABELS[i], p.bitrateIdx == i, () -> { p.bitrateIdx = idx; rebuild[0].run(); }), k.gap(k.match(), 3));
            }
            ScrollView sv = k.wrapScrollWithShadows(l);
            body.addView(sv, new FrameLayout.LayoutParams(-1, -1));
            DsGlassKit.lockScrollY(sv, keepScrollY);
        };
        int maxH = Math.round(a.getResources().getDisplayMetrics().heightPixels * 0.46f);
        card.addView(body, k.gap(new LinearLayout.LayoutParams(-1, maxH), 8));
        rebuild[0].run();

        LinearLayout foot = k.rowLayout();
        foot.addView(k.button("Cancel", false, close), k.weight(1));
        addGapW(foot, k, k.button("Export Audio", true, () -> {
            close.run();
            String st = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(new Date());
            File dst = overwrite[0] ? src : new File(Ds2MediaStore.audioDir(a), "audio-edit-" + st + ".m4a");
            onStart.accept(dst);
        }), 8);
        card.addView(foot, k.gap(k.match(), 10));

        int w = Math.min(k.dp(450), Math.round(a.getResources().getDisplayMetrics().widthPixels * 0.64f));
        scrim.addView(card, new FrameLayout.LayoutParams(w, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        host.addView(scrim, new FrameLayout.LayoutParams(-1, -1));
    }

    private static void runAudioExportModal(Activity a, DsGlassKit k, FrameLayout host, File src, File dst,
                                            AudioEditParams p, String draftId, Runnable onSaved) {
        final AtomicBoolean cancel = new AtomicBoolean(false);
        final long startMs = SystemClock.uptimeMillis();
        final FrameLayout scrim = new FrameLayout(a);
        scrim.setTag("vv_export_running");
        scrim.setBackgroundColor(0xD805060A);
        scrim.setClickable(true);

        LinearLayout card = k.column();
        card.setBackground(k.fill(DsGlassKit.PANEL_SOLID, 20));
        card.setPadding(k.dp(22), k.dp(18), k.dp(22), k.dp(16));
        card.addView(k.title("Processing Audio Export", 16.5f), k.match());

        final TextView stage = k.text("Running 5-Band EQ & DSP… 0%", 12.5f, 1, DsGlassKit.GOLD_BRIGHT);
        card.addView(stage, k.gap(k.match(), 8));

        final ProgressBar pb = new ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal);
        pb.setMax(100); pb.setProgress(0);
        pb.setProgressTintList(ColorStateList.valueOf(DsGlassKit.GOLD_BRIGHT));
        card.addView(pb, k.gap(k.match(), 8));

        card.addView(k.text("Output: " + dst.getName(), 11f, 0, DsGlassKit.DIM), k.gap(k.match(), 6));
        card.addView(k.button("Cancel Export", false, () -> { cancel.set(true); stage.setText("Cancelling…"); }), k.gap(k.match(), 12));

        int w = Math.min(k.dp(390), Math.round(a.getResources().getDisplayMetrics().widthPixels * 0.58f));
        scrim.addView(card, new FrameLayout.LayoutParams(w, -2, Gravity.CENTER));
        host.addView(scrim, new FrameLayout.LayoutParams(-1, -1));

        new Thread(() -> {
            String err = null;
            try {
                Ds2VideoExporter.processStandaloneAudio(src, dst, p, new Ds2MediaProcessor.Progress() {
                    @Override public void onProgress(int pct, String st) {
                        long sec = Math.max(0L, (SystemClock.uptimeMillis() - startMs) / 1000L);
                        a.runOnUiThread(() -> { pb.setProgress(pct); stage.setText((st != null ? st : "Processing…") + " · " + pct + "% (" + sec + "s)"); });
                    }
                    @Override public boolean cancelled() { return cancel.get(); }
                });
            } catch (Throwable t) { err = t.getMessage(); }
            final String fe = err;
            a.runOnUiThread(() -> {
                host.removeView(scrim);
                if (cancel.get()) Toast.makeText(a, "Export cancelled", Toast.LENGTH_SHORT).show();
                else if (fe != null) Toast.makeText(a, "Audio export failed: " + fe, Toast.LENGTH_LONG).show();
                else {
                    String aSpec = AUDIO_BITRATE_LABELS[Math.max(0, Math.min(AUDIO_BITRATE_LABELS.length - 1, p.bitrateIdx))];
                    Ds2StudioDrafts.recordExport(a, Ds2StudioDrafts.KIND_AUDIO, dst, src, draftId, aSpec, Math.max(0L, p.endMs - p.startMs));
                    Toast.makeText(a, "Saved audio: " + dst.getName() + " (" + Ds2MediaStore.formatSize(dst.length()) + ")", Toast.LENGTH_SHORT).show();
                    if (onSaved != null) onSaved.run();
                }
            });
        }, "ds2-audio-export").start();
    }

    /** Fast downsampled amplitude peak extractor for live Waveform visualization. */
    private static float[] decodeWaveformPeaks(File file, int bins) {
        MediaExtractor ex = new MediaExtractor();
        MediaCodec dec = null;
        try {
            ex.setDataSource(file.getAbsolutePath());
            int at = Ds2MediaProcessor.findTrack(ex, "audio/");
            if (at < 0) return null;
            ex.selectTrack(at);
            MediaFormat fmt = ex.getTrackFormat(at);
            long durUs = fmt.containsKey(MediaFormat.KEY_DURATION) ? fmt.getLong(MediaFormat.KEY_DURATION) : 10_000_000L;
            dec = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME));
            dec.configure(fmt, null, null, 0);
            dec.start();

            float[] peaks = new float[bins];
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            boolean inDone = false, outDone = false;
            int samplesChecked = 0;
            while (!outDone && samplesChecked < 4500) {
                if (!inDone) {
                    int inIdx = dec.dequeueInputBuffer(5000);
                    if (inIdx >= 0) {
                        ByteBuffer ib = dec.getInputBuffer(inIdx);
                        int n = ex.readSampleData(ib, 0);
                        if (n < 0) { dec.queueInputBuffer(inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inDone = true; }
                        else { dec.queueInputBuffer(inIdx, 0, n, ex.getSampleTime(), 0); ex.advance(); }
                    }
                }
                int outIdx = dec.dequeueOutputBuffer(info, 5000);
                if (outIdx >= 0) {
                    ByteBuffer ob = dec.getOutputBuffer(outIdx);
                    if (ob != null && info.size > 0) {
                        int bin = Math.max(0, Math.min(bins - 1, (int) ((info.presentationTimeUs * bins) / Math.max(1L, durUs))));
                        ob.position(info.offset); ob.limit(info.offset + info.size);
                        ShortBuffer sb = ob.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer();
                        int rem = sb.remaining();
                        float maxA = 0f;
                        for (int i = 0; i < rem; i += 8) {
                            float v = Math.abs(sb.get(i)) / 32768f;
                            if (v > maxA) maxA = v;
                        }
                        if (maxA > peaks[bin]) peaks[bin] = maxA;
                        samplesChecked++;
                    }
                    dec.releaseOutputBuffer(outIdx, false);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outDone = true;
                }
            }
            float globalMax = 0.05f;
            for (float v : peaks) if (v > globalMax) globalMax = v;
            for (int i = 0; i < bins; i++) peaks[i] = Math.max(0.08f, Math.min(1f, peaks[i] / globalMax));
            return peaks;
        } catch (Throwable ignored) {
            return null;
        } finally {
            try { ex.release(); } catch (Throwable ignored) { }
            if (dec != null) { try { dec.stop(); } catch (Throwable ignored) { } try { dec.release(); } catch (Throwable ignored) { } }
        }
    }

    /** Sleek interactive Stereo Waveform View with [In..Out] highlight & touch scrubbing. */
    private static final class WaveformView extends View {
        interface OnScrub { void onScrub(long ms); }
        private final DsGlassKit k;
        private final Paint bgP = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint barDimP = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint barActiveP = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint rangeP = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint needleP = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float[] peaks = new float[96];
        private long durMs = 1000L, trimInMs = 0L, trimOutMs = 1000L, playheadMs = 0L;
        private OnScrub onScrub;

        WaveformView(Context c, DsGlassKit k) {
            super(c);
            this.k = k;
            bgP.setColor(0xFF0A0D16);
            barDimP.setColor(0x44C8D0E0);
            barActiveP.setColor(DsGlassKit.GOLD_BRIGHT);
            rangeP.setColor(0x22DFC07A);
            needleP.setColor(DsGlassKit.ACCENT2);
            needleP.setStrokeWidth(k.dp(2));
            for (int i = 0; i < peaks.length; i++) peaks[i] = 0.25f + 0.45f * (float) Math.abs(Math.sin(i * 0.35));
        }

        void setDurationMs(long d) { durMs = Math.max(500L, d); invalidate(); }
        void setTrimRange(long inMs, long outMs) { trimInMs = inMs; trimOutMs = outMs; invalidate(); }
        void setPlayheadMs(long ms) { playheadMs = ms; invalidate(); }
        void setPeaks(float[] p) { if (p != null && p.length > 0) { peaks = p; invalidate(); } }
        void setOnScrub(OnScrub cb) { onScrub = cb; }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            c.drawRoundRect(new RectF(0, 0, w, h), k.dp(10), k.dp(10), bgP);

            float xIn = (trimInMs / (float) durMs) * w;
            float xOut = (trimOutMs / (float) durMs) * w;
            c.drawRect(xIn, 0, xOut, h, rangeP);

            int n = peaks.length;
            float step = w / n;
            float bw = Math.max(k.dp(2), step * 0.58f);
            float cy = h * 0.5f;
            float maxHalf = h * 0.42f;
            for (int i = 0; i < n; i++) {
                float cx = (i + 0.5f) * step;
                float bh = Math.max(k.dp(3), peaks[i] * maxHalf);
                boolean inside = cx >= xIn && cx <= xOut;
                c.drawRoundRect(new RectF(cx - bw * 0.5f, cy - bh, cx + bw * 0.5f, cy + bh),
                        bw * 0.5f, bw * 0.5f, inside ? barActiveP : barDimP);
            }

            float px = (playheadMs / (float) durMs) * w;
            c.drawLine(px, 0, px, h, needleP);
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            int act = e.getActionMasked();
            if (act == MotionEvent.ACTION_DOWN || act == MotionEvent.ACTION_MOVE) {
                float frac = Math.max(0f, Math.min(1f, e.getX() / Math.max(1f, getWidth())));
                long ms = Math.round(frac * durMs);
                playheadMs = ms;
                if (onScrub != null) onScrub.onScrub(ms);
                invalidate();
                return true;
            }
            return true;
        }
    }

    private static View pickRow(DsGlassKit k, String label, boolean on, Runnable click) {
        LinearLayout r = k.rowLayout();
        r.setMinimumHeight(k.dp(34));
        r.setPadding(k.dp(10), k.dp(7), k.dp(10), k.dp(7));
        r.setBackground(on ? k.fill(0x2EC9A55C, 8) : k.glassState(8));
        TextView t = k.text(label, 12f, on ? 2 : 1, on ? DsGlassKit.GOLD_BRIGHT : DsGlassKit.BONE);
        r.addView(t, k.weight(1));
        View chk = Ds2StudioIcons.view(k.ctx, "check", DsGlassKit.GOLD_BRIGHT, 14);
        chk.setVisibility(on ? View.VISIBLE : View.INVISIBLE);
        r.addView(chk, new LinearLayout.LayoutParams(k.dp(14), k.dp(14)));
        k.clickable(r, click);
        return r;
    }

    private static DsGlassKit.Format signedFmt(String suf) { return v -> (v > 0 ? "+" : "") + v + suf; }
    private static TextView smallBtn(DsGlassKit k, String l, boolean p) { return smallBtnClick(k, l, p, null); }
    private static TextView smallBtnClick(DsGlassKit k, String l, boolean p, Runnable c) {
        TextView b = k.button(l, p, c);
        b.setTextSize(11.5f); b.setPadding(k.dp(9), k.dp(5), k.dp(9), k.dp(5)); b.setMinHeight(k.dp(30));
        return b;
    }
    private static void addGap(LinearLayout r, DsGlassKit k, View v, int dp) { LinearLayout.LayoutParams lp = k.wrap(); lp.leftMargin = k.dp(dp); r.addView(v, lp); }
    private static void addGapW(LinearLayout r, DsGlassKit k, View v, int dp) { LinearLayout.LayoutParams lp = k.weight(1); lp.leftMargin = k.dp(dp); r.addView(v, lp); }
}
