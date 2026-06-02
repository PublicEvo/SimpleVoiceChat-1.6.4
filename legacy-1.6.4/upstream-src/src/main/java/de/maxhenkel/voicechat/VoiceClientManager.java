package de.maxhenkel.voicechat;

import cpw.mods.fml.client.registry.KeyBindingRegistry;
import cpw.mods.fml.common.ITickHandler;
import cpw.mods.fml.common.TickType;
import cpw.mods.fml.common.network.PacketDispatcher;
import cpw.mods.fml.common.registry.TickRegistry;
import cpw.mods.fml.relauncher.Side;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityClientPlayerMP;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.network.INetworkManager;
import io.github.jaredmdobson.OpusApplication;
import io.github.jaredmdobson.OpusDecoder;
import io.github.jaredmdobson.OpusEncoder;
import org.lwjgl.input.Keyboard;

import javax.crypto.BadPaddingException;
import javax.crypto.IllegalBlockSizeException;
import javax.crypto.NoSuchPaddingException;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.Mixer;
import javax.sound.sampled.SourceDataLine;
import javax.sound.sampled.TargetDataLine;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.Charset;
import java.security.InvalidAlgorithmParameterException;
import java.security.InvalidKeyException;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

public class VoiceClientManager {

    private static final long SECRET_REQUEST_RETRY_MILLIS = 5000L;
    private static final long TALKING_TIMEOUT_MILLIS = 750L;
    static final UUID OTHER_VOLUME_ID = new UUID(0L, 0L);

    private final Map<UUID, PlaybackChannel> playbackChannels;
    private final Map<UUID, Long> recentTalkers;
    private final Map<UUID, LegacyPlayerState> playerStates;
    private final Map<UUID, LegacyClientGroup> groups;
    private PushToTalkKeyHandler keyHandler;
    private ModernVoiceConnection connection;
    private MicrophoneCaptureThread microphone;
    private INetworkManager minecraftNetworkManager;
    private ModernInitializationData initializationData;
    private boolean receivedRemoteStateData;
    private boolean waitingForSecret;
    private long lastSecretRequestTime;
    private boolean localTalking;
    private long lastLocalTalkingTime;
    private UUID currentGroupId;

    public VoiceClientManager() {
        playbackChannels = new HashMap<UUID, PlaybackChannel>();
        recentTalkers = new HashMap<UUID, Long>();
        playerStates = new HashMap<UUID, LegacyPlayerState>();
        groups = new HashMap<UUID, LegacyClientGroup>();
        minecraftNetworkManager = null;
        initializationData = null;
        receivedRemoteStateData = false;
        waitingForSecret = false;
        lastSecretRequestTime = 0L;
        localTalking = false;
        lastLocalTalkingTime = 0L;
        currentGroupId = null;
    }

    public void init() {
        keyHandler = new PushToTalkKeyHandler();
        KeyBindingRegistry.registerKeyBinding(keyHandler);
        TickRegistry.registerTickHandler(new ClientVoiceTickHandler(this), Side.CLIENT);
    }

    public synchronized void onMinecraftLogin(INetworkManager manager) {
        closeConnection();
        closePlaybackChannels();
        recentTalkers.clear();
        localTalking = false;
        lastLocalTalkingTime = 0L;
        clearRemoteState();
        minecraftNetworkManager = manager;
        waitingForSecret = true;
        lastSecretRequestTime = 0L;
        registerControlChannels();
        requestSecretIfDue(true);
    }

    public synchronized void onMinecraftDisconnect() {
        minecraftNetworkManager = null;
        initializationData = null;
        waitingForSecret = false;
        lastSecretRequestTime = 0L;
        recentTalkers.clear();
        localTalking = false;
        lastLocalTalkingTime = 0L;
        clearRemoteState();
        closeConnection();
        closePlaybackChannels();
    }

    public synchronized void handleSecret(INetworkManager manager, byte[] payload) {
        closeConnection();
        minecraftNetworkManager = manager;
        waitingForSecret = false;
        SimpleVoiceChatMod.logDebug("Received modern voice chat secret payload (%d bytes)", Integer.valueOf(payload.length));

        String fallbackHost = resolveServerHost(manager);
        ModernInitializationData data;
        try {
            data = ModernInitializationData.fromSecretPacket(payload, fallbackHost);
        } catch (Exception e) {
            SimpleVoiceChatMod.log(Level.WARNING, e, "Failed to parse modern secret packet");
            return;
        }

        SimpleVoiceChatMod.logInfo(
                "Received modern voice chat secret for %s:%d (codec=%s, keepAlive=%dms, distance=%.1f)",
                data.getServerHost(),
                data.getServerPort(),
                data.getCodec().name(),
                data.getKeepAliveMillis(),
                data.getVoiceDistance()
        );

        initializationData = data;
        connection = new ModernVoiceConnection(this, data);
        connection.start();

        microphone = new MicrophoneCaptureThread(this, connection);
        microphone.start();
    }

    public synchronized void handleControlPacket(INetworkManager manager, String channel, byte[] payload) {
        if (channel == null) {
            return;
        }
        try {
            if (SimpleVoiceChatMod.PLAYER_STATE_CHANNEL.equals(channel)) {
                handlePlayerStatePacket(payload);
            } else if (SimpleVoiceChatMod.PLAYER_STATES_CHANNEL.equals(channel)) {
                handlePlayerStatesPacket(payload);
            } else if (SimpleVoiceChatMod.REMOVE_PLAYER_STATE_CHANNEL.equals(channel)) {
                handleRemovePlayerStatePacket(payload);
            } else if (SimpleVoiceChatMod.ADD_GROUP_CHANNEL.equals(channel)) {
                handleAddGroupPacket(payload);
            } else if (SimpleVoiceChatMod.REMOVE_GROUP_CHANNEL.equals(channel)) {
                handleRemoveGroupPacket(payload);
            } else if (SimpleVoiceChatMod.JOINED_GROUP_CHANNEL.equals(channel)) {
                handleJoinedGroupPacket(payload);
            }
        } catch (Exception e) {
            SimpleVoiceChatMod.log(Level.WARNING, e, "Failed to handle control packet on channel %s", channel);
        }
    }

    public synchronized boolean isPushToTalkDown() {
        return keyHandler != null && keyHandler.isDown();
    }

    synchronized void tickClient() {
        cleanupRecentTalkers();
        if (!waitingForSecret) {
            return;
        }
        Minecraft minecraft = Minecraft.getMinecraft();
        if (minecraft == null || minecraft.theWorld == null || minecraft.thePlayer == null) {
            return;
        }
        requestSecretIfDue(false);
    }

    synchronized void handleSoundFrame(IncomingSoundFrame frame) {
        if (frame.senderId != null && frame.data.length > 0) {
            recentTalkers.put(frame.senderId, Long.valueOf(System.currentTimeMillis()));
        }
        if (isVoiceDisabled()) {
            return;
        }
        PlaybackChannel channel = playbackChannels.get(frame.channelId);
        if (channel == null) {
            channel = new PlaybackChannel(this, frame.channelId, frame.senderId);
            playbackChannels.put(frame.channelId, channel);
            SimpleVoiceChatMod.logDebug("Opening playback channel %s for sender %s", frame.channelId, frame.senderId);
            channel.start();
        }
        channel.enqueue(frame);
        cleanupClosedChannels();
    }

    synchronized void onConnectionClosed(ModernVoiceConnection closedConnection) {
        if (connection != closedConnection) {
            return;
        }
        closeConnection();
        if (minecraftNetworkManager != null) {
            waitingForSecret = true;
            lastSecretRequestTime = 0L;
            SimpleVoiceChatMod.logInfo("Modern voice UDP connection closed, requesting a fresh secret");
            requestSecretIfDue(true);
        }
    }

    synchronized EntityClientPlayerMP getPlayer() {
        return Minecraft.getMinecraft().thePlayer;
    }

    public synchronized boolean isWaitingForSecret() {
        return waitingForSecret;
    }

    public synchronized boolean isVoiceConnecting() {
        return connection != null && !connection.isReady();
    }

    public synchronized boolean isVoiceReady() {
        return connection != null && connection.isReady();
    }

    public synchronized boolean isLocalTalking() {
        if (!localTalking) {
            return false;
        }
        return System.currentTimeMillis() - lastLocalTalkingTime < TALKING_TIMEOUT_MILLIS;
    }

    public synchronized boolean isPlayerTalking(UUID playerId) {
        if (playerId == null) {
            return false;
        }
        if (isOwnPlayerId(playerId)) {
            return isLocalTalking();
        }
        Long lastTalkTime = recentTalkers.get(playerId);
        return lastTalkTime != null && System.currentTimeMillis() - lastTalkTime.longValue() < TALKING_TIMEOUT_MILLIS;
    }

