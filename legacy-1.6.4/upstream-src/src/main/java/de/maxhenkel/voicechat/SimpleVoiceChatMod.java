package de.maxhenkel.voicechat;

import cpw.mods.fml.common.Mod;
import cpw.mods.fml.common.Mod.EventHandler;
import cpw.mods.fml.common.SidedProxy;
import cpw.mods.fml.common.event.FMLInitializationEvent;
import cpw.mods.fml.common.FMLLog;
import cpw.mods.fml.common.network.IConnectionHandler;
import cpw.mods.fml.common.network.IPacketHandler;
import cpw.mods.fml.common.network.NetworkRegistry;
import cpw.mods.fml.common.network.Player;
import cpw.mods.fml.relauncher.Side;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.network.INetworkManager;
import net.minecraft.network.NetLoginHandler;
import net.minecraft.network.packet.NetHandler;
import net.minecraft.network.packet.Packet1Login;
import net.minecraft.network.packet.Packet250CustomPayload;
import net.minecraft.server.MinecraftServer;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.logging.Level;

@Mod(modid = SimpleVoiceChatMod.MODID, name = SimpleVoiceChatMod.NAME, version = SimpleVoiceChatMod.VERSION)
public class SimpleVoiceChatMod {

    public static final String MODID = "voicechat";
    public static final String NAME = "Simple Voice Chat";
    public static final String VERSION = "1.6.4-alpha.1";
    public static final String LOG_CHANNEL = MODID;

    public static final String REQUEST_SECRET_CHANNEL = "vc:request_secret";
    public static final String SECRET_CHANNEL = "vc:secret";
    public static final String UPDATE_STATE_CHANNEL = "vc:update_state";
    public static final String PLAYER_STATE_CHANNEL = "vc:state";
    public static final String PLAYER_STATES_CHANNEL = "vc:states";
    public static final String REMOVE_PLAYER_STATE_CHANNEL = "vc:remove_state";
    public static final String ADD_GROUP_CHANNEL = "vc:add_group";
    public static final String REMOVE_GROUP_CHANNEL = "vc:remove_group";
    public static final String JOIN_GROUP_CHANNEL = "vc:set_group";
    public static final String CREATE_GROUP_CHANNEL = "vc:create_group";
    public static final String LEAVE_GROUP_CHANNEL = "vc:leave_group";
    public static final String JOINED_GROUP_CHANNEL = "vc:joined_group";
    public static final String[] CLIENTBOUND_CHANNELS = new String[]{
            SECRET_CHANNEL,
            PLAYER_STATE_CHANNEL,
            PLAYER_STATES_CHANNEL,
            REMOVE_PLAYER_STATE_CHANNEL,
            ADD_GROUP_CHANNEL,
            REMOVE_GROUP_CHANNEL,
            JOINED_GROUP_CHANNEL
    };

    public static final String[] REGISTERED_CHANNELS = new String[]{
            REQUEST_SECRET_CHANNEL,
            SECRET_CHANNEL,
            UPDATE_STATE_CHANNEL,
            PLAYER_STATE_CHANNEL,
            PLAYER_STATES_CHANNEL,
            REMOVE_PLAYER_STATE_CHANNEL,
            ADD_GROUP_CHANNEL,
            REMOVE_GROUP_CHANNEL,
            JOIN_GROUP_CHANNEL,
            CREATE_GROUP_CHANNEL,
            LEAVE_GROUP_CHANNEL,
            JOINED_GROUP_CHANNEL
    };

    public static final int COMPATIBILITY_VERSION = 20;

    public static final int SAMPLE_RATE = 48000;
    public static final int FRAME_SAMPLES = 960;
    public static final int FRAME_BYTES = FRAME_SAMPLES * 2;
    public static final float DEFAULT_VOICE_DISTANCE = 48F;

    @SidedProxy(
            clientSide = "de.maxhenkel.voicechat.ClientProxy",
            serverSide = "de.maxhenkel.voicechat.CommonProxy"
    )
    public static CommonProxy proxy;

    public static SimpleVoiceChatMod INSTANCE;

    private final LegacyVoiceChatConfig config;

    public SimpleVoiceChatMod() {
        INSTANCE = this;
        config = new LegacyVoiceChatConfig();
        FMLLog.makeLog(LOG_CHANNEL);
    }

    @EventHandler
    public void init(FMLInitializationEvent event) {
        config.load();
        ControlPacketHandler handler = new ControlPacketHandler(this);
        for (int i = 0; i < CLIENTBOUND_CHANNELS.length; i++) {
            NetworkRegistry.instance().registerChannel(handler, CLIENTBOUND_CHANNELS[i], Side.CLIENT);
        }
        NetworkRegistry.instance().registerConnectionHandler(new VoiceConnectionHandler(this));
        logInfo(
                "Loaded legacy voice chat config from %s (compat=%d, debug=%s)",
                config.getFile().getAbsolutePath(),
                COMPATIBILITY_VERSION,
                Boolean.toString(isDebugLoggingEnabled())
        );
        proxy.init();
    }

    void handleSecretPacket(INetworkManager manager, byte[] payload) {
        proxy.handleSecret(manager, payload);
    }

