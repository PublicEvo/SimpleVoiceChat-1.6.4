package de.maxhenkel.voicechat;

import cpw.mods.fml.common.Loader;
import net.minecraftforge.common.Configuration;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;

public class LegacyVoiceChatConfig {

    private static final String CATEGORY_SERVER = "server";
    private static final String CATEGORY_CLIENT = "client";
    private static final String CATEGORY_DEBUG = "debug";

    private final File file;
    private final File playerVolumeFile;

    private int voicePort;
    private double voiceDistance;
    private int keepAliveMillis;
    private int authRetryMillis;
    private int sessionTimeoutMillis;
    private double voiceChatVolume;
    private double microphoneGain;
    private double voiceActivationThreshold;
    private MicrophoneActivationType microphoneActivationType;
    private boolean muted;
    private boolean disabled;
    private boolean hideIcons;
    private boolean showNametagIcons;
    private boolean showHudIcons;
    private boolean showGroupHud;
    private int hudIconPosX;
    private int hudIconPosY;
    private double hudIconScale;
    private String microphoneDevice;
    private String speakerDevice;
    private boolean debugLogging;
    private boolean debugLoopback;
    private final Map<String, Double> playerVolumes;

    public LegacyVoiceChatConfig() {
        this.file = new File(Loader.instance().getConfigDir(), "voicechat-legacy-1.6.4.cfg");
        this.playerVolumeFile = new File(Loader.instance().getConfigDir(), "voicechat-legacy-1.6.4-player-volumes.properties");
        this.voicePort = -1;
        this.voiceDistance = SimpleVoiceChatMod.DEFAULT_VOICE_DISTANCE;
        this.keepAliveMillis = 5000;
        this.authRetryMillis = 1000;
        this.sessionTimeoutMillis = 30000;
        this.voiceChatVolume = 1D;
        this.microphoneGain = 0D;
        this.voiceActivationThreshold = -50D;
        this.microphoneActivationType = MicrophoneActivationType.PTT;
        this.muted = false;
        this.disabled = false;
        this.hideIcons = false;
        this.showNametagIcons = true;
        this.showHudIcons = true;
        this.showGroupHud = true;
        this.hudIconPosX = 16;
        this.hudIconPosY = -16;
        this.hudIconScale = 1D;
        this.microphoneDevice = "";
        this.speakerDevice = "";
        this.debugLogging = false;
        this.debugLoopback = false;
        this.playerVolumes = new HashMap<String, Double>();
    }