    public synchronized boolean isVoiceDisabled() {
        LegacyVoiceChatConfig config = SimpleVoiceChatMod.getConfig();
        return config != null && config.isDisabled();
    }

    public synchronized boolean isMicrophoneMuted() {
        LegacyVoiceChatConfig config = SimpleVoiceChatMod.getConfig();
        return config != null && config.isMuted();
    }

    public synchronized boolean isHideIcons() {
        LegacyVoiceChatConfig config = SimpleVoiceChatMod.getConfig();
        return config != null && config.isHideIcons();
    }

    public synchronized boolean isShowHudIcons() {
        LegacyVoiceChatConfig config = SimpleVoiceChatMod.getConfig();
        return config == null || config.isShowHudIcons();
    }

    public synchronized boolean isShowGroupHud() {
        LegacyVoiceChatConfig config = SimpleVoiceChatMod.getConfig();
        return config == null || config.isShowGroupHud();
    }

    public synchronized boolean isShowNametagIcons() {
        LegacyVoiceChatConfig config = SimpleVoiceChatMod.getConfig();
        return config == null || config.isShowNametagIcons();
    }

    public synchronized double getVoiceChatVolume() {
        LegacyVoiceChatConfig config = SimpleVoiceChatMod.getConfig();
        return config == null ? 1D : config.getVoiceChatVolume();
    }

    public synchronized void setVoiceChatVolume(double volume) {
        LegacyVoiceChatConfig config = SimpleVoiceChatMod.getConfig();
        if (config != null) {
            config.setVoiceChatVolume(volume);
        }
    }

    public synchronized double getMicrophoneGain() {
        LegacyVoiceChatConfig config = SimpleVoiceChatMod.getConfig();
        return config == null ? 0D : config.getMicrophoneGain();
    }

    public synchronized void setMicrophoneGain(double gain) {
        LegacyVoiceChatConfig config = SimpleVoiceChatMod.getConfig();
        if (config != null) {
            config.setMicrophoneGain(gain);
        }
    }

    public synchronized double getVoiceActivationThreshold() {
        LegacyVoiceChatConfig config = SimpleVoiceChatMod.getConfig();
        return config == null ? -50D : config.getVoiceActivationThreshold();
    }

    public synchronized void setVoiceActivationThreshold(double threshold) {
        LegacyVoiceChatConfig config = SimpleVoiceChatMod.getConfig();
        if (config != null) {
            config.setVoiceActivationThreshold(threshold);
        }
    }

    public synchronized MicrophoneActivationType getMicrophoneActivationType() {
        LegacyVoiceChatConfig config = SimpleVoiceChatMod.getConfig();
        return config == null ? MicrophoneActivationType.PTT : config.getMicrophoneActivationType();
    }

    public synchronized void cycleMicrophoneActivationType() {
        LegacyVoiceChatConfig config = SimpleVoiceChatMod.getConfig();
        if (config != null) {
            config.setMicrophoneActivationType(config.getMicrophoneActivationType().next());
        }
    }

    public synchronized void setMicrophoneMuted(boolean muted) {
        LegacyVoiceChatConfig config = SimpleVoiceChatMod.getConfig();
        if (config != null) {
            config.setMuted(muted);
        }
    }

    public synchronized void setVoiceDisabled(boolean disabled) {
        LegacyVoiceChatConfig config = SimpleVoiceChatMod.getConfig();
        if (config != null) {
            config.setDisabled(disabled);
        }
        syncOwnState();
    }

    public synchronized void setHideIcons(boolean hideIcons) {
        LegacyVoiceChatConfig config = SimpleVoiceChatMod.getConfig();
        if (config != null) {
            config.setHideIcons(hideIcons);
        }
    }

    public synchronized void setShowHudIcons(boolean showHudIcons) {
        LegacyVoiceChatConfig config = SimpleVoiceChatMod.getConfig();
        if (config != null) {
            config.setShowHudIcons(showHudIcons);
        }
    }

    public synchronized void setShowGroupHud(boolean showGroupHud) {
        LegacyVoiceChatConfig config = SimpleVoiceChatMod.getConfig();
        if (config != null) {
            config.setShowGroupHud(showGroupHud);
        }
    }

    public synchronized void setShowNametagIcons(boolean showNametagIcons) {
        LegacyVoiceChatConfig config = SimpleVoiceChatMod.getConfig();
        if (config != null) {
            config.setShowNametagIcons(showNametagIcons);
        }
    }

    public synchronized int getHudIconPosX() {
        LegacyVoiceChatConfig config = SimpleVoiceChatMod.getConfig();
        return config == null ? 16 : config.getHudIconPosX();
    }

    public synchronized int getHudIconPosY() {
        LegacyVoiceChatConfig config = SimpleVoiceChatMod.getConfig();
        return config == null ? -16 : config.getHudIconPosY();
    }

    public synchronized double getHudIconScale() {
        LegacyVoiceChatConfig config = SimpleVoiceChatMod.getConfig();
        return config == null ? 1D : config.getHudIconScale();
    }

    public synchronized double getPlayerVolume(UUID playerId) {
        LegacyVoiceChatConfig config = SimpleVoiceChatMod.getConfig();
        return config == null ? 1D : config.getPlayerVolume(playerId);
    }

    public synchronized void setPlayerVolume(UUID playerId, double volume) {
        LegacyVoiceChatConfig config = SimpleVoiceChatMod.getConfig();
        if (config != null) {
            config.setPlayerVolume(playerId, volume);
        }
    }

    public synchronized double getOtherPlayerVolume() {
        return getPlayerVolume(OTHER_VOLUME_ID);
    }

    public synchronized void setOtherPlayerVolume(double volume) {
        setPlayerVolume(OTHER_VOLUME_ID, volume);
    }

    public synchronized String getSelectedMicrophone() {
        LegacyVoiceChatConfig config = SimpleVoiceChatMod.getConfig();
        return config == null ? "" : config.getMicrophoneDevice();
    }

    public synchronized void setSelectedMicrophone(String microphoneName) {
        LegacyVoiceChatConfig config = SimpleVoiceChatMod.getConfig();
        if (config != null) {
            config.setMicrophoneDevice(microphoneName);
        }
        restartMicrophoneCapture();
    }

    public synchronized String getSelectedSpeaker() {
        LegacyVoiceChatConfig config = SimpleVoiceChatMod.getConfig();
        return config == null ? "" : config.getSpeakerDevice();
    }

    public synchronized void setSelectedSpeaker(String speakerName) {
        LegacyVoiceChatConfig config = SimpleVoiceChatMod.getConfig();
        if (config != null) {
            config.setSpeakerDevice(speakerName);
        }
        closePlaybackChannels();
    }

    public synchronized List<LegacyAudioDevice> getAvailableMicrophones() {
        return getAudioDevices(TargetDataLine.class, new AudioFormat((float) SimpleVoiceChatMod.SAMPLE_RATE, 16, 1, true, false), getSelectedMicrophone());
    }

    public synchronized List<LegacyAudioDevice> getAvailableSpeakers() {
        return getAudioDevices(SourceDataLine.class, new AudioFormat((float) SimpleVoiceChatMod.SAMPLE_RATE, 16, 2, true, false), getSelectedSpeaker());
    }

    public synchronized boolean areGroupsSupported() {
        return initializationData != null && initializationData.groupsEnabled();
    }

    public synchronized UUID getOwnPlayerId() {
        if (initializationData != null) {
            return initializationData.getPlayerUUID();
        }
        EntityClientPlayerMP player = getPlayer();
        return player == null ? null : player.getPersistentID();
    }

    public synchronized boolean isOwnPlayerId(UUID playerId) {
        UUID own = getOwnPlayerId();
        return own != null && own.equals(playerId);
    }

    public synchronized List<LegacyPlayerState> getPlayerStates(boolean includeSelf) {
        List<LegacyPlayerState> states = new ArrayList<LegacyPlayerState>(playerStates.values());
        UUID own = getOwnPlayerId();
        if (!includeSelf && own != null) {
            Iterator<LegacyPlayerState> iterator = states.iterator();
            while (iterator.hasNext()) {
                if (own.equals(iterator.next().getUuid())) {
                    iterator.remove();
                }
            }
        }
        Collections.sort(states, new Comparator<LegacyPlayerState>() {
            @Override
            public int compare(LegacyPlayerState a, LegacyPlayerState b) {
                return a.getName().compareToIgnoreCase(b.getName());
            }
        });
        return states;
    }

    public synchronized LegacyPlayerState getPlayerState(UUID playerId) {
        return playerStates.get(playerId);
    }

