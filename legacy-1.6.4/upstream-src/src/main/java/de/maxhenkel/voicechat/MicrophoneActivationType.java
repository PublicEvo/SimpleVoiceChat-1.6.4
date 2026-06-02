package de.maxhenkel.voicechat;

public enum MicrophoneActivationType {

    PTT("Push To Talk"),
    VOICE("Voice Activation");

    private final String displayName;

    MicrophoneActivationType(String displayName) {
        this.displayName = displayName;
    }

    public String getDisplayName() {
        return displayName;
    }

    public MicrophoneActivationType next() {
        return this == PTT ? VOICE : PTT;
    }

    public static MicrophoneActivationType fromName(String name) {
        if (name == null) {
            return PTT;
        }
        for (MicrophoneActivationType type : values()) {
            if (type.name().equalsIgnoreCase(name)) {
                return type;
            }
        }
        return PTT;
    }

}
