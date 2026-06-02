package de.maxhenkel.voicechat;

import java.io.IOException;
import java.util.UUID;

class LegacyPlayerState {

    private UUID uuid;
    private String name;
    private boolean disabled;
    private boolean disconnected;
    private UUID groupId;

    LegacyPlayerState(UUID uuid, String name, boolean disabled, boolean disconnected) {
        this.uuid = uuid;
        this.name = name;
        this.disabled = disabled;
        this.disconnected = disconnected;
    }

    UUID getUuid() {
        return uuid;
    }

    String getName() {
        return name;
    }

    boolean isDisabled() {
        return disabled;
    }

    boolean isDisconnected() {
        return disconnected;
    }

    UUID getGroupId() {
        return groupId;
    }

    boolean hasGroup() {
        return groupId != null;
    }

    void setGroupId(UUID groupId) {
        this.groupId = groupId;
    }

    static LegacyPlayerState fromBytes(LegacyByteBuf buffer) throws IOException {
        boolean disabled = buffer.readBoolean();
        boolean disconnected = buffer.readBoolean();
        UUID uuid = buffer.readUUID();
        String name = buffer.readUtf(32767);
        LegacyPlayerState state = new LegacyPlayerState(uuid, name, disabled, disconnected);
        if (buffer.readBoolean()) {
            state.setGroupId(buffer.readUUID());
        }
        return state;
    }

}

class LegacyClientGroup {

    private final UUID id;
    private final String name;
    private final boolean hasPassword;
    private final boolean persistent;
    private final boolean hidden;
    private final LegacyGroupType type;

    LegacyClientGroup(UUID id, String name, boolean hasPassword, boolean persistent, boolean hidden, LegacyGroupType type) {
        this.id = id;
        this.name = name;
        this.hasPassword = hasPassword;
        this.persistent = persistent;
        this.hidden = hidden;
        this.type = type;
    }

    UUID getId() {
        return id;
    }

    String getName() {
        return name;
    }

    boolean hasPassword() {
        return hasPassword;
    }

    boolean isPersistent() {
        return persistent;
    }

    boolean isHidden() {
        return hidden;
    }

    LegacyGroupType getType() {
        return type;
    }

    static LegacyClientGroup fromBytes(LegacyByteBuf buffer) throws IOException {
        return new LegacyClientGroup(
                buffer.readUUID(),
                buffer.readUtf(512),
                buffer.readBoolean(),
                buffer.readBoolean(),
                buffer.readBoolean(),
                LegacyGroupType.fromWire(buffer.readShort())
        );
    }

}

enum LegacyGroupType {

    NORMAL((short) 0, "Normal"),
    OPEN((short) 1, "Open"),
    ISOLATED((short) 2, "Isolated");

    private final short wireValue;
    private final String displayName;

    LegacyGroupType(short wireValue, String displayName) {
        this.wireValue = wireValue;
        this.displayName = displayName;
    }

    short getWireValue() {
        return wireValue;
    }

    String getDisplayName() {
        return displayName;
    }

    LegacyGroupType next() {
        if (this == NORMAL) {
            return OPEN;
        }
        if (this == OPEN) {
            return ISOLATED;
        }
        return NORMAL;
    }

    static LegacyGroupType fromWire(short value) {
        if (value == 1) {
            return OPEN;
        }
        if (value == 2) {
            return ISOLATED;
        }
        return NORMAL;
    }

}

class LegacyAudioDevice {

    private final String name;
    private final String description;
    private final boolean selected;
    private final boolean defaultDevice;

    LegacyAudioDevice(String name, String description, boolean selected, boolean defaultDevice) {
        this.name = name;
        this.description = description;
        this.selected = selected;
        this.defaultDevice = defaultDevice;
    }

    String getName() {
        return name;
    }

    String getDescription() {
        return description;
    }

    boolean isSelected() {
        return selected;
    }

    boolean isDefaultDevice() {
        return defaultDevice;
    }

}