    public synchronized boolean hasRemoteStateData() {
        return receivedRemoteStateData;
    }

    public synchronized LegacyPlayerState resolvePlayerState(EntityPlayer player) {
        if (player == null) {
            return null;
        }
        LegacyPlayerState state = findPlayerStateByName(player.username);
        if (state != null) {
            return state;
        }
        return playerStates.get(player.getPersistentID());
    }

    public synchronized boolean isPlayerDisabled(UUID playerId) {
        LegacyPlayerState state = playerStates.get(playerId);
        return state != null && state.isDisabled();
    }

    public synchronized boolean isPlayerDisconnected(UUID playerId) {
        LegacyPlayerState state = playerStates.get(playerId);
        return state != null && state.isDisconnected();
    }

    public synchronized UUID getPlayerGroupId(UUID playerId) {
        LegacyPlayerState state = playerStates.get(playerId);
        return state == null ? null : state.getGroupId();
    }

    public synchronized UUID resolvePlayerId(EntityPlayer player) {
        LegacyPlayerState state = resolvePlayerState(player);
        if (state != null) {
            return state.getUuid();
        }
        return player == null ? null : player.getPersistentID();
    }

    public synchronized List<LegacyClientGroup> getGroups() {
        List<LegacyClientGroup> list = new ArrayList<LegacyClientGroup>(groups.values());
        Collections.sort(list, new Comparator<LegacyClientGroup>() {
            @Override
            public int compare(LegacyClientGroup a, LegacyClientGroup b) {
                return a.getName().compareToIgnoreCase(b.getName());
            }
        });
        return list;
    }

    public synchronized LegacyClientGroup getGroup(UUID groupId) {
        return groupId == null ? null : groups.get(groupId);
    }

    public synchronized UUID getCurrentGroupId() {
        return currentGroupId;
    }

    public synchronized LegacyClientGroup getCurrentGroup() {
        return currentGroupId == null ? null : groups.get(currentGroupId);
    }

    public synchronized List<LegacyPlayerState> getCurrentGroupMembers(boolean includeSelf) {
        List<LegacyPlayerState> members = new ArrayList<LegacyPlayerState>();
        if (currentGroupId == null) {
            return members;
        }
        List<LegacyPlayerState> states = getPlayerStates(includeSelf);
        for (int i = 0; i < states.size(); i++) {
            LegacyPlayerState state = states.get(i);
            if (state.hasGroup() && currentGroupId.equals(state.getGroupId())) {
                members.add(state);
            }
        }
        return members;
    }

    public synchronized void joinGroup(UUID groupId, String password) {
        if (groupId == null || minecraftNetworkManager == null) {
            return;
        }
        PacketDispatcher.sendPacketToServer(PacketDispatcher.getPacket(SimpleVoiceChatMod.JOIN_GROUP_CHANNEL, SimpleVoiceChatMod.createJoinGroupPacket(groupId, password)));
    }

    public synchronized void createGroup(String name, String password, LegacyGroupType type) {
        if (minecraftNetworkManager == null) {
            return;
        }
        if (name == null || name.trim().length() == 0) {
            return;
        }
        PacketDispatcher.sendPacketToServer(PacketDispatcher.getPacket(SimpleVoiceChatMod.CREATE_GROUP_CHANNEL, SimpleVoiceChatMod.createCreateGroupPacket(name.trim(), password == null ? null : password.trim(), type)));
    }

    public synchronized void leaveGroup() {
        if (minecraftNetworkManager == null) {
            return;
        }
        PacketDispatcher.sendPacketToServer(PacketDispatcher.getPacket(SimpleVoiceChatMod.LEAVE_GROUP_CHANNEL, SimpleVoiceChatMod.createLeaveGroupPacket()));
    }

    public synchronized String getPushToTalkKeyName() {
        return keyHandler == null ? "Unbound" : keyHandler.getKeyName();
    }

    public synchronized List<EntityPlayer> getOtherPlayers() {
        List<EntityPlayer> players = new ArrayList<EntityPlayer>();
        WorldClient world = Minecraft.getMinecraft().theWorld;
        EntityClientPlayerMP self = getPlayer();
        if (world == null) {
            return players;
        }
        for (Object playerObject : world.playerEntities) {
            if (playerObject instanceof EntityPlayer) {
                EntityPlayer player = (EntityPlayer) playerObject;
                if (self != null && player.entityId == self.entityId) {
                    continue;
                }
                players.add(player);
            }
        }
        return players;
    }

    public synchronized String getConnectionStatusText() {
        if (waitingForSecret) {
            return "Waiting for secret";
        }
        if (connection == null) {
            return "Voice server disconnected";
        }
        if (connection.isReady()) {
            return "Voice connected";
        }
        if (connection.isAuthenticated()) {
            return "Checking UDP path";
        }
        return "Authenticating voice";
    }

    synchronized Entity findEntity(UUID uuid) {
        WorldClient world = Minecraft.getMinecraft().theWorld;
        if (world == null || uuid == null) {
            return null;
        }

        for (Object playerObject : world.playerEntities) {
            if (playerObject instanceof Entity) {
                Entity entity = (Entity) playerObject;
                if (uuid.equals(entity.getPersistentID())) {
                    return entity;
                }
            }
        }

        for (Object entityObject : world.loadedEntityList) {
            if (entityObject instanceof Entity) {
                Entity entity = (Entity) entityObject;
                if (uuid.equals(entity.getPersistentID())) {
                    return entity;
                }
            }
        }

        LegacyPlayerState state = playerStates.get(uuid);
        if (state != null) {
            for (Object playerObject : world.playerEntities) {
                if (playerObject instanceof EntityPlayer) {
                    EntityPlayer player = (EntityPlayer) playerObject;
                    if (sameName(player.username, state.getName())) {
                        return player;
                    }
                }
            }
        }

        return null;
    }

    private synchronized void closeConnection() {
        if (microphone != null) {
            microphone.closeThread();
            microphone = null;
        }

        if (connection != null) {
            connection.closeConnection();
            connection = null;
        }
    }

    private synchronized void closePlaybackChannels() {
        for (PlaybackChannel channel : playbackChannels.values()) {
            channel.closeChannel();
        }
        playbackChannels.clear();
    }

    private synchronized void cleanupClosedChannels() {
        Iterator<Map.Entry<UUID, PlaybackChannel>> iterator = playbackChannels.entrySet().iterator();
        while (iterator.hasNext()) {
            if (iterator.next().getValue().isClosed()) {
                iterator.remove();
            }
        }
    }

    synchronized void markLocalTalking() {
        localTalking = true;
        lastLocalTalkingTime = System.currentTimeMillis();
    }

    synchronized void markLocalStopped() {
        localTalking = false;
    }

    private synchronized void cleanupRecentTalkers() {
        long now = System.currentTimeMillis();
        Iterator<Map.Entry<UUID, Long>> iterator = recentTalkers.entrySet().iterator();
        while (iterator.hasNext()) {
            if (now - iterator.next().getValue().longValue() > TALKING_TIMEOUT_MILLIS * 4L) {
                iterator.remove();
            }
        }
    }

    synchronized double getPlaybackGain(UUID senderId) {
        if (isVoiceDisabled()) {
            return 0D;
        }
        double gain = getVoiceChatVolume() * getOtherPlayerVolume();
        if (senderId != null && !OTHER_VOLUME_ID.equals(senderId)) {
            gain *= getPlayerVolume(senderId);
        }
        return gain;
    }

    private String resolveServerHost(INetworkManager manager) {
        SocketAddress address = manager.getSocketAddress();
        if (address instanceof InetSocketAddress) {
            InetSocketAddress inet = (InetSocketAddress) address;
            InetAddress resolved = inet.getAddress();
            if (resolved != null) {
                return resolved.getHostAddress();
            }
            return inet.getHostName();
        }
        return "127.0.0.1";
    }

    private void requestSecretIfDue(boolean initialRequest) {
        if (!waitingForSecret || minecraftNetworkManager == null) {
            return;
        }

        long now = System.currentTimeMillis();
        if (!initialRequest && now - lastSecretRequestTime < SECRET_REQUEST_RETRY_MILLIS) {
            return;
        }

        lastSecretRequestTime = now;
        if (initialRequest) {
            SimpleVoiceChatMod.logDebug("Requesting modern voice chat secret from the server");
        } else {
            SimpleVoiceChatMod.logDebug("Retrying modern voice chat secret request");
        }
        PacketDispatcher.sendPacketToServer(PacketDispatcher.getPacket(SimpleVoiceChatMod.REQUEST_SECRET_CHANNEL, SimpleVoiceChatMod.createRequestSecretPacket()));
    }