    public synchronized void load() {
        Configuration configuration = new Configuration(file);
        try {
            configuration.load();
            voicePort = configuration.get(
                    CATEGORY_SERVER,
                    "port",
                    -1,
                    "UDP voice chat port. Use -1 to mirror the dedicated Minecraft server port. On integrated servers this falls back to an ephemeral port."
            ).getInt(-1);
            voiceDistance = configuration.get(
                    CATEGORY_SERVER,
                    "max_voice_distance",
                    SimpleVoiceChatMod.DEFAULT_VOICE_DISTANCE,
                    "Maximum distance in blocks at which voice can be heard."
            ).getDouble(SimpleVoiceChatMod.DEFAULT_VOICE_DISTANCE);
            sessionTimeoutMillis = Math.max(5000, configuration.get(
                    CATEGORY_SERVER,
                    "session_timeout_ms",
                    30000,
                    "How long an authenticated UDP voice session stays alive without packets."
            ).getInt(30000));
            keepAliveMillis = Math.max(1000, configuration.get(
                    CATEGORY_CLIENT,
                    "keep_alive_ms",
                    5000,
                    "How often the client sends UDP keep alive packets."
            ).getInt(5000));
            authRetryMillis = Math.max(250, configuration.get(
                    CATEGORY_CLIENT,
                    "auth_retry_ms",
                    1000,
                    "How often the client retries UDP authentication until the server responds."
            ).getInt(1000));
            voiceChatVolume = clamp(configuration.get(
                    CATEGORY_CLIENT,
                    "voice_chat_volume",
                    1D,
                    "Playback volume multiplier for all incoming voice chat."
            ).getDouble(1D), 0D, 3D);
            microphoneGain = clamp(configuration.get(
                    CATEGORY_CLIENT,
                    "microphone_gain",
                    0D,
                    "Microphone gain in dB. Higher values amplify the captured audio before Opus encoding."
            ).getDouble(0D), -40D, 24D);
            voiceActivationThreshold = clamp(configuration.get(
                    CATEGORY_CLIENT,
                    "voice_activation_threshold",
                    -50D,
                    "Voice activation threshold in dBFS. Closer to 0 means the microphone opens less often."
            ).getDouble(-50D), AudioSampleUtil.LOWEST_DB, 0D);
            microphoneActivationType = MicrophoneActivationType.fromName(configuration.get(
                    CATEGORY_CLIENT,
                    "microphone_activation_type",
                    MicrophoneActivationType.PTT.name(),
                    "How the microphone is activated. Valid values are PTT and VOICE."
            ).getString());
            muted = configuration.get(
                    CATEGORY_CLIENT,
                    "muted",
                    false,
                    "If true, the microphone does not send audio."
            ).getBoolean(false);
            disabled = configuration.get(
                    CATEGORY_CLIENT,
                    "disabled",
                    false,
                    "If true, both microphone capture and incoming playback are disabled."
            ).getBoolean(false);
            hideIcons = configuration.get(
                    CATEGORY_CLIENT,
                    "hide_icons",
                    false,
                    "If true, all in-game voice chat HUD and name tag icons are hidden."
            ).getBoolean(false);
            showNametagIcons = configuration.get(
                    CATEGORY_CLIENT,
                    "show_nametag_icons",
                    true,
                    "If true, voice indicators are rendered next to player name tags."
            ).getBoolean(true);
            showHudIcons = configuration.get(
                    CATEGORY_CLIENT,
                    "show_hud_icons",
                    true,
                    "If true, the voice chat HUD indicator is rendered on screen."
            ).getBoolean(true);
            showGroupHud = configuration.get(
                    CATEGORY_CLIENT,
                    "show_group_hud",
                    true,
                    "If true, the group voice chat HUD with player heads is rendered on screen."
            ).getBoolean(true);
            hudIconPosX = configuration.get(
                    CATEGORY_CLIENT,
                    "hud_icon_pos_x",
                    16,
                    "HUD icon X position. Negative values anchor to the right edge."
            ).getInt(16);
            hudIconPosY = configuration.get(
                    CATEGORY_CLIENT,
                    "hud_icon_pos_y",
                    -16,
                    "HUD icon Y position. Negative values anchor to the bottom edge."
            ).getInt(-16);
            hudIconScale = clamp(configuration.get(
                    CATEGORY_CLIENT,
                    "hud_icon_scale",
                    1D,
                    "Scale multiplier for the HUD voice icon."
            ).getDouble(1D), 0.5D, 4D);
            microphoneDevice = sanitizeDeviceName(configuration.get(
                    CATEGORY_CLIENT,
                    "microphone_device",
                    "",
                    "Preferred microphone device name. Empty string uses the system default device."
            ).getString());
            speakerDevice = sanitizeDeviceName(configuration.get(
                    CATEGORY_CLIENT,
                    "speaker_device",
                    "",
                    "Preferred speaker device name. Empty string uses the system default device."
            ).getString());
            debugLogging = configuration.get(
                    CATEGORY_DEBUG,
                    "debug_logging",
                    false,
                    "Enables extra voice chat diagnostics in the log."
            ).getBoolean(false);
            debugLoopback = configuration.get(
                    CATEGORY_DEBUG,
                    "debug_loopback",
                    false,
                    "If true, the server also sends your own voice packets back to you. Useful for single-client testing."
            ).getBoolean(false);
        } finally {
            if (configuration.hasChanged()) {
                configuration.save();
            }
        }
        loadPlayerVolumes();
    }