    void handleControlPacket(INetworkManager manager, String channel, byte[] payload) {
        proxy.handleControlPacket(manager, channel, payload);
    }

    public static void logInfo(String format, Object... data) {
        FMLLog.log(LOG_CHANNEL, Level.INFO, format, data);
    }

    public static void logWarning(String format, Object... data) {
        FMLLog.log(LOG_CHANNEL, Level.WARNING, format, data);
    }

    public static void logFine(String format, Object... data) {
        FMLLog.log(LOG_CHANNEL, Level.FINE, format, data);
    }

    public static void logDebug(String format, Object... data) {
        if (isDebugLoggingEnabled()) {
            logInfo("[debug] " + format, data);
        }
    }

    public static void log(Level level, Throwable throwable, String format, Object... data) {
        FMLLog.log(LOG_CHANNEL, level, throwable, format, data);
    }

    public static boolean isDebugLoggingEnabled() {
        return System.getProperty("voicechat.debug") != null || (INSTANCE != null && INSTANCE.config.isDebugLoggingEnabled());
    }

    public static LegacyVoiceChatConfig getConfig() {
        return INSTANCE == null ? null : INSTANCE.config;
    }

    static byte[] createRequestSecretPacket() {
        try {
            LegacyByteBuf buffer = new LegacyByteBuf();
            buffer.writeInt(COMPATIBILITY_VERSION);
            return buffer.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException("Failed to serialize request packet", e);
        }
    }

    static byte[] createUpdateStatePacket(boolean disabled) {
        try {
            LegacyByteBuf buffer = new LegacyByteBuf();
            buffer.writeBoolean(disabled);
            return buffer.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException("Failed to serialize update_state packet", e);
        }
    }

    static byte[] createJoinGroupPacket(java.util.UUID groupId, String password) {
        try {
            LegacyByteBuf buffer = new LegacyByteBuf();
            buffer.writeUUID(groupId);
            buffer.writeBoolean(password != null && password.length() > 0);
            if (password != null && password.length() > 0) {
                buffer.writeUtf(password);
            }
            return buffer.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException("Failed to serialize set_group packet", e);
        }
    }

    static byte[] createCreateGroupPacket(String name, String password, LegacyGroupType type) {
        try {
            LegacyByteBuf buffer = new LegacyByteBuf();
            buffer.writeUtf(name == null ? "" : name);
            buffer.writeBoolean(password != null && password.length() > 0);
            if (password != null && password.length() > 0) {
                buffer.writeUtf(password);
            }
            buffer.writeShort(type == null ? LegacyGroupType.NORMAL.getWireValue() : type.getWireValue());
            return buffer.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException("Failed to serialize create_group packet", e);
        }
    }

    static byte[] createLeaveGroupPacket() {
        try {
            LegacyByteBuf buffer = new LegacyByteBuf();
            return buffer.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException("Failed to serialize leave_group packet", e);
        }
    }

    static byte[] createRegisterPayload() {
        try {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            for (int i = 0; i < REGISTERED_CHANNELS.length; i++) {
                if (i > 0) {
                    output.write(0);
                }
                output.write(REGISTERED_CHANNELS[i].getBytes("UTF-8"));
            }
            return output.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException("Failed to serialize REGISTER packet", e);
        }
    }

}

class ControlPacketHandler implements IPacketHandler {

    private final SimpleVoiceChatMod mod;

    ControlPacketHandler(SimpleVoiceChatMod mod) {
        this.mod = mod;
    }

    @Override
    public void onPacketData(INetworkManager manager, Packet250CustomPayload packet, Player player) {
        try {
            if (player instanceof EntityPlayerMP) {
                return;
            }

            if (SimpleVoiceChatMod.SECRET_CHANNEL.equals(packet.channel)) {
                mod.handleSecretPacket(manager, packet.data);
                return;
            }
            mod.handleControlPacket(manager, packet.channel, packet.data);
        } catch (Exception e) {
            SimpleVoiceChatMod.log(Level.WARNING, e, "Failed to handle control packet");
        }
    }

}

class VoiceConnectionHandler implements IConnectionHandler {

    private final SimpleVoiceChatMod mod;

    VoiceConnectionHandler(SimpleVoiceChatMod mod) {
        this.mod = mod;
    }

    @Override
    public void playerLoggedIn(Player player, NetHandler netHandler, INetworkManager manager) {
    }

    @Override
    public String connectionReceived(NetLoginHandler netHandler, INetworkManager manager) {
        return null;
    }

    @Override
    public void connectionOpened(NetHandler netClientHandler, String server, int port, INetworkManager manager) {
    }

    @Override
    public void connectionOpened(NetHandler netClientHandler, MinecraftServer server, INetworkManager manager) {
    }

    @Override
    public void connectionClosed(INetworkManager manager) {
        SimpleVoiceChatMod.proxy.handleClientDisconnect();
    }

    @Override
    public void clientLoggedIn(NetHandler clientHandler, INetworkManager manager, Packet1Login login) {
        SimpleVoiceChatMod.proxy.handleClientLoggedIn(manager);
    }

}