    private synchronized void handlePlayerStatePacket(byte[] payload) throws IOException {
        LegacyPlayerState state = LegacyPlayerState.fromBytes(new LegacyByteBuf(payload));
        receivedRemoteStateData = true;
        playerStates.put(state.getUuid(), state);
        SimpleVoiceChatMod.logDebug("Received player state for %s (%s), disabled=%s disconnected=%s group=%s", state.getName(), state.getUuid(), Boolean.toString(state.isDisabled()), Boolean.toString(state.isDisconnected()), state.getGroupId());
    }

    private synchronized void handlePlayerStatesPacket(byte[] payload) throws IOException {
        LegacyByteBuf buffer = new LegacyByteBuf(payload);
        int count = buffer.readInt();
        receivedRemoteStateData = true;
        playerStates.clear();
        for (int i = 0; i < count; i++) {
            LegacyPlayerState state = LegacyPlayerState.fromBytes(buffer);
            playerStates.put(state.getUuid(), state);
        }
        SimpleVoiceChatMod.logDebug("Received %d player states", Integer.valueOf(playerStates.size()));
    }

    private synchronized void handleRemovePlayerStatePacket(byte[] payload) throws IOException {
        LegacyByteBuf buffer = new LegacyByteBuf(payload);
        UUID playerId = buffer.readUUID();
        playerStates.remove(playerId);
        recentTalkers.remove(playerId);
        SimpleVoiceChatMod.logDebug("Removed player state %s", playerId);
    }

    private synchronized void handleAddGroupPacket(byte[] payload) throws IOException {
        LegacyClientGroup group = LegacyClientGroup.fromBytes(new LegacyByteBuf(payload));
        groups.put(group.getId(), group);
        SimpleVoiceChatMod.logDebug("Added group %s (%s)", group.getName(), group.getId());
    }

    private synchronized void handleRemoveGroupPacket(byte[] payload) throws IOException {
        LegacyByteBuf buffer = new LegacyByteBuf(payload);
        UUID groupId = buffer.readUUID();
        groups.remove(groupId);
        if (groupId.equals(currentGroupId)) {
            currentGroupId = null;
        }
        SimpleVoiceChatMod.logDebug("Removed group %s", groupId);
    }

    private synchronized void handleJoinedGroupPacket(byte[] payload) throws IOException {
        LegacyByteBuf buffer = new LegacyByteBuf(payload);
        UUID groupId = null;
        if (buffer.readBoolean()) {
            groupId = buffer.readUUID();
        }
        boolean wrongPassword = buffer.readBoolean();
        currentGroupId = groupId;
        SimpleVoiceChatMod.logDebug("Updated current group to %s (wrongPassword=%s)", groupId, Boolean.toString(wrongPassword));
    }

    synchronized void onConnectionValidated(ModernVoiceConnection validatedConnection) {
        if (connection != validatedConnection) {
            return;
        }
        syncOwnState();
    }

    private void syncOwnState() {
        if (minecraftNetworkManager == null) {
            return;
        }
        PacketDispatcher.sendPacketToServer(PacketDispatcher.getPacket(SimpleVoiceChatMod.UPDATE_STATE_CHANNEL, SimpleVoiceChatMod.createUpdateStatePacket(isVoiceDisabled())));
        SimpleVoiceChatMod.logDebug("Sent update_state (disabled=%s)", Boolean.toString(isVoiceDisabled()));
    }

    private void registerControlChannels() {
        PacketDispatcher.sendPacketToServer(PacketDispatcher.getPacket("REGISTER", SimpleVoiceChatMod.createRegisterPayload()));
    }

    private void clearRemoteState() {
        receivedRemoteStateData = false;
        playerStates.clear();
        groups.clear();
        currentGroupId = null;
    }

    private LegacyPlayerState findPlayerStateByName(String name) {
        if (name == null) {
            return null;
        }
        Iterator<LegacyPlayerState> iterator = playerStates.values().iterator();
        while (iterator.hasNext()) {
            LegacyPlayerState state = iterator.next();
            if (sameName(state.getName(), name)) {
                return state;
            }
        }
        return null;
    }

    private boolean sameName(String a, String b) {
        if (a == null || b == null) {
            return false;
        }
        return a.toLowerCase(Locale.ROOT).equals(b.toLowerCase(Locale.ROOT));
    }

    private void restartMicrophoneCapture() {
        if (microphone != null) {
            microphone.closeThread();
            microphone = null;
        }
        if (connection != null) {
            microphone = new MicrophoneCaptureThread(this, connection);
            microphone.start();
        }
    }

    private <T> List<LegacyAudioDevice> getAudioDevices(Class<T> lineClass, AudioFormat format, String selectedName) {
        List<LegacyAudioDevice> devices = new ArrayList<LegacyAudioDevice>();
        devices.add(new LegacyAudioDevice("System Default", "", selectedName == null || selectedName.length() == 0, true));
        Mixer.Info[] infos = AudioSystem.getMixerInfo();
        for (int i = 0; i < infos.length; i++) {
            Mixer mixer = AudioSystem.getMixer(infos[i]);
            DataLine.Info lineInfo = new DataLine.Info(lineClass, format);
            if (!mixer.isLineSupported(lineInfo)) {
                continue;
            }
            devices.add(new LegacyAudioDevice(infos[i].getName(), infos[i].getDescription(), infos[i].getName().equals(selectedName), false));
        }
        return devices;
    }

    static TargetDataLine openTargetDataLine(AudioFormat format, String deviceName) throws LineUnavailableException {
        return openDataLine(TargetDataLine.class, format, deviceName);
    }

    static SourceDataLine openSourceDataLine(AudioFormat format, String deviceName) throws LineUnavailableException {
        return openDataLine(SourceDataLine.class, format, deviceName);
    }

    private static <T> T openDataLine(Class<T> lineClass, AudioFormat format, String deviceName) throws LineUnavailableException {
        DataLine.Info info = new DataLine.Info(lineClass, format);
        if (deviceName == null || deviceName.trim().length() == 0) {
            return lineClass.cast(AudioSystem.getLine(info));
        }
        Mixer.Info[] mixers = AudioSystem.getMixerInfo();
        for (int i = 0; i < mixers.length; i++) {
            if (!mixers[i].getName().equals(deviceName)) {
                continue;
            }
            Mixer mixer = AudioSystem.getMixer(mixers[i]);
            if (!mixer.isLineSupported(info)) {
                continue;
            }
            return lineClass.cast(mixer.getLine(info));
        }
        return lineClass.cast(AudioSystem.getLine(info));
    }

}

class ClientVoiceTickHandler implements ITickHandler {

    private final VoiceClientManager manager;

    ClientVoiceTickHandler(VoiceClientManager manager) {
        this.manager = manager;
    }

    @Override
    public void tickStart(EnumSet<TickType> type, Object... tickData) {
    }

    @Override
    public void tickEnd(EnumSet<TickType> type, Object... tickData) {
        manager.tickClient();
    }

    @Override
    public EnumSet<TickType> ticks() {
        return EnumSet.of(TickType.CLIENT);
    }

    @Override
    public String getLabel() {
        return "SimpleVoiceChatClientTick";
    }

}

class ModernVoiceConnection extends Thread {

    private static final int MAGIC_BYTE = 0xFF;
    private static final int TYPE_MIC = 0x1;
    private static final int TYPE_PLAYER_SOUND = 0x2;
    private static final int TYPE_GROUP_SOUND = 0x3;
    private static final int TYPE_LOCATION_SOUND = 0x4;
    private static final int TYPE_AUTHENTICATE = 0x5;
    private static final int TYPE_AUTHENTICATE_ACK = 0x6;
    private static final int TYPE_PING = 0x7;
    private static final int TYPE_KEEP_ALIVE = 0x8;
    private static final int TYPE_CONNECTION_CHECK = 0x9;
    private static final int TYPE_CONNECTION_CHECK_ACK = 0xA;

    private final VoiceClientManager manager;
    private final ModernInitializationData data;
    private final InetSocketAddress serverAddress;
    private final DatagramSocket socket;
    private volatile boolean running;
    private volatile boolean authenticated;
    private volatile boolean validated;
    private long lastAuthenticateAttempt;
    private long lastConnectionCheckAttempt;
    private long lastServerPacket;

    ModernVoiceConnection(VoiceClientManager manager, ModernInitializationData data) {
        this.manager = manager;
        this.data = data;
        this.serverAddress = new InetSocketAddress(data.getServerHost(), data.getServerPort());
        this.running = true;
        this.authenticated = false;
        this.validated = false;
        this.lastAuthenticateAttempt = 0L;
        this.lastConnectionCheckAttempt = 0L;
        this.lastServerPacket = -1L;

        try {
            socket = new DatagramSocket();
            socket.setSoTimeout(200);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to open UDP voice socket", e);
        }

        setDaemon(true);
        setName("SimpleVoiceChatModernClient");
    }