    public synchronized void save() {
        Configuration configuration = new Configuration(file);
        configuration.get(
                CATEGORY_SERVER,
                "port",
                -1,
                "UDP voice chat port. Use -1 to mirror the dedicated Minecraft server port. On integrated servers this falls back to an ephemeral port."
        ).set(voicePort);
        configuration.get(
                CATEGORY_SERVER,
                "max_voice_distance",
                SimpleVoiceChatMod.DEFAULT_VOICE_DISTANCE,
                "Maximum distance in blocks at which voice can be heard."
        ).set(voiceDistance);
        configuration.get(
                CATEGORY_SERVER,
                "session_timeout_ms",
                30000,
                "How long an authenticated UDP voice session stays alive without packets."
        ).set(sessionTimeoutMillis);
        configuration.get(
                CATEGORY_CLIENT,
                "keep_alive_ms",
                5000,
                "How often the client sends UDP keep alive packets."
        ).set(keepAliveMillis);
        configuration.get(
                CATEGORY_CLIENT,
                "auth_retry_ms",
                1000,
                "How often the client retries UDP authentication until the server responds."
        ).set(authRetryMillis);
        configuration.get(
                CATEGORY_CLIENT,
                "voice_chat_volume",
                1D,
                "Playback volume multiplier for all incoming voice chat."
        ).set(voiceChatVolume);
        configuration.get(
                CATEGORY_CLIENT,
                "microphone_gain",
                0D,
                "Microphone gain in dB. Higher values amplify the captured audio before Opus encoding."
        ).set(microphoneGain);
        configuration.get(
                CATEGORY_CLIENT,
                "voice_activation_threshold",
                -50D,
                "Voice activation threshold in dBFS. Closer to 0 means the microphone opens less often."
        ).set(voiceActivationThreshold);
        configuration.get(
                CATEGORY_CLIENT,
                "microphone_activation_type",
                MicrophoneActivationType.PTT.name(),
                "How the microphone is activated. Valid values are PTT and VOICE."
        ).set(microphoneActivationType.name());
        configuration.get(
                CATEGORY_CLIENT,
                "muted",
                false,
                "If true, the microphone does not send audio."
        ).set(muted);
        configuration.get(
                CATEGORY_CLIENT,
                "disabled",
                false,
                "If true, both microphone capture and incoming playback are disabled."
        ).set(disabled);
        configuration.get(
                CATEGORY_CLIENT,
                "hide_icons",
                false,
                "If true, all in-game voice chat HUD and name tag icons are hidden."
        ).set(hideIcons);
        configuration.get(
                CATEGORY_CLIENT,
                "show_nametag_icons",
                true,
                "If true, voice indicators are rendered next to player name tags."
        ).set(showNametagIcons);
        configuration.get(
                CATEGORY_CLIENT,
                "show_hud_icons",
                true,
                "If true, the voice chat HUD indicator is rendered on screen."
        ).set(showHudIcons);
        configuration.get(
                CATEGORY_CLIENT,
                "show_group_hud",
                true,
                "If true, the group voice chat HUD with player heads is rendered on screen."
        ).set(showGroupHud);
        configuration.get(
                CATEGORY_CLIENT,
                "hud_icon_pos_x",
                16,
                "HUD icon X position. Negative values anchor to the right edge."
        ).set(hudIconPosX);
        configuration.get(
                CATEGORY_CLIENT,
                "hud_icon_pos_y",
                -16,
                "HUD icon Y position. Negative values anchor to the bottom edge."
        ).set(hudIconPosY);
        configuration.get(
                CATEGORY_CLIENT,
                "hud_icon_scale",
                1D,
                "Scale multiplier for the HUD voice icon."
        ).set(hudIconScale);
        configuration.get(
                CATEGORY_CLIENT,
                "microphone_device",
                "",
                "Preferred microphone device name. Empty string uses the system default device."
        ).set(microphoneDevice == null ? "" : microphoneDevice);
        configuration.get(
                CATEGORY_CLIENT,
                "speaker_device",
                "",
                "Preferred speaker device name. Empty string uses the system default device."
        ).set(speakerDevice == null ? "" : speakerDevice);
        configuration.get(
                CATEGORY_DEBUG,
                "debug_logging",
                false,
                "Enables extra voice chat diagnostics in the log."
        ).set(debugLogging);
        configuration.get(
                CATEGORY_DEBUG,
                "debug_loopback",
                false,
                "If true, the server also sends your own voice packets back to you. Useful for single-client testing."
        ).set(debugLoopback);
        configuration.save();
        savePlayerVolumes();
    }

    public synchronized int getVoicePort() {
        return voicePort;
    }

    public synchronized double getVoiceDistance() {
        return voiceDistance;
    }

    public synchronized int getKeepAliveMillis() {
        return keepAliveMillis;
    }

    public synchronized int getAuthRetryMillis() {
        return authRetryMillis;
    }

    public synchronized int getSessionTimeoutMillis() {
        return sessionTimeoutMillis;
    }

    public synchronized double getVoiceChatVolume() {
        return voiceChatVolume;
    }

    public synchronized void setVoiceChatVolume(double voiceChatVolume) {
        this.voiceChatVolume = clamp(voiceChatVolume, 0D, 3D);
        save();
    }

    public synchronized double getMicrophoneGain() {
        return microphoneGain;
    }

    public synchronized void setMicrophoneGain(double microphoneGain) {
        this.microphoneGain = clamp(microphoneGain, -40D, 24D);
        save();
    }

    public synchronized double getVoiceActivationThreshold() {
        return voiceActivationThreshold;
    }

    public synchronized void setVoiceActivationThreshold(double voiceActivationThreshold) {
        this.voiceActivationThreshold = clamp(voiceActivationThreshold, AudioSampleUtil.LOWEST_DB, 0D);
        save();
    }

    public synchronized MicrophoneActivationType getMicrophoneActivationType() {
        return microphoneActivationType;
    }

    public synchronized void setMicrophoneActivationType(MicrophoneActivationType microphoneActivationType) {
        if (microphoneActivationType == null) {
            microphoneActivationType = MicrophoneActivationType.PTT;
        }
        this.microphoneActivationType = microphoneActivationType;
        save();
    }

    public synchronized boolean isMuted() {
        return muted;
    }

