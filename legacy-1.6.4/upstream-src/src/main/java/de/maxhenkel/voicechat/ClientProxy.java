package de.maxhenkel.voicechat;

import net.minecraft.network.INetworkManager;

public class ClientProxy extends CommonProxy {

    private VoiceClientManager clientManager;
    private LegacyClientUI clientUI;

    @Override
    public void init() {
        clientManager = new VoiceClientManager();
        clientManager.init();
        clientUI = new LegacyClientUI(clientManager);
        clientUI.init();
    }

    @Override
    public void handleClientLoggedIn(INetworkManager manager) {
        if (clientManager != null) {
            clientManager.onMinecraftLogin(manager);
        }
    }

    @Override
    public void handleClientDisconnect() {
        if (clientManager != null) {
            clientManager.onMinecraftDisconnect();
        }
    }

    @Override
    public void handleSecret(INetworkManager manager, byte[] payload) {
        if (clientManager != null) {
            clientManager.handleSecret(manager, payload);
        }
    }

    @Override
    public void handleControlPacket(INetworkManager manager, String channel, byte[] payload) {
        if (clientManager != null) {
            clientManager.handleControlPacket(manager, channel, payload);
        }
    }

}