    @Override
    public void run() {
        byte[] buffer = new byte[8192];
        try {
            while (running) {
                long now = System.currentTimeMillis();

                if (!authenticated && now - lastAuthenticateAttempt >= 1000L) {
                    sendAuthenticate();
                    lastAuthenticateAttempt = now;
                } else if (authenticated && !validated && now - lastConnectionCheckAttempt >= 1000L) {
                    sendConnectionCheck();
                    lastConnectionCheckAttempt = now;
                } else if (validated && lastServerPacket > 0L && now - lastServerPacket > data.getKeepAliveMillis() * 10L) {
                    SimpleVoiceChatMod.logWarning("Modern voice chat connection timed out");
                    break;
                }

                try {
                    DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
                    socket.receive(packet);
                    handlePacket(packet);
                } catch (SocketTimeoutException ignored) {
                }
            }
        } catch (Exception e) {
            if (running) {
                SimpleVoiceChatMod.log(Level.WARNING, e, "Modern voice UDP client error");
            }
        } finally {
            running = false;
            validated = false;
            authenticated = false;
            socket.close();
            manager.onConnectionClosed(this);
        }
    }

    boolean isReady() {
        return running && validated;
    }

    boolean isAuthenticated() {
        return running && authenticated;
    }

    ModernInitializationData getInitializationData() {
        return data;
    }

    void closeConnection() {
        running = false;
        socket.close();
        interrupt();
    }

    void sendMicPacket(byte[] opusData, boolean whispering, long sequenceNumber) {
        if (!isReady()) {
            return;
        }
        try {
            LegacyByteBuf payload = new LegacyByteBuf();
            payload.writeByte(TYPE_MIC);
            payload.writeByteArray(opusData);
            payload.writeLong(sequenceNumber);
            payload.writeBoolean(whispering);
            sendServerbound(payload.toByteArray());
        } catch (Exception e) {
            SimpleVoiceChatMod.log(Level.FINE, e, "Failed to send microphone packet");
        }
    }

    private void sendAuthenticate() throws Exception {
        LegacyByteBuf payload = new LegacyByteBuf();
        payload.writeByte(TYPE_AUTHENTICATE);
        payload.writeUUID(data.getPlayerUUID());
        data.getSecret().write(payload);
        sendServerbound(payload.toByteArray());
    }

    private void sendConnectionCheck() throws Exception {
        LegacyByteBuf payload = new LegacyByteBuf();
        payload.writeByte(TYPE_CONNECTION_CHECK);
        sendServerbound(payload.toByteArray());
    }

    private void sendKeepAlive() throws Exception {
        LegacyByteBuf payload = new LegacyByteBuf();
        payload.writeByte(TYPE_KEEP_ALIVE);
        sendServerbound(payload.toByteArray());
    }

    private void sendPing(UUID pingId, long timestamp) throws Exception {
        LegacyByteBuf payload = new LegacyByteBuf();
        payload.writeByte(TYPE_PING);
        payload.writeUUID(pingId);
        payload.writeLong(timestamp);
        sendServerbound(payload.toByteArray());
    }

    private void sendServerbound(byte[] plainPayload) throws Exception {
        byte[] encryptedPayload = data.getSecret().encrypt(plainPayload);
        LegacyByteBuf packet = new LegacyByteBuf();
        packet.writeByte(MAGIC_BYTE);
        packet.writeUUID(data.getPlayerUUID());
        packet.writeByteArray(encryptedPayload);
        byte[] bytes = packet.toByteArray();
        socket.send(new DatagramPacket(bytes, bytes.length, serverAddress));
    }

    private void handlePacket(DatagramPacket packet) throws Exception {
        LegacyByteBuf outer = new LegacyByteBuf(packet.getData(), packet.getOffset(), packet.getLength());
        if (outer.readUnsignedByte() != MAGIC_BYTE) {
            return;
        }

        byte[] encryptedPayload = outer.readByteArray(8192);
        byte[] plainPayload = data.getSecret().decrypt(encryptedPayload);
        LegacyByteBuf payload = new LegacyByteBuf(plainPayload);
        int type = payload.readUnsignedByte();

        lastServerPacket = System.currentTimeMillis();

        if (type == TYPE_AUTHENTICATE_ACK) {
            if (!authenticated) {
                authenticated = true;
                SimpleVoiceChatMod.logInfo("Modern voice chat UDP authentication acknowledged");
            }
            return;
        }

        if (type == TYPE_CONNECTION_CHECK_ACK) {
            if (authenticated && !validated) {
                validated = true;
                SimpleVoiceChatMod.logInfo("Modern voice chat connection validated");
                manager.onConnectionValidated(this);
            }
            return;
        }

        if (type == TYPE_KEEP_ALIVE) {
            sendKeepAlive();
            return;
        }

        if (type == TYPE_PING) {
            sendPing(payload.readUUID(), payload.readLong());
            return;
        }

        if (type == TYPE_PLAYER_SOUND) {
            manager.handleSoundFrame(IncomingSoundFrame.readPlayerSound(payload));
            return;
        }

        if (type == TYPE_GROUP_SOUND) {
            manager.handleSoundFrame(IncomingSoundFrame.readGroupSound(payload));
            return;
        }

        if (type == TYPE_LOCATION_SOUND) {
            manager.handleSoundFrame(IncomingSoundFrame.readLocationSound(payload));
        }
    }

}

class MicrophoneCaptureThread extends Thread {

    private static final int VOICE_HOLD_FRAMES = 5;

    private final VoiceClientManager manager;
    private final ModernVoiceConnection connection;
    private volatile boolean running;
    private TargetDataLine line;
    private OpusEncoder encoder;
    private byte[] encodeBuffer;
    private long sequenceNumber;
    private boolean stopPacketSent;
    private int voiceHoldFrames;
    private boolean transmitting;

    MicrophoneCaptureThread(VoiceClientManager manager, ModernVoiceConnection connection) {
        this.manager = manager;
        this.connection = connection;
        this.running = true;
        this.sequenceNumber = 0L;
        this.stopPacketSent = true;
        this.voiceHoldFrames = 0;
        this.transmitting = false;
        setDaemon(true);
        setName("SimpleVoiceChatModernMicrophone");
    }

    @Override
    public void run() {
        AudioFormat format = new AudioFormat((float) SimpleVoiceChatMod.SAMPLE_RATE, 16, 1, true, false);

        try {
            line = VoiceClientManager.openTargetDataLine(format, manager.getSelectedMicrophone());
            line.open(format, SimpleVoiceChatMod.FRAME_BYTES * 8);
            line.start();

            encoder = new OpusEncoder(SimpleVoiceChatMod.SAMPLE_RATE, 1, connection.getInitializationData().getCodec().getApplication());
            encoder.setUseInbandFEC(true);
            encoder.setPacketLossPercent(5);
            encodeBuffer = new byte[Math.max(connection.getInitializationData().getMtuSize(), 256)];

            byte[] rawFrame = new byte[SimpleVoiceChatMod.FRAME_BYTES];

            while (running) {
                fill(rawFrame);
                if (!running) {
                    break;
                }

                short[] audio = AudioSampleUtil.bytesToShorts(rawFrame);
                AudioSampleUtil.adjustVolume(audio, manager.getMicrophoneGain());

                if (!shouldTransmit(audio)) {
                    sendStopPacket();
                    continue;
                }

                int encodedLength = encoder.encode(audio, 0, SimpleVoiceChatMod.FRAME_SAMPLES, encodeBuffer, 0, encodeBuffer.length);
                if (encodedLength < 0) {
                    continue;
                }

                byte[] encoded = new byte[encodedLength];
                System.arraycopy(encodeBuffer, 0, encoded, 0, encodedLength);
                connection.sendMicPacket(encoded, false, sequenceNumber++);
                if (connection.isReady()) {
                    manager.markLocalTalking();
                    if (!transmitting) {
                        SimpleVoiceChatMod.logDebug("Started sending microphone audio to the modern voice server");
                        transmitting = true;
                    }
                }
                stopPacketSent = false;
            }
        } catch (LineUnavailableException e) {
            SimpleVoiceChatMod.log(Level.WARNING, e, "Microphone is unavailable");
        } catch (Exception e) {
            if (running) {
                SimpleVoiceChatMod.log(Level.WARNING, e, "Modern microphone thread failed");
            }
        } finally {
            closeEncoder();
            closeLine();
        }
    }