    public synchronized void setMuted(boolean muted) {
        this.muted = muted;
        save();
    }

    public synchronized boolean isDisabled() {
        return disabled;
    }

    public synchronized void setDisabled(boolean disabled) {
        this.disabled = disabled;
        save();
    }

    public synchronized boolean isHideIcons() {
        return hideIcons;
    }

    public synchronized void setHideIcons(boolean hideIcons) {
        this.hideIcons = hideIcons;
        save();
    }

    public synchronized boolean isShowNametagIcons() {
        return showNametagIcons;
    }

    public synchronized void setShowNametagIcons(boolean showNametagIcons) {
        this.showNametagIcons = showNametagIcons;
        save();
    }

    public synchronized boolean isShowHudIcons() {
        return showHudIcons;
    }

    public synchronized void setShowHudIcons(boolean showHudIcons) {
        this.showHudIcons = showHudIcons;
        save();
    }

    public synchronized boolean isShowGroupHud() {
        return showGroupHud;
    }

    public synchronized void setShowGroupHud(boolean showGroupHud) {
        this.showGroupHud = showGroupHud;
        save();
    }

    public synchronized int getHudIconPosX() {
        return hudIconPosX;
    }

    public synchronized int getHudIconPosY() {
        return hudIconPosY;
    }

    public synchronized double getHudIconScale() {
        return hudIconScale;
    }

    public synchronized boolean isDebugLoggingEnabled() {
        return debugLogging;
    }

    public synchronized String getMicrophoneDevice() {
        return microphoneDevice;
    }

    public synchronized void setMicrophoneDevice(String microphoneDevice) {
        this.microphoneDevice = sanitizeDeviceName(microphoneDevice);
        save();
    }

    public synchronized String getSpeakerDevice() {
        return speakerDevice;
    }

    public synchronized void setSpeakerDevice(String speakerDevice) {
        this.speakerDevice = sanitizeDeviceName(speakerDevice);
        save();
    }

    public synchronized boolean isDebugLoopbackEnabled() {
        return debugLoopback;
    }

    public File getFile() {
        return file;
    }

    public synchronized double getPlayerVolume(UUID playerId) {
        if (playerId == null) {
            return 1D;
        }
        Double value = playerVolumes.get(playerId.toString());
        return value == null ? 1D : clamp(value.doubleValue(), 0D, 3D);
    }

    public synchronized void setPlayerVolume(UUID playerId, double volume) {
        if (playerId == null) {
            return;
        }
        double clamped = clamp(volume, 0D, 3D);
        if (Math.abs(clamped - 1D) < 0.0001D) {
            playerVolumes.remove(playerId.toString());
        } else {
            playerVolumes.put(playerId.toString(), Double.valueOf(clamped));
        }
        savePlayerVolumes();
    }

    private void loadPlayerVolumes() {
        playerVolumes.clear();
        if (!playerVolumeFile.exists()) {
            return;
        }

        Properties properties = new Properties();
        FileInputStream input = null;
        try {
            input = new FileInputStream(playerVolumeFile);
            properties.load(input);
            for (Map.Entry<Object, Object> entry : properties.entrySet()) {
                String key = entry.getKey().toString().trim();
                String value = entry.getValue().toString().trim();
                try {
                    UUID.fromString(key);
                    playerVolumes.put(key, Double.valueOf(clamp(Double.parseDouble(value), 0D, 3D)));
                } catch (Exception ignored) {
                }
            }
        } catch (IOException e) {
            SimpleVoiceChatMod.logWarning("Failed to load player voice volumes from %s", playerVolumeFile.getAbsolutePath());
        } finally {
            if (input != null) {
                try {
                    input.close();
                } catch (IOException ignored) {
                }
            }
        }
    }

    private synchronized void savePlayerVolumes() {
        Properties properties = new Properties();
        for (Map.Entry<String, Double> entry : playerVolumes.entrySet()) {
            properties.setProperty(entry.getKey(), Double.toString(entry.getValue().doubleValue()));
        }

        FileOutputStream output = null;
        try {
            if (playerVolumeFile.getParentFile() != null) {
                playerVolumeFile.getParentFile().mkdirs();
            }
            output = new FileOutputStream(playerVolumeFile);
            properties.store(output, "Simple Voice Chat 1.6.4 player volumes");
        } catch (IOException e) {
            SimpleVoiceChatMod.logWarning("Failed to save player voice volumes to %s", playerVolumeFile.getAbsolutePath());
        } finally {
            if (output != null) {
                try {
                    output.close();
                } catch (IOException ignored) {
                }
            }
        }
    }

    private static double clamp(double value, double min, double max) {
        return value < min ? min : (value > max ? max : value);
    }

    private static String sanitizeDeviceName(String value) {
        if (value == null) {
            return "";
        }
        return value.trim();
    }

}