    private boolean shouldTransmit(short[] audio) {
        if (manager.isVoiceDisabled() || manager.isMicrophoneMuted()) {
            voiceHoldFrames = 0;
            return false;
        }

        if (manager.getMicrophoneActivationType() == MicrophoneActivationType.PTT) {
            voiceHoldFrames = 0;
            return manager.isPushToTalkDown();
        }

        if (AudioSampleUtil.isAboveThreshold(audio, manager.getVoiceActivationThreshold())) {
            voiceHoldFrames = VOICE_HOLD_FRAMES;
            return true;
        }

        if (voiceHoldFrames > 0) {
            voiceHoldFrames--;
            return true;
        }

        return false;
    }

    private void fill(byte[] buffer) {
        int read = 0;
        while (running && read < buffer.length) {
            int amount = line.read(buffer, read, buffer.length - read);
            if (amount > 0) {
                read += amount;
            }
        }
    }

    private void sendStopPacket() {
        manager.markLocalStopped();
        if (stopPacketSent) {
            return;
        }
        if (transmitting) {
            SimpleVoiceChatMod.logDebug("Stopped sending microphone audio");
            transmitting = false;
        }
        connection.sendMicPacket(new byte[0], false, sequenceNumber++);
        if (encoder != null) {
            encoder.resetState();
        }
        stopPacketSent = true;
    }

    void closeThread() {
        running = false;
        sendStopPacket();
        closeEncoder();
        closeLine();
        interrupt();
    }

    private void closeEncoder() {
        encoder = null;
    }

    private void closeLine() {
        if (line != null) {
            line.stop();
            line.close();
            line = null;
        }
    }

}

class PlaybackChannel extends Thread {

    private static final byte[] EMPTY = new byte[0];

    private final VoiceClientManager manager;
    private final BlockingQueue<IncomingSoundFrame> frames;
    private final UUID channelId;
    private final UUID senderId;
    private volatile boolean running;
    private volatile boolean closed;
    private SourceDataLine line;
    private OpusDecoder decoder;
    private short[] decodeBuffer;
    private long lastFrame;
    private boolean receiving;

    PlaybackChannel(VoiceClientManager manager, UUID channelId, UUID senderId) {
        this.manager = manager;
        this.channelId = channelId;
        this.senderId = senderId;
        this.frames = new LinkedBlockingQueue<IncomingSoundFrame>();
        this.running = true;
        this.closed = false;
        this.lastFrame = System.currentTimeMillis();
        this.receiving = false;
        setDaemon(true);
        setName("SimpleVoiceChatPlayback-" + channelId.toString());
    }

    @Override
    public void run() {
        AudioFormat format = new AudioFormat((float) SimpleVoiceChatMod.SAMPLE_RATE, 16, 2, true, false);

        try {
            line = VoiceClientManager.openSourceDataLine(format, manager.getSelectedSpeaker());
            line.open(format, SimpleVoiceChatMod.FRAME_BYTES * 16);
            line.start();

            decoder = new OpusDecoder(SimpleVoiceChatMod.SAMPLE_RATE, 1);
            decodeBuffer = new short[SimpleVoiceChatMod.FRAME_SAMPLES];

            while (running) {
                IncomingSoundFrame frame = frames.poll(2L, TimeUnit.SECONDS);
                if (frame == null) {
                    if (System.currentTimeMillis() - lastFrame > 4000L) {
                        break;
                    }
                    continue;
                }

                byte[] stereo = decodeAndSpatialize(frame);
                if (stereo.length > 0) {
                    if (!receiving) {
                        SimpleVoiceChatMod.logDebug("Receiving voice audio from sender %s on channel %s", senderId, channelId);
                        receiving = true;
                    }
                    line.write(stereo, 0, stereo.length);
                } else if (frame.data.length == 0 && receiving) {
                    SimpleVoiceChatMod.logDebug("Received voice stop frame for sender %s on channel %s", senderId, channelId);
                    receiving = false;
                }
            }
        } catch (Exception e) {
            if (running) {
                SimpleVoiceChatMod.log(Level.FINE, e, "Playback channel closed for %s", senderId);
            }
        } finally {
            closeChannel();
        }
    }

    void enqueue(IncomingSoundFrame frame) {
        if (!running) {
            return;
        }
        lastFrame = System.currentTimeMillis();
        frames.offer(frame);
    }

    void closeChannel() {
        running = false;
        if (line != null) {
            line.stop();
            line.close();
            line = null;
        }
        decoder = null;
        closed = true;
        interrupt();
    }

    boolean isClosed() {
        return closed;
    }

    private byte[] decodeAndSpatialize(IncomingSoundFrame frame) {
        if (frame.data.length == 0) {
            if (decoder != null) {
                decoder.resetState();
            }
            return EMPTY;
        }

        int decodedSamples;
        try {
            decodedSamples = decoder.decode(frame.data, 0, frame.data.length, decodeBuffer, 0, decodeBuffer.length, false);
        } catch (Exception e) {
            SimpleVoiceChatMod.log(Level.FINE, e, "Failed to decode opus audio for %s", channelId);
            return EMPTY;
        }

        short[] mono = new short[decodedSamples];
        System.arraycopy(decodeBuffer, 0, mono, 0, decodedSamples);
        return spatialize(frame, mono);
    }

    private byte[] spatialize(IncomingSoundFrame frame, short[] mono) {
        EntityClientPlayerMP player = manager.getPlayer();
        if (player == null) {
            return EMPTY;
        }

        double leftGain = 1D;
        double rightGain = 1D;
        double volume = 1D;

        if (frame.kind == IncomingSoundKind.PLAYER) {
            Entity entity = manager.findEntity(frame.senderId);
            if (entity != null) {
                double[] gains = computeGains(player, entity.posX, entity.posY + entity.getEyeHeight(), entity.posZ, frame.distance);
                leftGain = gains[0];
                rightGain = gains[1];
                volume = gains[2];
            }
        } else if (frame.kind == IncomingSoundKind.LOCATION) {
            double[] gains = computeGains(player, frame.x, frame.y, frame.z, frame.distance);
            leftGain = gains[0];
            rightGain = gains[1];
            volume = gains[2];
        }

        if (volume <= 0D) {
            return EMPTY;
        }

        double playbackGain = manager.getPlaybackGain(frame.senderId);
        if (playbackGain <= 0D) {
            return EMPTY;
        }

        leftGain *= playbackGain;
        rightGain *= playbackGain;

        byte[] stereo = new byte[mono.length * 4];
        for (int i = 0; i < mono.length; i++) {
            short left = clampToShort(mono[i] * leftGain);
            short right = clampToShort(mono[i] * rightGain);

            int index = i * 4;
            stereo[index] = (byte) (left & 255);
            stereo[index + 1] = (byte) ((left >> 8) & 255);
            stereo[index + 2] = (byte) (right & 255);
            stereo[index + 3] = (byte) ((right >> 8) & 255);
        }
        return stereo;
    }

    private double[] computeGains(EntityClientPlayerMP player, double soundX, double soundY, double soundZ, float maxDistance) {
        double listenerX = player.posX;
        double listenerY = player.posY + player.getEyeHeight();
        double listenerZ = player.posZ;

        double dx = soundX - listenerX;
        double dy = soundY - listenerY;
        double dz = soundZ - listenerZ;
        double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
        double range = Math.max(1D, maxDistance);

        if (distance >= range) {
            return new double[]{0D, 0D, 0D};
        }

        double volume = 1D - distance / range;
        double yaw = Math.toRadians(player.rotationYaw);
        double localX = dx * Math.cos(yaw) - dz * Math.sin(yaw);
        double pan = clamp(localX / range, -1D, 1D);

        double leftGain = volume * (1D - pan) * 0.5D;
        double rightGain = volume * (1D + pan) * 0.5D;
        return new double[]{leftGain, rightGain, volume};
    }

    private static double clamp(double value, double min, double max) {
        return value < min ? min : (value > max ? max : value);
    }

    private static short clampToShort(double value) {
        if (value < Short.MIN_VALUE) {
            return Short.MIN_VALUE;
        }
        if (value > Short.MAX_VALUE) {
            return Short.MAX_VALUE;
        }
        return (short) value;
    }

}

class IncomingSoundFrame {

    final IncomingSoundKind kind;
    final UUID channelId;
    final UUID senderId;
    final byte[] data;
    final float distance;
    final double x;
    final double y;
    final double z;

    IncomingSoundFrame(IncomingSoundKind kind, UUID channelId, UUID senderId, byte[] data, float distance, double x, double y, double z) {
        this.kind = kind;
        this.channelId = channelId;
        this.senderId = senderId;
        this.data = data;
        this.distance = distance;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    static IncomingSoundFrame readPlayerSound(LegacyByteBuf payload) throws IOException {
        UUID channelId = payload.readUUID();
        UUID senderId = payload.readUUID();
        byte[] data = payload.readByteArray(1275);
        payload.readLong();
        float distance = payload.readFloat();
        byte flags = payload.readByte();
        if ((flags & 0x2) != 0) {
            payload.readUtf(16);
        }
        return new IncomingSoundFrame(IncomingSoundKind.PLAYER, channelId, senderId, data, distance, 0D, 0D, 0D);
    }

    static IncomingSoundFrame readGroupSound(LegacyByteBuf payload) throws IOException {
        UUID channelId = payload.readUUID();
        UUID senderId = payload.readUUID();
        byte[] data = payload.readByteArray(1275);
        payload.readLong();
        byte flags = payload.readByte();
        if ((flags & 0x2) != 0) {
            payload.readUtf(16);
        }
        return new IncomingSoundFrame(IncomingSoundKind.GROUP, channelId, senderId, data, 0F, 0D, 0D, 0D);
    }

    static IncomingSoundFrame readLocationSound(LegacyByteBuf payload) throws IOException {
        UUID channelId = payload.readUUID();
        UUID senderId = payload.readUUID();
        double x = payload.readDouble();
        double y = payload.readDouble();
        double z = payload.readDouble();
        byte[] data = payload.readByteArray(1275);
        payload.readLong();
        float distance = payload.readFloat();
        byte flags = payload.readByte();
        if ((flags & 0x2) != 0) {
            payload.readUtf(16);
        }
        return new IncomingSoundFrame(IncomingSoundKind.LOCATION, channelId, senderId, data, distance, x, y, z);
    }

}

enum IncomingSoundKind {
    PLAYER,
    GROUP,
    LOCATION
}

class PushToTalkKeyHandler extends KeyBindingRegistry.KeyHandler {

    private final KeyBinding pushToTalk;
    private volatile boolean down;

    PushToTalkKeyHandler() {
        super(new KeyBinding[]{new KeyBinding("key.voicechat.ptt", Keyboard.KEY_V)}, new boolean[]{false});
        this.pushToTalk = getKeyBindings()[0];
        this.down = false;
    }

    @Override
    public void keyDown(EnumSet<TickType> types, KeyBinding kb, boolean tickEnd, boolean isRepeat) {
        if (kb == pushToTalk) {
            down = true;
        }
    }

    @Override
    public void keyUp(EnumSet<TickType> types, KeyBinding kb, boolean tickEnd) {
        if (kb == pushToTalk) {
            down = false;
        }
    }

    @Override
    public EnumSet<TickType> ticks() {
        return EnumSet.of(TickType.CLIENT);
    }

    @Override
    public String getLabel() {
        return "SimpleVoiceChatPTT";
    }

    boolean isDown() {
        return down;
    }

    String getKeyName() {
        return pushToTalk.keyCode == Keyboard.KEY_NONE ? "Unbound" : Keyboard.getKeyName(pushToTalk.keyCode);
    }

}

class ModernInitializationData {

    private final String serverHost;
    private final int serverPort;
    private final UUID playerUUID;
    private final ModernSecret secret;
    private final ModernCodec codec;
    private final int mtuSize;
    private final double voiceDistance;
    private final int keepAliveMillis;
    private final boolean groupsEnabled;
    private final boolean allowRecording;

    private ModernInitializationData(String serverHost, int serverPort, UUID playerUUID, ModernSecret secret, ModernCodec codec, int mtuSize, double voiceDistance, int keepAliveMillis, boolean groupsEnabled, boolean allowRecording) {
        this.serverHost = serverHost;
        this.serverPort = serverPort;
        this.playerUUID = playerUUID;
        this.secret = secret;
        this.codec = codec;
        this.mtuSize = mtuSize;
        this.voiceDistance = voiceDistance;
        this.keepAliveMillis = keepAliveMillis;
        this.groupsEnabled = groupsEnabled;
        this.allowRecording = allowRecording;
    }

    static ModernInitializationData fromSecretPacket(byte[] payload, String fallbackHost) throws IOException {
        LegacyByteBuf buffer = new LegacyByteBuf(payload);
        ModernSecret secret = ModernSecret.read(buffer);
        int port = buffer.readInt();
        UUID playerUUID = buffer.readUUID();
        ModernCodec codec = ModernCodec.fromOrdinal(buffer.readUnsignedByte());
        int mtuSize = buffer.readInt();
        double voiceDistance = buffer.readDouble();
        int keepAlive = buffer.readInt();
        boolean groupsEnabled = buffer.readBoolean();
        String voiceHost = buffer.readUtf(32767);
        boolean allowRecording = buffer.readBoolean();

        HostAddress hostAddress = resolveAddress(voiceHost, fallbackHost, port);
        return new ModernInitializationData(hostAddress.host, hostAddress.port, playerUUID, secret, codec, mtuSize, voiceDistance, keepAlive, groupsEnabled, allowRecording);
    }

    private static HostAddress resolveAddress(String voiceHost, String fallbackHost, int fallbackPort) {
        String host = fallbackHost;
        int port = fallbackPort;

        if (voiceHost != null && voiceHost.length() > 0) {
            try {
                URI uri = new URI("voicechat://" + voiceHost);
                if (uri.getHost() != null) {
                    host = uri.getHost();
                }
                if (uri.getPort() > 0) {
                    port = uri.getPort();
                }
            } catch (URISyntaxException e) {
                SimpleVoiceChatMod.log(Level.WARNING, e, "Failed to parse modern voice host '%s'", voiceHost);
            }
        }

        return new HostAddress(host, port);
    }

    public String getServerHost() {
        return serverHost;
    }

    public int getServerPort() {
        return serverPort;
    }

    public UUID getPlayerUUID() {
        return playerUUID;
    }

    public ModernSecret getSecret() {
        return secret;
    }

    public ModernCodec getCodec() {
        return codec;
    }

    public int getMtuSize() {
        return mtuSize;
    }

    public double getVoiceDistance() {
        return voiceDistance;
    }

    public int getKeepAliveMillis() {
        return keepAliveMillis;
    }

    public boolean groupsEnabled() {
        return groupsEnabled;
    }

    public boolean allowRecording() {
        return allowRecording;
    }

    private static class HostAddress {
        final String host;
        final int port;

        HostAddress(String host, int port) {
            this.host = host;
            this.port = port;
        }
    }

}

enum ModernCodec {
    VOIP(OpusApplication.OPUS_APPLICATION_VOIP),
    AUDIO(OpusApplication.OPUS_APPLICATION_AUDIO),
    RESTRICTED_LOWDELAY(OpusApplication.OPUS_APPLICATION_RESTRICTED_LOWDELAY);

    private final OpusApplication application;

    ModernCodec(OpusApplication application) {
        this.application = application;
    }

    public OpusApplication getApplication() {
        return application;
    }

    static ModernCodec fromOrdinal(int ordinal) {
        if (ordinal < 0 || ordinal >= values().length) {
            return VOIP;
        }
        return values()[ordinal];
    }
}

class ModernSecret {

    private static final int SECRET_SIZE_BYTES = 16;
    private static final int IV_SIZE_BYTES = 12;

    private final byte[] secret;

    ModernSecret(byte[] secret) {
        this.secret = secret;
    }

    static ModernSecret read(LegacyByteBuf buffer) throws IOException {
        byte[] secret = new byte[SECRET_SIZE_BYTES];
        for (int i = 0; i < SECRET_SIZE_BYTES; i++) {
            secret[i] = buffer.readByte();
        }
        return new ModernSecret(secret);
    }

    void write(LegacyByteBuf buffer) throws IOException {
        for (int i = 0; i < secret.length; i++) {
            buffer.writeByte(secret[i]);
        }
    }

    byte[] encrypt(byte[] data) throws NoSuchPaddingException, NoSuchAlgorithmException, InvalidAlgorithmParameterException, InvalidKeyException, IllegalBlockSizeException, BadPaddingException {
        return CryptoUtil.encrypt(secret, data);
    }

    byte[] decrypt(byte[] data) throws NoSuchPaddingException, NoSuchAlgorithmException, InvalidAlgorithmParameterException, InvalidKeyException, IllegalBlockSizeException, BadPaddingException {
        return CryptoUtil.decrypt(secret, data);
    }

}

class LegacyByteBuf {

    private static final Charset UTF_8 = Charset.forName("UTF-8");

    private final ByteArrayOutputStream output;
    private final DataOutputStream dataOutput;
    private final ByteArrayInputStream input;
    private final DataInputStream dataInput;

    LegacyByteBuf() {
        this.output = new ByteArrayOutputStream();
        this.dataOutput = new DataOutputStream(output);
        this.input = null;
        this.dataInput = null;
    }

    LegacyByteBuf(byte[] bytes) {
        this(bytes, 0, bytes.length);
    }

    LegacyByteBuf(byte[] bytes, int offset, int length) {
        this.output = null;
        this.dataOutput = null;
        this.input = new ByteArrayInputStream(bytes, offset, length);
        this.dataInput = new DataInputStream(input);
    }

    void writeByte(int value) throws IOException {
        dataOutput.writeByte(value);
    }

    byte readByte() throws IOException {
        return dataInput.readByte();
    }

    int readUnsignedByte() throws IOException {
        return dataInput.readUnsignedByte();
    }

    void writeBoolean(boolean value) throws IOException {
        dataOutput.writeBoolean(value);
    }

    boolean readBoolean() throws IOException {
        return dataInput.readBoolean();
    }

    void writeInt(int value) throws IOException {
        dataOutput.writeInt(value);
    }

    int readInt() throws IOException {
        return dataInput.readInt();
    }

    void writeShort(int value) throws IOException {
        dataOutput.writeShort(value);
    }

    short readShort() throws IOException {
        return dataInput.readShort();
    }

    void writeLong(long value) throws IOException {
        dataOutput.writeLong(value);
    }

    long readLong() throws IOException {
        return dataInput.readLong();
    }

    void writeFloat(float value) throws IOException {
        dataOutput.writeFloat(value);
    }

    float readFloat() throws IOException {
        return dataInput.readFloat();
    }

    void writeDouble(double value) throws IOException {
        dataOutput.writeDouble(value);
    }

    double readDouble() throws IOException {
        return dataInput.readDouble();
    }

    void writeUUID(UUID uuid) throws IOException {
        writeLong(uuid.getMostSignificantBits());
        writeLong(uuid.getLeastSignificantBits());
    }

    UUID readUUID() throws IOException {
        return new UUID(readLong(), readLong());
    }

    void writeVarInt(int value) throws IOException {
        while ((value & -128) != 0) {
            writeByte(value & 127 | 128);
            value >>>= 7;
        }
        writeByte(value);
    }

    int readVarInt() throws IOException {
        int value = 0;
        int position = 0;
        while (true) {
            if (position >= 35) {
                throw new IOException("VarInt is too big");
            }
            int currentByte = readUnsignedByte();
            value |= (currentByte & 127) << position;
            if ((currentByte & 128) == 0) {
                return value;
            }
            position += 7;
        }
    }

    void writeByteArray(byte[] bytes) throws IOException {
        writeVarInt(bytes.length);
        dataOutput.write(bytes);
    }

    byte[] readByteArray(int maxLength) throws IOException {
        int length = readVarInt();
        if (length < 0 || length > maxLength) {
            throw new IOException("Byte array length out of bounds: " + length);
        }
        byte[] bytes = new byte[length];
        dataInput.readFully(bytes);
        return bytes;
    }

    void writeUtf(String value) throws IOException {
        byte[] bytes = value.getBytes(UTF_8);
        writeVarInt(bytes.length);
        dataOutput.write(bytes);
    }

    String readUtf(int maxLength) throws IOException {
        int length = readVarInt();
        if (length < 0 || length > maxLength * 4) {
            throw new IOException("String byte length out of bounds: " + length);
        }
        byte[] bytes = new byte[length];
        dataInput.readFully(bytes);
        String value = new String(bytes, UTF_8);
        if (value.length() > maxLength) {
            throw new IOException("String length out of bounds: " + value.length());
        }
        return value;
    }

    byte[] toByteArray() throws IOException {
        dataOutput.flush();
        return output.toByteArray();
    }

}

class AudioSampleUtil {

    static final double LOWEST_DB = -127D;
    private static final short MAX_AMPLIFICATION = Short.MAX_VALUE - 1;

    private AudioSampleUtil() {
    }

    static short[] bytesToShorts(byte[] bytes) {
        short[] samples = new short[bytes.length / 2];
        for (int i = 0; i < samples.length; i++) {
            int low = bytes[i * 2] & 255;
            int high = bytes[i * 2 + 1] << 8;
            samples[i] = (short) (low | high);
        }
        return samples;
    }

    static void adjustVolume(short[] audio, double gainDb) {
        double maxMultiplier;
        if (gainDb <= -40D) {
            maxMultiplier = 0D;
        } else {
            maxMultiplier = dbToLinear(gainDb);
        }

        double safeMultiplier = getMaximumMultiplier(audio, maxMultiplier);
        for (int i = 0; i < audio.length; i++) {
            audio[i] = (short) ((double) audio[i] * safeMultiplier);
        }
    }

    static boolean isAboveThreshold(short[] audio, double thresholdDb) {
        return getHighestAudioLevel(audio) > thresholdDb;
    }

    private static double getHighestAudioLevel(short[] audio) {
        short highest = 0;
        for (int i = 0; i < audio.length; i++) {
            short value = audio[i];
            short magnitude;
            if (value <= Short.MIN_VALUE) {
                magnitude = (short) Math.abs(value + 1);
            } else {
                magnitude = (short) Math.abs(value);
            }
            if (magnitude > highest) {
                highest = magnitude;
            }
        }
        return sampleDb(highest);
    }

    private static double sampleDb(short sample) {
        if (sample == 0) {
            return LOWEST_DB;
        }
        int magnitude = Math.abs((int) sample);
        double normalized = magnitude / 32768D;
        double db = 20D * Math.log10(normalized);
        if (!Double.isFinite(db)) {
            return LOWEST_DB;
        }
        if (db > 0D) {
            return 0D;
        }
        if (db < LOWEST_DB) {
            return LOWEST_DB;
        }
        return db;
    }

    private static double dbToLinear(double db) {
        return Math.pow(10D, db / 20D);
    }

    private static double getMaximumMultiplier(short[] audio, double multiplier) {
        short max = 0;
        for (int i = 0; i < audio.length; i++) {
            short value = audio[i];
            short magnitude;
            if (value <= Short.MIN_VALUE) {
                magnitude = (short) Math.abs(value + 1);
            } else {
                magnitude = (short) Math.abs(value);
            }
            if (magnitude > max) {
                max = magnitude;
            }
        }

        if (max == 0) {
            return multiplier;
        }

        return Math.min(multiplier, (double) MAX_AMPLIFICATION / (double) max);
    }

}

class CryptoUtil {

    private static final int IV_SIZE_BYTES = 12;
    private static final int TAG_LEN_BITS = 128;
    private static final String CIPHER = "AES/GCM/NoPadding";

    private CryptoUtil() {
    }

    static byte[] encrypt(byte[] key, byte[] data) throws NoSuchPaddingException, NoSuchAlgorithmException, InvalidAlgorithmParameterException, InvalidKeyException, IllegalBlockSizeException, BadPaddingException {
        javax.crypto.Cipher cipher = javax.crypto.Cipher.getInstance(CIPHER);
        byte[] iv = new byte[IV_SIZE_BYTES];
        new java.security.SecureRandom().nextBytes(iv);
        cipher.init(javax.crypto.Cipher.ENCRYPT_MODE, new javax.crypto.spec.SecretKeySpec(key, "AES"), new javax.crypto.spec.GCMParameterSpec(TAG_LEN_BITS, iv));
        byte[] encrypted = cipher.doFinal(data);
        byte[] payload = new byte[iv.length + encrypted.length];
        System.arraycopy(iv, 0, payload, 0, iv.length);
        System.arraycopy(encrypted, 0, payload, iv.length, encrypted.length);
        return payload;
    }

    static byte[] decrypt(byte[] key, byte[] payload) throws NoSuchPaddingException, NoSuchAlgorithmException, InvalidAlgorithmParameterException, InvalidKeyException, IllegalBlockSizeException, BadPaddingException {
        if (payload.length < IV_SIZE_BYTES) {
            throw new IllegalBlockSizeException("Encrypted payload is too short");
        }
        byte[] iv = new byte[IV_SIZE_BYTES];
        byte[] encrypted = new byte[payload.length - IV_SIZE_BYTES];
        System.arraycopy(payload, 0, iv, 0, IV_SIZE_BYTES);
        System.arraycopy(payload, IV_SIZE_BYTES, encrypted, 0, encrypted.length);

        javax.crypto.Cipher cipher = javax.crypto.Cipher.getInstance(CIPHER);
        cipher.init(javax.crypto.Cipher.DECRYPT_MODE, new javax.crypto.spec.SecretKeySpec(key, "AES"), new javax.crypto.spec.GCMParameterSpec(TAG_LEN_BITS, iv));
        return cipher.doFinal(encrypted);
    }

}
