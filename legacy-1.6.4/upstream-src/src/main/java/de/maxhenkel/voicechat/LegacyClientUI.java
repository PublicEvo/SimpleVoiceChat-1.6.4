package de.maxhenkel.voicechat;

import cpw.mods.fml.client.registry.KeyBindingRegistry;
import cpw.mods.fml.common.TickType;
import net.minecraft.client.entity.AbstractClientPlayer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiChat;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiTextField;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.client.event.RenderGameOverlayEvent;
import net.minecraftforge.client.event.RenderLivingEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.ForgeSubscribe;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.GL11;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class LegacyClientUI {

    private final VoiceClientManager manager;
    private final LegacyVoiceUiEvents uiEvents;
    private final LegacyVoiceActionKeyHandler actionKeyHandler;

    public LegacyClientUI(VoiceClientManager manager) {
        this.manager = manager;
        this.uiEvents = new LegacyVoiceUiEvents(manager);
        this.actionKeyHandler = new LegacyVoiceActionKeyHandler(manager);
    }

    public void init() {
        MinecraftForge.EVENT_BUS.register(this);
        KeyBindingRegistry.registerKeyBinding(actionKeyHandler);
    }

    @ForgeSubscribe
    public void onRenderHud(RenderGameOverlayEvent.Post event) {
        uiEvents.onRenderHud(event);
    }

    @ForgeSubscribe
    public void onRenderPlayer(RenderLivingEvent.Specials.Post event) {
        uiEvents.onRenderPlayer(event);
    }

}

class LegacyVoiceUiEvents extends Gui {

    private static final ResourceLocation MICROPHONE_ICON = new ResourceLocation(SimpleVoiceChatMod.MODID, "textures/icons_white/microphone.png");
    private static final ResourceLocation MICROPHONE_OFF_ICON = new ResourceLocation(SimpleVoiceChatMod.MODID, "textures/icons_white/microphone_off.png");
    private static final ResourceLocation SPEAKER_ICON = new ResourceLocation(SimpleVoiceChatMod.MODID, "textures/icons_white/speaker.png");
    private static final ResourceLocation SPEAKER_OFF_ICON = new ResourceLocation(SimpleVoiceChatMod.MODID, "textures/icons_white/speaker_off.png");
    private static final ResourceLocation SPEAKER_SMALL_OFF_ICON = new ResourceLocation(SimpleVoiceChatMod.MODID, "textures/icons_white/speaker_small_off.png");
    private static final ResourceLocation DISCONNECTED_ICON = new ResourceLocation(SimpleVoiceChatMod.MODID, "textures/icons_white/disconnected.png");
    private static final ResourceLocation GROUP_ICON = new ResourceLocation(SimpleVoiceChatMod.MODID, "textures/icons_white/group.png");
    private static final ResourceLocation TALK_OUTLINE_ICON = new ResourceLocation(SimpleVoiceChatMod.MODID, "textures/icons/talk_outline.png");

    private final VoiceClientManager manager;
    private final Minecraft minecraft;

    LegacyVoiceUiEvents(VoiceClientManager manager) {
        this.manager = manager;
        this.minecraft = Minecraft.getMinecraft();
    }

    public void onRenderHud(RenderGameOverlayEvent.Post event) {
        if (event.type != RenderGameOverlayEvent.ElementType.ALL) {
            return;
        }
        if (minecraft.thePlayer == null || minecraft.theWorld == null) {
            return;
        }
        if (minecraft.gameSettings.hideGUI) {
            return;
        }
        if (manager.isHideIcons() || !manager.isShowHudIcons()) {
            return;
        }

        ResourceLocation icon = getHudIcon();
        if (icon != null) {
            int posX = manager.getHudIconPosX();
            int posY = manager.getHudIconPosY();
            GL11.glPushMatrix();
            if (posX < 0) {
                GL11.glTranslatef(event.resolution.getScaledWidth(), 0F, 0F);
            }
            if (posY < 0) {
                GL11.glTranslatef(0F, event.resolution.getScaledHeight(), 0F);
            }
            GL11.glTranslatef(posX, posY, 0F);
            float scale = (float) manager.getHudIconScale();
            GL11.glScalef(scale, scale, 1F);
            LegacyUiRender.INSTANCE.drawIcon(minecraft, icon, posX < 0 ? -16 : 0, posY < 0 ? -16 : 0, 16, 16);
            GL11.glPopMatrix();
        }

        renderGroupHud(event.resolution.getScaledWidth(), event.resolution.getScaledHeight());
    }

    public void onRenderPlayer(RenderLivingEvent.Specials.Post event) {
        if (minecraft.thePlayer == null || minecraft.theWorld == null) {
            return;
        }
        if (minecraft.gameSettings.hideGUI) {
            return;
        }
        if (manager.isHideIcons() || !manager.isShowNametagIcons()) {
            return;
        }

        if (!(event.entity instanceof EntityPlayer)) {
            return;
        }

        EntityPlayer player = (EntityPlayer) event.entity;
        if (player == minecraft.thePlayer) {
            return;
        }

        LegacyPlayerState playerState = manager.resolvePlayerState(player);
        ResourceLocation icon = getPlayerIcon(player, playerState);
        if (icon == null) {
            return;
        }

        float partialTicks = getRenderPartialTicks();
        double x = interpolate(player.lastTickPosX, player.posX, partialTicks) - RenderManager.renderPosX;
        double y = interpolate(player.lastTickPosY, player.posY, partialTicks) - RenderManager.renderPosY;
        double z = interpolate(player.lastTickPosZ, player.posZ, partialTicks) - RenderManager.renderPosZ;
        renderNameTagIcon(player, player.username, x, y, z, icon);
    }

    private double interpolate(double previous, double current, float partialTicks) {
        return previous + (current - previous) * (double) partialTicks;
    }

    private float getRenderPartialTicks() {
        Object timer = getField(minecraft, "timer", "field_71428_T");
        if (timer == null) {
            return 1F;
        }
        Object value = getField(timer, "renderPartialTicks", "field_74281_c");
        return value instanceof Float ? ((Float) value).floatValue() : 1F;
    }

    private Object getField(Object target, String deobfuscatedName, String srgName) {
        if (target == null) {
            return null;
        }
        String[] names = new String[]{deobfuscatedName, srgName};
        for (int i = 0; i < names.length; i++) {
            try {
                java.lang.reflect.Field field = target.getClass().getDeclaredField(names[i]);
                field.setAccessible(true);
                return field.get(target);
            } catch (Exception ignored) {
            }
        }
        return null;
    }

    private ResourceLocation getHudIcon() {
        if (manager.isWaitingForSecret() || manager.isVoiceConnecting() || !manager.isVoiceReady()) {
            return DISCONNECTED_ICON;
        }
        if (manager.isVoiceDisabled()) {
            return SPEAKER_OFF_ICON;
        }
        if (manager.isMicrophoneMuted() && manager.getMicrophoneActivationType() == MicrophoneActivationType.VOICE) {
            return MICROPHONE_OFF_ICON;
        }
        if (manager.isLocalTalking()) {
            return MICROPHONE_ICON;
        }
        return null;
    }

    private ResourceLocation getPlayerIcon(EntityPlayer player, LegacyPlayerState playerState) {
        if (playerState == null) {
            if (player == null || !manager.hasRemoteStateData()) {
                return null;
            }
            return DISCONNECTED_ICON;
        }
        UUID playerId = playerState.getUuid();
        if (playerState.isDisconnected()) {
            return DISCONNECTED_ICON;
        }
        UUID playerGroup = playerState.getGroupId();
        if (playerGroup != null) {
            return GROUP_ICON;
        }
        if (playerState.isDisabled()) {
            return SPEAKER_OFF_ICON;
        }
        if (manager.getPlayerVolume(playerId) <= 0D) {
            return SPEAKER_SMALL_OFF_ICON;
        }
        return null;
    }

    private void renderNameTagIcon(EntityPlayer player, String name, double x, double y, double z, ResourceLocation icon) {
        RenderManager renderManager = RenderManager.instance;
        boolean thirdPersonFront = renderManager.options.thirdPersonView == 2;
        float height = player.height + 0.5F - (player.isSneaking() ? 0.25F : 0F);

        GL11.glPushMatrix();
        GL11.glTranslated(x, y + height, z);
        GL11.glNormal3f(0F, 1F, 0F);
        GL11.glRotatef(-renderManager.playerViewY, 0F, 1F, 0F);
        GL11.glRotatef((float) (thirdPersonFront ? -1 : 1) * renderManager.playerViewX, 1F, 0F, 0F);
        GL11.glScalef(-0.025F, -0.025F, 0.025F);
        GL11.glDisable(GL11.GL_LIGHTING);
        GL11.glDepthMask(false);

        if (!player.isSneaking()) {
            GL11.glDisable(GL11.GL_DEPTH_TEST);
        }

        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);

        int iconX = minecraft.fontRenderer.getStringWidth(name) / 2 + 25;
        if (!player.isSneaking()) {
            GL11.glColor4f(1F, 1F, 1F, 0.45F);
            LegacyUiRender.INSTANCE.drawIcon(minecraft, icon, iconX, 0, 8, 8);
            GL11.glEnable(GL11.GL_DEPTH_TEST);
        }

        GL11.glDepthMask(true);
        GL11.glColor4f(1F, 1F, 1F, 1F);
        LegacyUiRender.INSTANCE.drawIcon(minecraft, icon, iconX, 0, 8, 8);
        GL11.glDisable(GL11.GL_BLEND);
        GL11.glEnable(GL11.GL_LIGHTING);
        GL11.glColor4f(1F, 1F, 1F, 1F);
        GL11.glPopMatrix();
    }

    private void renderGroupHud(int screenWidth, int screenHeight) {
        if (manager.getCurrentGroupId() == null) {
            return;
        }
        if (!manager.isShowGroupHud()) {
            return;
        }
        List<LegacyPlayerState> members = manager.getCurrentGroupMembers(true);
        if (members.isEmpty()) {
            return;
        }
        int x = 6;
        int y = 6;
        int maxVisible = Math.min(6, members.size());
        for (int i = 0; i < maxVisible; i++) {
            LegacyPlayerState member = members.get(i);
            int rowY = y + i * 22;
            LegacyUiRender.INSTANCE.drawPlayerHead(minecraft, member.getName(), x, rowY, 16);
            if (manager.isPlayerTalking(member.getUuid())) {
                LegacyUiRender.INSTANCE.drawOutline(x, rowY, 16, 0xFFFFFFFF);
            }
            if (member.isDisconnected()) {
                LegacyUiRender.INSTANCE.drawIcon(minecraft, DISCONNECTED_ICON, x + 10, rowY + 10, 8, 8);
            }
        }
    }

}

class LegacyVoiceActionKeyHandler extends KeyBindingRegistry.KeyHandler {

    private final VoiceClientManager manager;
    private final KeyBinding openMenu;
    private final KeyBinding adjustVolumes;
    private final KeyBinding muteMicrophone;
    private final KeyBinding disableVoice;
    private final KeyBinding hideIcons;

    LegacyVoiceActionKeyHandler(VoiceClientManager manager) {
        super(
                new KeyBinding[]{
                        new KeyBinding("Voice Chat Menu", Keyboard.KEY_B),
                        new KeyBinding("Adjust Voice Volumes", Keyboard.KEY_O),
                        new KeyBinding("Mute Microphone", Keyboard.KEY_M),
                        new KeyBinding("Disable Voice Chat", Keyboard.KEY_N),
                        new KeyBinding("Hide Voice Icons", Keyboard.KEY_H)
                },
                new boolean[]{false, false, false, false, false}
        );
        this.manager = manager;
        this.openMenu = getKeyBindings()[0];
        this.adjustVolumes = getKeyBindings()[1];
        this.muteMicrophone = getKeyBindings()[2];
        this.disableVoice = getKeyBindings()[3];
        this.hideIcons = getKeyBindings()[4];
    }

    @Override
    public void keyDown(EnumSet<TickType> types, KeyBinding kb, boolean tickEnd, boolean isRepeat) {
        if (!tickEnd) {
            return;
        }
        Minecraft minecraft = Minecraft.getMinecraft();
        if (minecraft == null || minecraft.currentScreen instanceof GuiChat) {
            return;
        }

        if (kb == openMenu) {
            if (minecraft.currentScreen instanceof LegacyVoiceMenuScreen) {
                minecraft.displayGuiScreen(null);
            } else {
                minecraft.displayGuiScreen(new LegacyVoiceMenuScreen(manager, minecraft.currentScreen));
            }
            return;
        }

        if (kb == adjustVolumes) {
            minecraft.displayGuiScreen(new LegacyAdjustVolumesScreen(manager, minecraft.currentScreen));
            return;
        }

        if (kb == muteMicrophone) {
            manager.setMicrophoneMuted(!manager.isMicrophoneMuted());
            return;
        }

        if (kb == disableVoice) {
            manager.setVoiceDisabled(!manager.isVoiceDisabled());
            return;
        }

        if (kb == hideIcons) {
            manager.setHideIcons(!manager.isHideIcons());
        }
    }

    @Override
    public void keyUp(EnumSet<TickType> types, KeyBinding kb, boolean tickEnd) {
    }

    @Override
    public EnumSet<TickType> ticks() {
        return EnumSet.of(TickType.CLIENT);
    }

    @Override
    public String getLabel() {
        return "SimpleVoiceChatActions";
    }

}

abstract class LegacyScreenBase extends GuiScreen {

    protected final VoiceClientManager manager;
    protected final GuiScreen parent;
    protected final int panelWidth;
    protected final int panelHeight;
    protected final String title;
    protected int guiLeft;
    protected int guiTop;

    LegacyScreenBase(VoiceClientManager manager, GuiScreen parent, int panelWidth, int panelHeight, String title) {
        this.manager = manager;
        this.parent = parent;
        this.panelWidth = panelWidth;
        this.panelHeight = panelHeight;
        this.title = title;
    }

    @Override
    public void initGui() {
        guiLeft = (width - panelWidth) / 2;
        guiTop = (height - panelHeight) / 2;
        buttonList.clear();
        Keyboard.enableRepeatEvents(true);
        buildGui();
    }

    protected abstract void buildGui();

    @Override
    public void onGuiClosed() {
        Keyboard.enableRepeatEvents(false);
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        drawDefaultBackground();
        LegacyUiRender.INSTANCE.drawPanel(guiLeft, guiTop, panelWidth, panelHeight);
        LegacyUiRender.INSTANCE.drawCenteredPlainString(fontRenderer, title, width / 2, guiTop + 7, 0x404040);
        drawOverlay(mouseX, mouseY, partialTicks);
        super.drawScreen(mouseX, mouseY, partialTicks);
    }

    protected void drawOverlay(int mouseX, int mouseY, float partialTicks) {
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }

    protected GuiButton addButton(GuiButton button) {
        buttonList.add(button);
        return button;
    }

    protected LegacySliderButton addSlider(LegacySliderButton slider) {
        buttonList.add(slider);
        return slider;
    }

    protected void back() {
        mc.displayGuiScreen(parent);
    }

    @Override
    protected void keyTyped(char character, int keyCode) {
        if (keyCode == Keyboard.KEY_ESCAPE) {
            back();
            return;
        }
        super.keyTyped(character, keyCode);
    }

}

class LegacyVoiceMenuScreen extends LegacyScreenBase {

    private static final ResourceLocation MICROPHONE_ICON = new ResourceLocation(SimpleVoiceChatMod.MODID, "textures/icons/microphone.png");
    private static final ResourceLocation MICROPHONE_OFF_ICON = new ResourceLocation(SimpleVoiceChatMod.MODID, "textures/icons/microphone_off.png");
    private static final ResourceLocation SPEAKER_ICON = new ResourceLocation(SimpleVoiceChatMod.MODID, "textures/icons/speaker.png");
    private static final ResourceLocation SPEAKER_OFF_ICON = new ResourceLocation(SimpleVoiceChatMod.MODID, "textures/icons/speaker_off.png");
    private static final ResourceLocation VOLUME_ICON = new ResourceLocation(SimpleVoiceChatMod.MODID, "textures/icons/adjust_volumes.png");
    private static final ResourceLocation SHOW_ICONS_ICON = new ResourceLocation(SimpleVoiceChatMod.MODID, "textures/icons/eye_open.png");
    private static final ResourceLocation HIDE_ICONS_ICON = new ResourceLocation(SimpleVoiceChatMod.MODID, "textures/icons/eye_closed.png");
    private static final String HIDE_ICONS_TOOLTIP = "Click to hide or show all voice chat icons";

    private LegacyIconButton muteButton;
    private LegacyIconButton disableButton;
    private LegacyIconButton volumesButton;
    private LegacyIconButton hideIconsButton;
    private GuiButton groupButton;

    LegacyVoiceMenuScreen(VoiceClientManager manager, GuiScreen parent) {
        super(manager, parent, 195, 76, "Voice Chat");
    }

    @Override
    protected void buildGui() {
        addButton(new GuiButton(1, guiLeft + 6, guiTop + 21, 75, 20, "Settings"));
        groupButton = addButton(new GuiButton(2, guiLeft + panelWidth - 6 - 75, guiTop + 21, 75, 20, "Group"));
        int buttonY = guiTop + panelHeight - 26;
        muteButton = (LegacyIconButton) addButton(new LegacyIconButton(10, guiLeft + 6, buttonY, 20, 20, MICROPHONE_ICON, 16));
        disableButton = (LegacyIconButton) addButton(new LegacyIconButton(11, guiLeft + 28, buttonY, 20, 20, SPEAKER_ICON, 16));
        volumesButton = (LegacyIconButton) addButton(new LegacyIconButton(12, guiLeft + 50, buttonY, 20, 20, VOLUME_ICON, 16));
        hideIconsButton = (LegacyIconButton) addButton(new LegacyIconButton(13, guiLeft + panelWidth - 26, buttonY, 20, 20, SHOW_ICONS_ICON, 16));
        refreshButtons();
    }

    @Override
    protected void actionPerformed(GuiButton button) {
        if (button.id == 1) {
            mc.displayGuiScreen(new LegacyVoiceSettingsScreen(manager, this));
            return;
        }
        if (button.id == 2) {
            LegacyClientGroup group = manager.getCurrentGroup();
            if (group != null) {
                mc.displayGuiScreen(new LegacyGroupScreen(manager, this));
            } else {
                mc.displayGuiScreen(new LegacyJoinGroupScreen(manager, this));
            }
            return;
        }
        if (button.id == 10) {
            manager.setMicrophoneMuted(!manager.isMicrophoneMuted());
            refreshButtons();
            return;
        }
        if (button.id == 11) {
            manager.setVoiceDisabled(!manager.isVoiceDisabled());
            refreshButtons();
            return;
        }
        if (button.id == 12) {
            mc.displayGuiScreen(new LegacyAdjustVolumesScreen(manager, this));
            return;
        }
        if (button.id == 13) {
            manager.setHideIcons(!manager.isHideIcons());
            refreshButtons();
        }
    }

    @Override
    protected void drawOverlay(int mouseX, int mouseY, float partialTicks) {
        if (hideIconsButton != null && hideIconsButton.isHovered() && hideIconsButton.getTooltip() != null) {
            LegacyUiRender.INSTANCE.drawTooltip(fontRenderer, hideIconsButton.getTooltip(), mouseX, mouseY, width, height);
        }
    }

    private void refreshButtons() {
        muteButton.setIcon(manager.isMicrophoneMuted() ? MICROPHONE_OFF_ICON : MICROPHONE_ICON, manager.isMicrophoneMuted() ? 16 : 16);
        disableButton.setIcon(manager.isVoiceDisabled() ? SPEAKER_OFF_ICON : SPEAKER_ICON, 16);
        if (manager.isHideIcons()) {
            hideIconsButton.setIcon(HIDE_ICONS_ICON, 16);
        } else {
            hideIconsButton.setIcon(SHOW_ICONS_ICON, 16);
        }
        hideIconsButton.setTooltip(HIDE_ICONS_TOOLTIP);
        groupButton.enabled = manager.areGroupsSupported();
    }

}

class LegacyVoiceSettingsScreen extends LegacyScreenBase {

    private GuiButton activationButton;
    private GuiButton muteButton;
    private GuiButton disableButton;
    private GuiButton pushToTalkButton;
    private LegacySliderButton voiceVolumeSlider;
    private LegacySliderButton microphoneGainSlider;
    private LegacySliderButton thresholdSlider;

    LegacyVoiceSettingsScreen(VoiceClientManager manager, GuiScreen parent) {
        super(manager, parent, 248, 219, "Voice Chat Settings");
    }

    @Override
    protected void buildGui() {
        int left = guiLeft + 10;
        int y = guiTop + 20;

        voiceVolumeSlider = addSlider(new LegacySliderButton(1, left, y, panelWidth - 20, 0D, 3D, manager.getVoiceChatVolume(), "Voice Chat Volume") {
            @Override
            protected String formatValue(double value) {
                return Integer.toString((int) Math.round(value * 100D)) + "%";
            }

            @Override
            protected void onValueChanged(double value) {
                manager.setVoiceChatVolume(value);
            }
        });
        voiceVolumeSlider.setDarkStyle(true);
        y += 21;

        microphoneGainSlider = addSlider(new LegacySliderButton(2, left, y, panelWidth - 20, -40D, 24D, manager.getMicrophoneGain(), "Microphone Gain") {
            @Override
            protected String formatValue(double value) {
                return Integer.toString((int) Math.round(value)) + " dB";
            }

            @Override
            protected void onValueChanged(double value) {
                manager.setMicrophoneGain(value);
            }
        });
        microphoneGainSlider.setDarkStyle(true);
        y += 21;

        muteButton = addButton(new GuiButton(3, left, y, panelWidth - 20, 20, ""));
        y += 21;

        activationButton = addButton(new GuiButton(4, left, y, panelWidth - 20, 20, ""));
        y += 21;

        pushToTalkButton = addButton(new GuiButton(5, left, y, panelWidth - 20, 20, ""));
        y += 21;

        thresholdSlider = addSlider(new LegacySliderButton(6, left, y, panelWidth - 20, AudioSampleUtil.LOWEST_DB, 0D, manager.getVoiceActivationThreshold(), "Voice Activation") {
            @Override
            protected String formatValue(double value) {
                return Integer.toString((int) Math.round(value)) + " dB";
            }

            @Override
            protected void onValueChanged(double value) {
                manager.setVoiceActivationThreshold(value);
            }
        });
        y += 21;

        disableButton = addButton(new GuiButton(7, left, y, panelWidth - 20, 20, ""));
        y += 21;

        int devicesRowWidth = panelWidth - 20;
        int microphoneButtonWidth = (devicesRowWidth - 1) / 2;
        int speakerButtonWidth = devicesRowWidth - microphoneButtonWidth - 1;
        addButton(new GuiButton(8, left, y, microphoneButtonWidth, 20, "Select Microphone"));
        addButton(new GuiButton(9, left + microphoneButtonWidth + 1, y, speakerButtonWidth, 20, "Select Speaker"));
        y += 21;

        addButton(new GuiButton(10, left, panelHeight + guiTop - 30, panelWidth - 20, 20, "Done"));
        refreshButtons();
    }

    @Override
    protected void actionPerformed(GuiButton button) {
        if (button.id == 3) {
            manager.setMicrophoneMuted(!manager.isMicrophoneMuted());
            refreshButtons();
            return;
        }
        if (button.id == 4) {
            manager.cycleMicrophoneActivationType();
            refreshButtons();
            return;
        }
        if (button.id == 7) {
            manager.setVoiceDisabled(!manager.isVoiceDisabled());
            refreshButtons();
            return;
        }
        if (button.id == 8) {
            mc.displayGuiScreen(new LegacySelectMicrophoneScreen(manager, this));
            return;
        }
        if (button.id == 9) {
            mc.displayGuiScreen(new LegacySelectSpeakerScreen(manager, this));
            return;
        }
        if (button.id == 10) {
            back();
        }
    }

    private void refreshButtons() {
        MicrophoneActivationType type = manager.getMicrophoneActivationType();
        muteButton.displayString = "Mute Microphone: " + onOff(manager.isMicrophoneMuted());
        muteButton.enabled = type == MicrophoneActivationType.VOICE;
        activationButton.displayString = "Activation Type: " + type.getDisplayName();
        pushToTalkButton.displayString = "Press To Talk: " + manager.getPushToTalkKeyName();
        pushToTalkButton.enabled = false;
        disableButton.displayString = "Voice Chat: " + (manager.isVoiceDisabled() ? "Disabled" : "Enabled");
        thresholdSlider.drawButton = type == MicrophoneActivationType.VOICE;
        thresholdSlider.enabled = type == MicrophoneActivationType.VOICE;
    }

    private String onOff(boolean value) {
        return value ? "On" : "Off";
    }

}

class LegacyAdjustVolumesScreen extends LegacyScreenBase {

    private static final ResourceLocation OTHER_VOLUME_ICON = new ResourceLocation(SimpleVoiceChatMod.MODID, "textures/icons/other_volume.png");
    private static final ResourceLocation SPEAKER_ICON = new ResourceLocation(SimpleVoiceChatMod.MODID, "textures/icons/speaker.png");
    private static final ResourceLocation SPEAKER_OFF_ICON = new ResourceLocation(SimpleVoiceChatMod.MODID, "textures/icons/speaker_off.png");
    private static final ResourceLocation DISCONNECTED_ICON = new ResourceLocation(SimpleVoiceChatMod.MODID, "textures/icons/disconnected.png");

    private static final int VISIBLE_ROWS = 4;
    private static final int ROW_HEIGHT = 34;

    private final List<LegacyVolumeEntry> entries;
    private GuiTextField searchField;
    private String searchText;
    private int scrollOffset;

    LegacyAdjustVolumesScreen(VoiceClientManager manager, GuiScreen parent) {
        super(manager, parent, 236, 190, "Adjust Volume");
        this.entries = new ArrayList<LegacyVolumeEntry>();
        this.searchText = "";
        this.scrollOffset = 0;
    }

    @Override
    protected void buildGui() {
        String previousSearch = searchField == null ? searchText : searchField.getText();
        rebuildEntries();
        clampScrollOffset();
        searchField = new GuiTextField(fontRenderer, guiLeft + 16, guiTop + 28, panelWidth - 32, 16);
        searchField.setMaxStringLength(32);
        searchField.setEnableBackgroundDrawing(false);
        searchField.setText(previousSearch == null ? "" : previousSearch);
        searchText = searchField.getText();
        rebuildSliders();
    }

    @Override
    public void updateScreen() {
        searchField.updateCursorCounter();
        List<LegacyVolumeEntry> latest = createEntriesSnapshot();
        if (!entriesEqual(entries, latest)) {
            entries.clear();
            entries.addAll(latest);
            clampScrollOffset();
            rebuildSliders();
        }
    }

    @Override
    public void handleMouseInput() {
        super.handleMouseInput();
        int wheel = Mouse.getEventDWheel();
        if (wheel == 0) {
            return;
        }
        int maxOffset = Math.max(0, entries.size() - VISIBLE_ROWS);
        if (maxOffset <= 0) {
            return;
        }
        int nextOffset = scrollOffset + (wheel < 0 ? 1 : -1);
        if (nextOffset < 0) {
            nextOffset = 0;
        } else if (nextOffset > maxOffset) {
            nextOffset = maxOffset;
        }
        if (nextOffset != scrollOffset) {
            scrollOffset = nextOffset;
            rebuildSliders();
        }
    }

    @Override
    protected void actionPerformed(GuiButton button) {
    }

    @Override
    protected void keyTyped(char character, int keyCode) {
        if (searchField.textboxKeyTyped(character, keyCode)) {
            String latestSearch = searchField.getText();
            if (!safeEquals(searchText, latestSearch)) {
                searchText = latestSearch;
                rebuildEntries();
                scrollOffset = 0;
                clampScrollOffset();
                rebuildSliders();
            }
            return;
        }
        super.keyTyped(character, keyCode);
    }

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int mouseButton) {
        super.mouseClicked(mouseX, mouseY, mouseButton);
        searchField.mouseClicked(mouseX, mouseY, mouseButton);
    }

    @Override
    protected void drawOverlay(int mouseX, int mouseY, float partialTicks) {
        LegacyUiRender.INSTANCE.drawInset(guiLeft + 8, guiTop + 22, panelWidth - 16, panelHeight - 28);
        LegacyUiRender.INSTANCE.drawDarkPanel(guiLeft + 12, guiTop + 26, panelWidth - 24, 18, 0xFF4A4A4A);
        if (!searchField.isFocused() && (searchField.getText() == null || searchField.getText().length() == 0)) {
            fontRenderer.drawString("Search...", guiLeft + 16, guiTop + 31, 0xFFB0B0B0);
        }
        searchField.drawTextBox();

        int left = guiLeft + 8;
        int top = guiTop + 48;
        int end = Math.min(entries.size(), scrollOffset + VISIBLE_ROWS);

        if (entries.isEmpty()) {
            LegacyUiRender.INSTANCE.drawCenteredPlainString(fontRenderer, "No players found.", width / 2, guiTop + 90, 0xA0A0A0);
            return;
        }

        for (int i = scrollOffset; i < end; i++) {
            LegacyVolumeEntry entry = entries.get(i);
            int row = top + (i - scrollOffset) * ROW_HEIGHT;
            LegacyUiRender.INSTANCE.drawRowBackground(left + 2, row + 2, panelWidth - 20, ROW_HEIGHT - 4);
            drawEntryAvatar(entry, left + 8, row + 5);
            int color = entry.playerId != null && manager.isPlayerTalking(entry.playerId) ? 0x6DDA83 : 0xFFFFFF;
            fontRenderer.drawString(entry.name, left + 36, row + 12, color);
        }
    }

    private void rebuildEntries() {
        entries.clear();
        entries.addAll(createEntriesSnapshot());
    }

    private void rebuildSliders() {
        buttonList.clear();
        int left = guiLeft + 8;
        int top = guiTop + 48;
        int visibleRows = Math.min(VISIBLE_ROWS, Math.max(1, entries.size()));
        int end = Math.min(entries.size(), scrollOffset + visibleRows);

        for (int i = scrollOffset; i < end; i++) {
            final LegacyVolumeEntry entry = entries.get(i);
            int row = top + (i - scrollOffset) * ROW_HEIGHT;
            LegacySliderButton slider = addSlider(new LegacySliderButton(100 + (i - scrollOffset), left + 106, row + 7, 112, 0D, 3D, getEntryVolume(entry), "Volume") {
                @Override
                protected String formatValue(double value) {
                    return Integer.toString((int) Math.round(value * 100D)) + "%";
                }

                @Override
                protected void onValueChanged(double value) {
                    setEntryVolume(entry, value);
                }
            });
            slider.setDarkStyle(true);
        }
    }

    private List<LegacyVolumeEntry> createEntriesSnapshot() {
        List<LegacyVolumeEntry> snapshot = new ArrayList<LegacyVolumeEntry>();
        String filter = searchText == null ? "" : searchText.trim().toLowerCase();
        if (filter.length() == 0 || "other".contains(filter)) {
            snapshot.add(LegacyVolumeEntry.other());
        }

        Map<String, LegacyVolumeEntry> byName = new LinkedHashMap<String, LegacyVolumeEntry>();
        List<LegacyPlayerState> states = manager.getPlayerStates(false);
        for (int i = 0; i < states.size(); i++) {
            LegacyPlayerState state = states.get(i);
            byName.put(normalizeName(state.getName()), LegacyVolumeEntry.player(state.getUuid(), state.getName(), state.getName(), true));
        }

        List<EntityPlayer> worldPlayers = manager.getOtherPlayers();
        Collections.sort(worldPlayers, new Comparator<EntityPlayer>() {
            @Override
            public int compare(EntityPlayer a, EntityPlayer b) {
                return a.username.compareToIgnoreCase(b.username);
            }
        });

        for (int i = 0; i < worldPlayers.size(); i++) {
            EntityPlayer player = worldPlayers.get(i);
            String key = normalizeName(player.username);
            if (byName.containsKey(key)) {
                LegacyVolumeEntry existing = byName.get(key);
                byName.put(key, LegacyVolumeEntry.player(existing.playerId, existing.name, player.username, existing.voiceConnected));
                continue;
            }
            LegacyPlayerState state = manager.resolvePlayerState(player);
            if (state != null) {
                byName.put(key, LegacyVolumeEntry.player(state.getUuid(), state.getName(), player.username, true));
            } else {
                byName.put(key, LegacyVolumeEntry.player(player.getPersistentID(), player.username, player.username, false));
            }
        }

        List<LegacyVolumeEntry> players = new ArrayList<LegacyVolumeEntry>(byName.values());
        Collections.sort(players, new Comparator<LegacyVolumeEntry>() {
            @Override
            public int compare(LegacyVolumeEntry a, LegacyVolumeEntry b) {
                return a.name.compareToIgnoreCase(b.name);
            }
        });
        for (int i = 0; i < players.size(); i++) {
            LegacyVolumeEntry entry = players.get(i);
            if (filter.length() == 0 || entry.name.toLowerCase().contains(filter)) {
                snapshot.add(entry);
            }
        }
        return snapshot;
    }

    private void drawEntryAvatar(LegacyVolumeEntry entry, int x, int y) {
        if (entry.otherEntry) {
            LegacyUiRender.INSTANCE.drawIcon(mc, OTHER_VOLUME_ICON, x + 2, y + 3, 16, 22);
            return;
        }
        LegacyUiRender.INSTANCE.drawPlayerHead(mc, entry.skinName, x, y, 24);
        ResourceLocation icon = getEntryIcon(entry);
        if (icon != null) {
            LegacyUiRender.INSTANCE.drawIcon(mc, icon, x + 16, y + 14, 10, 10);
        }
    }

    private void clampScrollOffset() {
        int maxOffset = Math.max(0, entries.size() - VISIBLE_ROWS);
        if (scrollOffset > maxOffset) {
            scrollOffset = maxOffset;
        }
        if (scrollOffset < 0) {
            scrollOffset = 0;
        }
    }

    private double getEntryVolume(LegacyVolumeEntry entry) {
        return entry.otherEntry ? manager.getOtherPlayerVolume() : manager.getPlayerVolume(entry.playerId);
    }

    private void setEntryVolume(LegacyVolumeEntry entry, double value) {
        if (entry.otherEntry) {
            manager.setOtherPlayerVolume(value);
        } else {
            manager.setPlayerVolume(entry.playerId, value);
        }
    }

    private ResourceLocation getEntryIcon(LegacyVolumeEntry entry) {
        if (entry.otherEntry) {
            return null;
        }
        if (!entry.voiceConnected || manager.isPlayerDisconnected(entry.playerId)) {
            return DISCONNECTED_ICON;
        }
        if (getEntryVolume(entry) <= 0D || manager.isPlayerDisabled(entry.playerId)) {
            return SPEAKER_OFF_ICON;
        }
        return SPEAKER_ICON;
    }

    private boolean entriesEqual(List<LegacyVolumeEntry> first, List<LegacyVolumeEntry> second) {
        if (first.size() != second.size()) {
            return false;
        }
        for (int i = 0; i < first.size(); i++) {
            LegacyVolumeEntry a = first.get(i);
            LegacyVolumeEntry b = second.get(i);
            if (a.otherEntry != b.otherEntry) {
                return false;
            }
            if (!safeEquals(a.playerId, b.playerId) || !safeEquals(a.name, b.name) || a.voiceConnected != b.voiceConnected) {
                return false;
            }
        }
        return true;
    }

    private boolean safeEquals(Object a, Object b) {
        return a == b || (a != null && a.equals(b));
    }

    private String normalizeName(String name) {
        return name == null ? "" : name.toLowerCase();
    }

}

class LegacyJoinGroupScreen extends LegacyScreenBase {

    private static final ResourceLocation LOCK_ICON = new ResourceLocation(SimpleVoiceChatMod.MODID, "textures/icons_white/lock.png");
    private static final int VISIBLE_ROWS = 4;
    private static final int ROW_HEIGHT = 34;

    private int scrollOffset;
    private List<LegacyClientGroup> groups;

    LegacyJoinGroupScreen(VoiceClientManager manager, GuiScreen parent) {
        super(manager, parent, 236, 194, "Join or Create Group");
        this.scrollOffset = 0;
        this.groups = new ArrayList<LegacyClientGroup>();
    }

    @Override
    protected void buildGui() {
        groups = manager.getGroups();
        clampScrollOffset();
        int end = Math.min(groups.size(), scrollOffset + VISIBLE_ROWS);
        int top = guiTop + 28;

        for (int i = scrollOffset; i < end; i++) {
            addButton(new LegacyHitboxButton(100 + (i - scrollOffset), guiLeft + 10, top + (i - scrollOffset) * ROW_HEIGHT, panelWidth - 20, 28));
        }

        addButton(new GuiButton(903, guiLeft + 10, guiTop + panelHeight - 28, panelWidth - 20, 20, "Create Group"));
    }

    @Override
    public void updateScreen() {
        if (manager.getCurrentGroup() != null) {
            mc.displayGuiScreen(new LegacyGroupScreen(manager, parent));
            return;
        }
        List<LegacyClientGroup> latest = manager.getGroups();
        if (!sameGroups(groups, latest)) {
            groups = latest;
            clampScrollOffset();
            initGui();
        }
    }

    @Override
    public void handleMouseInput() {
        super.handleMouseInput();
        int wheel = Mouse.getEventDWheel();
        if (wheel == 0) {
            return;
        }
        int maxOffset = Math.max(0, groups.size() - VISIBLE_ROWS);
        if (maxOffset <= 0) {
            return;
        }
        int nextOffset = scrollOffset + (wheel < 0 ? 1 : -1);
        if (nextOffset < 0) {
            nextOffset = 0;
        } else if (nextOffset > maxOffset) {
            nextOffset = maxOffset;
        }
        if (nextOffset != scrollOffset) {
            scrollOffset = nextOffset;
            initGui();
        }
    }

    @Override
    protected void actionPerformed(GuiButton button) {
        if (button.id == 903) {
            mc.displayGuiScreen(new LegacyCreateGroupScreen(manager, this));
            return;
        }
        if (button.id >= 100 && button.id < 100 + VISIBLE_ROWS) {
            int actualIndex = scrollOffset + (button.id - 100);
            if (actualIndex >= 0 && actualIndex < groups.size()) {
                LegacyClientGroup group = groups.get(actualIndex);
                if (group.hasPassword()) {
                    mc.displayGuiScreen(new LegacyEnterGroupPasswordScreen(manager, this, group));
                } else {
                    manager.joinGroup(group.getId(), null);
                }
            }
        }
    }

    @Override
    protected void drawOverlay(int mouseX, int mouseY, float partialTicks) {
        LegacyUiRender.INSTANCE.drawInset(guiLeft + 10, guiTop + 24, panelWidth - 20, panelHeight - 58);
        if (groups.isEmpty()) {
            LegacyUiRender.INSTANCE.drawCenteredPlainString(fontRenderer, "No existing groups", width / 2, guiTop + 92, 0xA0A0A0);
            return;
        }
        int end = Math.min(groups.size(), scrollOffset + VISIBLE_ROWS);
        int rowTop = guiTop + 28;
        for (int i = scrollOffset; i < end; i++) {
            LegacyClientGroup group = groups.get(i);
            int row = rowTop + (i - scrollOffset) * ROW_HEIGHT;
            int rowLeft = guiLeft + 14;
            int rowWidth = panelWidth - 28;
            boolean hovered = mouseX >= rowLeft && mouseX < rowLeft + rowWidth && mouseY >= row && mouseY < row + 28;
            LegacyUiRender.INSTANCE.drawDarkPanel(rowLeft, row, rowWidth, 28, hovered ? 0xFF616161 : 0xFF545454);

            List<LegacyPlayerState> groupMembers = getGroupMembers(group);
            int avatarsEndX = rowLeft + rowWidth - 8;
            int avatarCount = Math.min(groupMembers.size(), 4);
            for (int avatarIndex = 0; avatarIndex < avatarCount; avatarIndex++) {
                LegacyPlayerState member = groupMembers.get(groupMembers.size() - avatarCount + avatarIndex);
                int avatarX = avatarsEndX - (avatarCount - avatarIndex) * 14;
                LegacyUiRender.INSTANCE.drawPlayerHead(mc, member.getName(), avatarX, row + 6, 12);
            }

            int textLeft = rowLeft + 8;
            if (group.hasPassword() || group.getType() == LegacyGroupType.ISOLATED) {
                int lockSize = group.getType() == LegacyGroupType.ISOLATED ? 14 : 12;
                int lockY = row + (28 - lockSize) / 2;
                LegacyUiRender.INSTANCE.drawIcon(mc, LOCK_ICON, textLeft, lockY, 16, lockSize);
                textLeft += lockSize + 3;
            }
            int textRight = avatarsEndX - avatarCount * 14 - 8;
            String groupName = LegacyTextUtil.trimToWidth(fontRenderer, group.getName(), Math.max(40, textRight - textLeft));
            fontRenderer.drawString(groupName, textLeft, row + 10, 0xFFFFFF);

            if (hovered && !groupMembers.isEmpty()) {
                LegacyUiRender.INSTANCE.drawTooltip(fontRenderer, joinNames(groupMembers), mouseX, mouseY, width, height);
            }
        }
        if (groups.size() > VISIBLE_ROWS) {
            String scrollText = Integer.toString(scrollOffset + 1) + "-" + Integer.toString(end) + " / " + Integer.toString(groups.size());
            LegacyUiRender.INSTANCE.drawCenteredPlainString(fontRenderer, scrollText, width / 2, guiTop + panelHeight - 16, 0x8F8F8F);
        }
    }

    private void clampScrollOffset() {
        int maxOffset = Math.max(0, groups.size() - VISIBLE_ROWS);
        if (scrollOffset < 0) {
            scrollOffset = 0;
        } else if (scrollOffset > maxOffset) {
            scrollOffset = maxOffset;
        }
    }

    private boolean sameGroups(List<LegacyClientGroup> first, List<LegacyClientGroup> second) {
        if (first.size() != second.size()) {
            return false;
        }
        for (int i = 0; i < first.size(); i++) {
            LegacyClientGroup a = first.get(i);
            LegacyClientGroup b = second.get(i);
            if (!a.getId().equals(b.getId()) || !a.getName().equals(b.getName()) || a.hasPassword() != b.hasPassword() || a.getType() != b.getType()) {
                return false;
            }
        }
        return true;
    }

    private List<LegacyPlayerState> getGroupMembers(LegacyClientGroup group) {
        List<LegacyPlayerState> states = manager.getPlayerStates(true);
        List<LegacyPlayerState> members = new ArrayList<LegacyPlayerState>();
        for (int i = 0; i < states.size(); i++) {
            LegacyPlayerState state = states.get(i);
            if (state.hasGroup() && group.getId().equals(state.getGroupId())) {
                members.add(state);
            }
        }
        return members;
    }

    private String joinNames(List<LegacyPlayerState> members) {
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < members.size(); i++) {
            if (i > 0) {
                builder.append(", ");
            }
            builder.append(members.get(i).getName());
        }
        return builder.toString();
    }

}

class LegacyCreateGroupScreen extends LegacyScreenBase {

    private GuiTextField groupNameField;
    private GuiTextField passwordField;
    private LegacyGroupType groupType;
    private GuiButton groupTypeButton;
    private GuiButton createButton;

    LegacyCreateGroupScreen(VoiceClientManager manager, GuiScreen parent) {
        super(manager, parent, 195, 160, "Create Group");
        this.groupType = LegacyGroupType.NORMAL;
    }

    @Override
    protected void buildGui() {
        groupNameField = new GuiTextField(fontRenderer, guiLeft + 8, guiTop + 32, panelWidth - 16, 20);
        groupNameField.setMaxStringLength(64);
        passwordField = new GuiTextField(fontRenderer, guiLeft + 8, guiTop + 70, panelWidth - 16, 20);
        passwordField.setMaxStringLength(64);
        groupTypeButton = addButton(new GuiButton(1, guiLeft + 8, guiTop + 108, panelWidth - 16, 20, ""));
        createButton = addButton(new GuiButton(2, guiLeft + 8, guiTop + panelHeight - 28, panelWidth - 16, 20, "Create"));
        refreshButtons();
    }

    @Override
    public void updateScreen() {
        groupNameField.updateCursorCounter();
        passwordField.updateCursorCounter();
        createButton.enabled = groupNameField.getText() != null && groupNameField.getText().trim().length() > 0;
        if (manager.getCurrentGroup() != null) {
            mc.displayGuiScreen(new LegacyGroupScreen(manager, parent));
        }
    }

    @Override
    protected void actionPerformed(GuiButton button) {
        if (button.id == 1) {
            groupType = groupType.next();
            refreshButtons();
            return;
        }
        if (button.id == 2) {
            manager.createGroup(groupNameField.getText(), passwordField.getText(), groupType);
        }
    }

    @Override
    protected void keyTyped(char character, int keyCode) {
        if (groupNameField.textboxKeyTyped(character, keyCode) || passwordField.textboxKeyTyped(character, keyCode)) {
            return;
        }
        super.keyTyped(character, keyCode);
    }

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int mouseButton) {
        super.mouseClicked(mouseX, mouseY, mouseButton);
        groupNameField.mouseClicked(mouseX, mouseY, mouseButton);
        passwordField.mouseClicked(mouseX, mouseY, mouseButton);
    }

    @Override
    protected void drawOverlay(int mouseX, int mouseY, float partialTicks) {
        fontRenderer.drawString("Group Name", guiLeft + 8, guiTop + 19, 0x404040);
        fontRenderer.drawString("Password (Optional)", guiLeft + 8, guiTop + 57, 0x404040);
        groupNameField.drawTextBox();
        passwordField.drawTextBox();
    }

    private void refreshButtons() {
        groupTypeButton.displayString = "Group Type: " + groupType.getDisplayName();
    }

}

class LegacyEnterGroupPasswordScreen extends LegacyScreenBase {

    private final LegacyClientGroup group;
    private GuiTextField passwordField;

    LegacyEnterGroupPasswordScreen(VoiceClientManager manager, GuiScreen parent, LegacyClientGroup group) {
        super(manager, parent, 195, 84, "Enter Group Password");
        this.group = group;
    }

    @Override
    protected void buildGui() {
        passwordField = new GuiTextField(fontRenderer, guiLeft + 8, guiTop + 24, panelWidth - 16, 20);
        passwordField.setMaxStringLength(64);
        addButton(new GuiButton(1, guiLeft + 8, guiTop + panelHeight - 28, panelWidth - 16, 20, "Join"));
    }

    @Override
    public void updateScreen() {
        passwordField.updateCursorCounter();
        if (manager.getCurrentGroup() != null) {
            mc.displayGuiScreen(new LegacyGroupScreen(manager, parent));
        }
    }

    @Override
    protected void actionPerformed(GuiButton button) {
        if (button.id == 1) {
            manager.joinGroup(group.getId(), passwordField.getText());
        }
    }

    @Override
    protected void keyTyped(char character, int keyCode) {
        if (passwordField.textboxKeyTyped(character, keyCode)) {
            return;
        }
        super.keyTyped(character, keyCode);
    }

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int mouseButton) {
        super.mouseClicked(mouseX, mouseY, mouseButton);
        passwordField.mouseClicked(mouseX, mouseY, mouseButton);
    }

    @Override
    protected void drawOverlay(int mouseX, int mouseY, float partialTicks) {
        passwordField.drawTextBox();
    }

}

class LegacyGroupScreen extends LegacyScreenBase {

    private static final ResourceLocation MICROPHONE_ICON = new ResourceLocation(SimpleVoiceChatMod.MODID, "textures/icons/microphone.png");
    private static final ResourceLocation MICROPHONE_OFF_ICON = new ResourceLocation(SimpleVoiceChatMod.MODID, "textures/icons/microphone_off.png");
    private static final ResourceLocation SPEAKER_ICON = new ResourceLocation(SimpleVoiceChatMod.MODID, "textures/icons/speaker.png");
    private static final ResourceLocation SPEAKER_OFF_ICON = new ResourceLocation(SimpleVoiceChatMod.MODID, "textures/icons/speaker_off.png");
    private static final ResourceLocation GROUP_HUD_BUTTON_ICON = new ResourceLocation(SimpleVoiceChatMod.MODID, "textures/icons/group_hud_button.png");
    private static final ResourceLocation LEAVE_ICON = new ResourceLocation(SimpleVoiceChatMod.MODID, "textures/icons/leave.png");
    private static final ResourceLocation DISCONNECTED_ICON = new ResourceLocation(SimpleVoiceChatMod.MODID, "textures/icons/disconnected.png");
    private static final ResourceLocation TALK_OUTLINE_ICON = new ResourceLocation(SimpleVoiceChatMod.MODID, "textures/icons/talk_outline.png");
    private static final ResourceLocation SPEAKER_SMALL_OFF_ICON = new ResourceLocation(SimpleVoiceChatMod.MODID, "textures/icons/speaker_small_off.png");
    private static final String GROUP_HUD_HIDE_TOOLTIP = "Click to hide the group HUD";
    private static final String GROUP_HUD_SHOW_TOOLTIP = "Click to show the group HUD";

    private static final int VISIBLE_ROWS = 4;
    private static final int ROW_HEIGHT = 34;

    private int scrollOffset;
    private List<LegacyPlayerState> members;
    private final List<LegacySliderButton> memberVolumeSliders;
    private LegacyIconButton muteButton;
    private LegacyIconButton disableButton;
    private LegacyIconButton groupHudButton;

    LegacyGroupScreen(VoiceClientManager manager, GuiScreen parent) {
        super(manager, parent, 236, 194, "");
        this.scrollOffset = 0;
        this.members = new ArrayList<LegacyPlayerState>();
        this.memberVolumeSliders = new ArrayList<LegacySliderButton>();
    }

    @Override
    protected void buildGui() {
        members = manager.getCurrentGroupMembers(true);
        memberVolumeSliders.clear();
        clampScrollOffset();
        int buttonY = guiTop + panelHeight - 28;
        muteButton = (LegacyIconButton) addButton(new LegacyIconButton(1, guiLeft + 8, buttonY, 20, 20, MICROPHONE_ICON, 16));
        disableButton = (LegacyIconButton) addButton(new LegacyIconButton(2, guiLeft + 30, buttonY, 20, 20, SPEAKER_ICON, 16));
        groupHudButton = (LegacyIconButton) addButton(new LegacyIconButton(3, guiLeft + 52, buttonY, 20, 20, GROUP_HUD_BUTTON_ICON, 16));
        addButton(new LegacyIconButton(4, guiLeft + panelWidth - 28, buttonY, 20, 20, LEAVE_ICON, 16));
        int end = Math.min(members.size(), scrollOffset + VISIBLE_ROWS);
        int rowTop = guiTop + 32;
        for (int i = scrollOffset; i < end; i++) {
            final LegacyPlayerState state = members.get(i);
            LegacySliderButton slider = addSlider(new LegacySliderButton(100 + (i - scrollOffset), guiLeft + panelWidth - 96, rowTop + (i - scrollOffset) * ROW_HEIGHT + 5, 86, 0D, 3D, manager.getPlayerVolume(state.getUuid()), "Boost") {
                @Override
                protected String formatValue(double value) {
                    return Integer.toString((int) Math.round(value * 100D)) + "%";
                }

                @Override
                protected void onValueChanged(double value) {
                    manager.setPlayerVolume(state.getUuid(), value);
                }
            });
            slider.setDarkStyle(true);
            slider.drawButton = false;
            slider.enabled = false;
            memberVolumeSliders.add(slider);
        }
        refreshButtons();
    }

    @Override
    public void updateScreen() {
        if (manager.getCurrentGroup() == null) {
            mc.displayGuiScreen(new LegacyJoinGroupScreen(manager, parent));
            return;
        }
        List<LegacyPlayerState> latestMembers = manager.getCurrentGroupMembers(true);
        if (!sameMembers(members, latestMembers)) {
            members = latestMembers;
            clampScrollOffset();
            initGui();
        }
    }

    @Override
    public void handleMouseInput() {
        super.handleMouseInput();
        int wheel = Mouse.getEventDWheel();
        if (wheel == 0) {
            return;
        }
        int maxOffset = Math.max(0, members.size() - VISIBLE_ROWS);
        if (maxOffset <= 0) {
            return;
        }
        int nextOffset = scrollOffset + (wheel < 0 ? 1 : -1);
        if (nextOffset < 0) {
            nextOffset = 0;
        } else if (nextOffset > maxOffset) {
            nextOffset = maxOffset;
        }
        if (nextOffset != scrollOffset) {
            scrollOffset = nextOffset;
            initGui();
        }
    }

    @Override
    protected void actionPerformed(GuiButton button) {
        if (button.id == 1) {
            manager.setMicrophoneMuted(!manager.isMicrophoneMuted());
            refreshButtons();
            return;
        }
        if (button.id == 2) {
            manager.setVoiceDisabled(!manager.isVoiceDisabled());
            refreshButtons();
            return;
        }
        if (button.id == 3) {
            manager.setShowGroupHud(!manager.isShowGroupHud());
            refreshButtons();
            return;
        }
        if (button.id == 4) {
            manager.leaveGroup();
            mc.displayGuiScreen(new LegacyJoinGroupScreen(manager, parent));
            return;
        }
    }

    @Override
    protected void drawOverlay(int mouseX, int mouseY, float partialTicks) {
        LegacyClientGroup group = manager.getCurrentGroup();
        if (group != null) {
            LegacyUiRender.INSTANCE.drawCenteredPlainString(fontRenderer, group.getName(), width / 2, guiTop + 8, 0x404040);
        }
        LegacyUiRender.INSTANCE.drawInset(guiLeft + 8, guiTop + 28, panelWidth - 16, panelHeight - 62);

        members = manager.getCurrentGroupMembers(true);
        if (members.isEmpty()) {
            LegacyUiRender.INSTANCE.drawCenteredPlainString(fontRenderer, "This group is empty.", width / 2, guiTop + 92, 0xA0A0A0);
            return;
        }

        int end = Math.min(members.size(), scrollOffset + VISIBLE_ROWS);
        int rowTop = guiTop + 32;
        for (int i = scrollOffset; i < end; i++) {
            LegacyPlayerState state = members.get(i);
            LegacySliderButton slider = memberVolumeSliders.get(i - scrollOffset);
            int row = rowTop + (i - scrollOffset) * ROW_HEIGHT;
            boolean rowHovered = mouseX >= guiLeft + 10 && mouseX < guiLeft + panelWidth - 10 && mouseY >= row && mouseY < row + 30;
            boolean showSlider = rowHovered || slider.isDragging();
            LegacyUiRender.INSTANCE.drawRowBackground(guiLeft + 10, row, panelWidth - 20, 30);
            LegacyUiRender.INSTANCE.drawPlayerHead(mc, state.getName(), guiLeft + 14, row + 3, 24);
            if (manager.isPlayerTalking(state.getUuid())) {
                LegacyUiRender.INSTANCE.drawOutline(guiLeft + 14, row + 3, 24, 0xFFFFFFFF);
            }
            if (state.isDisconnected()) {
                LegacyUiRender.INSTANCE.drawIcon(mc, DISCONNECTED_ICON, guiLeft + 26, row + 15, 16, 14);
            } else if (state.isDisabled()) {
                LegacyUiRender.INSTANCE.drawIcon(mc, SPEAKER_SMALL_OFF_ICON, guiLeft + 26, row + 15, 16, 14);
            }
            slider.xPosition = guiLeft + panelWidth - 96;
            slider.yPosition = row + 5;
            slider.drawButton = showSlider;
            slider.enabled = showSlider;
            int nameMaxWidth = showSlider ? slider.xPosition - (guiLeft + 42) - 6 : panelWidth - 72;
            drawString(fontRenderer, LegacyTextUtil.trimToWidth(fontRenderer, state.getName(), nameMaxWidth), guiLeft + 42, row + 11, 0xFFFFFF);
        }
        if (groupHudButton != null && groupHudButton.isHovered() && groupHudButton.getTooltip() != null) {
            LegacyUiRender.INSTANCE.drawTooltip(fontRenderer, groupHudButton.getTooltip(), mouseX, mouseY, width, height);
        }
        if (members.size() > VISIBLE_ROWS) {
            String scrollText = Integer.toString(scrollOffset + 1) + "-" + Integer.toString(end) + " / " + Integer.toString(members.size());
            LegacyUiRender.INSTANCE.drawCenteredPlainString(fontRenderer, scrollText, width / 2, guiTop + panelHeight - 16, 0x8F8F8F);
        }
    }

    private void refreshButtons() {
        muteButton.setIcon(manager.isMicrophoneMuted() ? MICROPHONE_OFF_ICON : MICROPHONE_ICON, 16);
        disableButton.setIcon(manager.isVoiceDisabled() ? SPEAKER_OFF_ICON : SPEAKER_ICON, 16);
        if (manager.isShowGroupHud()) {
            groupHudButton.setIconRegion(GROUP_HUD_BUTTON_ICON, 32, 0.5D, 0D, 1D, 0.5D);
            groupHudButton.setTooltip(GROUP_HUD_HIDE_TOOLTIP);
        } else {
            groupHudButton.setIconRegion(GROUP_HUD_BUTTON_ICON, 32, 0D, 0D, 0.5D, 0.5D);
            groupHudButton.setTooltip(GROUP_HUD_SHOW_TOOLTIP);
        }
    }

    private void clampScrollOffset() {
        int maxOffset = Math.max(0, members.size() - VISIBLE_ROWS);
        if (scrollOffset < 0) {
            scrollOffset = 0;
        } else if (scrollOffset > maxOffset) {
            scrollOffset = maxOffset;
        }
    }

    private boolean sameMembers(List<LegacyPlayerState> first, List<LegacyPlayerState> second) {
        if (first.size() != second.size()) {
            return false;
        }
        for (int i = 0; i < first.size(); i++) {
            LegacyPlayerState a = first.get(i);
            LegacyPlayerState b = second.get(i);
            if (!a.getUuid().equals(b.getUuid()) || a.isDisabled() != b.isDisabled() || a.isDisconnected() != b.isDisconnected() || !a.getName().equals(b.getName())) {
                return false;
            }
        }
        return true;
    }

}

abstract class LegacySelectAudioDeviceScreen extends LegacyScreenBase {

    private static final ResourceLocation DEVICE_SELECTED_ICON = new ResourceLocation(SimpleVoiceChatMod.MODID, "textures/icons/device_selected.png");
    private static final int VISIBLE_ROWS = 4;
    private static final int ROW_HEIGHT = 34;
    private int scrollOffset;
    private List<LegacyAudioDevice> devices;

    LegacySelectAudioDeviceScreen(VoiceClientManager manager, GuiScreen parent, String title) {
        super(manager, parent, 236, 194, title);
        this.scrollOffset = 0;
        this.devices = new ArrayList<LegacyAudioDevice>();
    }

    @Override
    protected void buildGui() {
        devices = loadDevices();
        clampScrollOffset();
        int end = Math.min(devices.size(), scrollOffset + VISIBLE_ROWS);
        int top = guiTop + 28;

        for (int i = scrollOffset; i < end; i++) {
            addButton(new LegacyHitboxButton(100 + (i - scrollOffset), guiLeft + 10, top + (i - scrollOffset) * ROW_HEIGHT, panelWidth - 20, 28));
        }

        addButton(new GuiButton(900, guiLeft + 10, guiTop + panelHeight - 28, panelWidth - 20, 20, "Back"));
    }

    @Override
    protected void actionPerformed(GuiButton button) {
        if (button.id == 900) {
            back();
            return;
        }
        if (button.id >= 100 && button.id < 100 + VISIBLE_ROWS) {
            int actualIndex = scrollOffset + (button.id - 100);
            if (actualIndex >= 0 && actualIndex < devices.size()) {
                selectDevice(devices.get(actualIndex));
                initGui();
            }
        }
    }

    @Override
    public void updateScreen() {
        List<LegacyAudioDevice> latest = loadDevices();
        if (!sameDevices(devices, latest)) {
            devices = latest;
            clampScrollOffset();
            initGui();
        }
    }

    @Override
    public void handleMouseInput() {
        super.handleMouseInput();
        int wheel = Mouse.getEventDWheel();
        if (wheel == 0) {
            return;
        }
        int maxOffset = Math.max(0, devices.size() - VISIBLE_ROWS);
        if (maxOffset <= 0) {
            return;
        }
        int nextOffset = scrollOffset + (wheel < 0 ? 1 : -1);
        if (nextOffset < 0) {
            nextOffset = 0;
        } else if (nextOffset > maxOffset) {
            nextOffset = maxOffset;
        }
        if (nextOffset != scrollOffset) {
            scrollOffset = nextOffset;
            initGui();
        }
    }

    @Override
    protected void drawOverlay(int mouseX, int mouseY, float partialTicks) {
        LegacyUiRender.INSTANCE.drawInset(guiLeft + 10, guiTop + 24, panelWidth - 20, panelHeight - 58);
        if (devices.isEmpty()) {
            LegacyUiRender.INSTANCE.drawCenteredPlainString(fontRenderer, getEmptyMessage(), width / 2, guiTop + 90, 0xA0A0A0);
            return;
        }

        int end = Math.min(devices.size(), scrollOffset + VISIBLE_ROWS);
        int top = guiTop + 28;
        for (int i = scrollOffset; i < end; i++) {
            LegacyAudioDevice device = devices.get(i);
            int row = top + (i - scrollOffset) * ROW_HEIGHT;
            LegacyUiRender.INSTANCE.drawRowBackground(guiLeft + 10, row, panelWidth - 20, 28);
            LegacyUiRender.INSTANCE.drawIcon(mc, getDeviceTypeIcon(), guiLeft + 14, row + 6, 16, 16);
            if (device.isSelected()) {
                LegacyUiRender.INSTANCE.drawIcon(mc, DEVICE_SELECTED_ICON, guiLeft + 14, row + 6, 16, 16);
            }
            int textWidth = panelWidth - 20 - 40 - 8;
            String deviceName = LegacyTextUtil.trimToWidth(fontRenderer, LegacyTextUtil.toAsciiDeviceText(device.getName()), textWidth);
            fontRenderer.drawString(deviceName, guiLeft + 38, row + 7, 0xFFFFFF);
            if (device.isDefaultDevice()) {
                fontRenderer.drawString("System Default", guiLeft + 38, row + 17, 0x8F8F8F);
            } else if (device.getDescription() != null && device.getDescription().length() > 0) {
                String description = LegacyTextUtil.trimToWidth(fontRenderer, LegacyTextUtil.toAsciiDeviceText(device.getDescription()), textWidth);
                fontRenderer.drawString(description, guiLeft + 38, row + 17, 0x8F8F8F);
            }
        }
        if (devices.size() > VISIBLE_ROWS) {
            String scrollText = Integer.toString(scrollOffset + 1) + "-" + Integer.toString(end) + " / " + Integer.toString(devices.size());
            LegacyUiRender.INSTANCE.drawCenteredPlainString(fontRenderer, scrollText, width / 2, guiTop + panelHeight - 16, 0x8F8F8F);
        }
    }

    private void clampScrollOffset() {
        int maxOffset = Math.max(0, devices.size() - VISIBLE_ROWS);
        if (scrollOffset < 0) {
            scrollOffset = 0;
        } else if (scrollOffset > maxOffset) {
            scrollOffset = maxOffset;
        }
    }

    private boolean sameDevices(List<LegacyAudioDevice> first, List<LegacyAudioDevice> second) {
        if (first.size() != second.size()) {
            return false;
        }
        for (int i = 0; i < first.size(); i++) {
            LegacyAudioDevice a = first.get(i);
            LegacyAudioDevice b = second.get(i);
            if (a.isSelected() != b.isSelected() || a.isDefaultDevice() != b.isDefaultDevice()) {
                return false;
            }
            if (!safeEquals(a.getName(), b.getName()) || !safeEquals(a.getDescription(), b.getDescription())) {
                return false;
            }
        }
        return true;
    }

    private boolean safeEquals(Object a, Object b) {
        return a == b || (a != null && a.equals(b));
    }

    protected abstract List<LegacyAudioDevice> loadDevices();

    protected abstract void selectDevice(LegacyAudioDevice device);

    protected abstract String getEmptyMessage();

    protected abstract ResourceLocation getDeviceTypeIcon();

}

class LegacySelectMicrophoneScreen extends LegacySelectAudioDeviceScreen {

    LegacySelectMicrophoneScreen(VoiceClientManager manager, GuiScreen parent) {
        super(manager, parent, "Select Microphone");
    }

    @Override
    protected List<LegacyAudioDevice> loadDevices() {
        return manager.getAvailableMicrophones();
    }

    @Override
    protected void selectDevice(LegacyAudioDevice device) {
        manager.setSelectedMicrophone(device.isDefaultDevice() ? "" : device.getName());
    }

    @Override
    protected String getEmptyMessage() {
        return "No microphone available";
    }

    @Override
    protected ResourceLocation getDeviceTypeIcon() {
        return new ResourceLocation(SimpleVoiceChatMod.MODID, "textures/icons/microphone.png");
    }

}

class LegacySelectSpeakerScreen extends LegacySelectAudioDeviceScreen {

    LegacySelectSpeakerScreen(VoiceClientManager manager, GuiScreen parent) {
        super(manager, parent, "Select Speaker");
    }

    @Override
    protected List<LegacyAudioDevice> loadDevices() {
        return manager.getAvailableSpeakers();
    }

    @Override
    protected void selectDevice(LegacyAudioDevice device) {
        manager.setSelectedSpeaker(device.isDefaultDevice() ? "" : device.getName());
    }

    @Override
    protected String getEmptyMessage() {
        return "No speaker available";
    }

    @Override
    protected ResourceLocation getDeviceTypeIcon() {
        return new ResourceLocation(SimpleVoiceChatMod.MODID, "textures/icons/speaker.png");
    }

}

class LegacyVolumeEntry {

    final UUID playerId;
    final String name;
    final String skinName;
    final boolean otherEntry;
    final boolean voiceConnected;

    LegacyVolumeEntry(UUID playerId, String name, String skinName, boolean otherEntry, boolean voiceConnected) {
        this.playerId = playerId;
        this.name = name;
        this.skinName = skinName;
        this.otherEntry = otherEntry;
        this.voiceConnected = voiceConnected;
    }

    static LegacyVolumeEntry other() {
        return new LegacyVolumeEntry(VoiceClientManager.OTHER_VOLUME_ID, "Other", null, true, true);
    }

    static LegacyVolumeEntry player(UUID playerId, String name, String skinName, boolean voiceConnected) {
        return new LegacyVolumeEntry(playerId, name, skinName, false, voiceConnected);
    }

}

class LegacyTextUtil {

    private static final char[] MOJIBAKE_MARKERS = new char[]{'\u00D0', '\u00D1', '\u00C3', '\u00C2', '\uFFFD'};

    static String normalizeDisplayText(String text) {
        if (text == null || text.length() == 0) {
            return "";
        }
        String best = text;
        String[] charsets = new String[]{"Windows-1252", "ISO-8859-1", "Windows-1251", "CP866"};
        for (int i = 0; i < charsets.length; i++) {
            String repaired = tryRepair(text, charsets[i]);
            if (looksBetter(best, repaired)) {
                best = repaired;
            }
        }
        return best;
    }

    static String toAsciiDeviceText(String text) {
        return transliterateCyrillic(normalizeDisplayText(text));
    }

    static String trimToWidth(net.minecraft.client.gui.FontRenderer fontRenderer, String text, int maxWidth) {
        if (fontRenderer == null || text == null) {
            return "";
        }
        if (fontRenderer.getStringWidth(text) <= maxWidth) {
            return text;
        }
        String ellipsis = "...";
        int ellipsisWidth = fontRenderer.getStringWidth(ellipsis);
        if (ellipsisWidth >= maxWidth) {
            return "";
        }
        int end = text.length();
        while (end > 0 && fontRenderer.getStringWidth(text.substring(0, end)) + ellipsisWidth > maxWidth) {
            end--;
        }
        return text.substring(0, end) + ellipsis;
    }

    private static boolean looksMojibake(String text) {
        for (int i = 0; i < MOJIBAKE_MARKERS.length; i++) {
            if (text.indexOf(MOJIBAKE_MARKERS[i]) >= 0) {
                return true;
            }
        }
        return false;
    }

    private static String tryRepair(String text, String sourceCharset) {
        try {
            return new String(text.getBytes(sourceCharset), "UTF-8");
        } catch (Exception e) {
            return text;
        }
    }

    private static boolean looksBetter(String original, String candidate) {
        return score(candidate) > score(original);
    }

    private static int countMojibake(String text) {
        int count = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            for (int j = 0; j < MOJIBAKE_MARKERS.length; j++) {
                if (c == MOJIBAKE_MARKERS[j]) {
                    count++;
                    break;
                }
            }
        }
        return count;
    }

    private static boolean containsCyrillic(String text) {
        for (int i = 0; i < text.length(); i++) {
            Character.UnicodeBlock block = Character.UnicodeBlock.of(text.charAt(i));
            if (block == Character.UnicodeBlock.CYRILLIC || block == Character.UnicodeBlock.CYRILLIC_SUPPLEMENTARY) {
                return true;
            }
        }
        return false;
    }

    private static String transliterateCyrillic(String text) {
        if (text == null || text.length() == 0) {
            return "";
        }
        StringBuilder builder = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            builder.append(transliterateChar(text.charAt(i)));
        }
        return builder.toString();
    }

    private static String transliterateChar(char c) {
        switch (c) {
            case '\u0410': return "A";
            case '\u0430': return "a";
            case '\u0411': return "B";
            case '\u0431': return "b";
            case '\u0412': return "V";
            case '\u0432': return "v";
            case '\u0413': return "G";
            case '\u0433': return "g";
            case '\u0414': return "D";
            case '\u0434': return "d";
            case '\u0415': return "E";
            case '\u0435': return "e";
            case '\u0401': return "Yo";
            case '\u0451': return "yo";
            case '\u0416': return "Zh";
            case '\u0436': return "zh";
            case '\u0417': return "Z";
            case '\u0437': return "z";
            case '\u0418': return "I";
            case '\u0438': return "i";
            case '\u0419': return "Y";
            case '\u0439': return "y";
            case '\u041A': return "K";
            case '\u043A': return "k";
            case '\u041B': return "L";
            case '\u043B': return "l";
            case '\u041C': return "M";
            case '\u043C': return "m";
            case '\u041D': return "N";
            case '\u043D': return "n";
            case '\u041E': return "O";
            case '\u043E': return "o";
            case '\u041F': return "P";
            case '\u043F': return "p";
            case '\u0420': return "R";
            case '\u0440': return "r";
            case '\u0421': return "S";
            case '\u0441': return "s";
            case '\u0422': return "T";
            case '\u0442': return "t";
            case '\u0423': return "U";
            case '\u0443': return "u";
            case '\u0424': return "F";
            case '\u0444': return "f";
            case '\u0425': return "Kh";
            case '\u0445': return "kh";
            case '\u0426': return "Ts";
            case '\u0446': return "ts";
            case '\u0427': return "Ch";
            case '\u0447': return "ch";
            case '\u0428': return "Sh";
            case '\u0448': return "sh";
            case '\u0429': return "Sch";
            case '\u0449': return "sch";
            case '\u042A': return "";
            case '\u044A': return "";
            case '\u042B': return "Y";
            case '\u044B': return "y";
            case '\u042C': return "";
            case '\u044C': return "";
            case '\u042D': return "E";
            case '\u044D': return "e";
            case '\u042E': return "Yu";
            case '\u044E': return "yu";
            case '\u042F': return "Ya";
            case '\u044F': return "ya";
            default: return Character.toString(c);
        }
    }

    private static int score(String text) {
        int score = 0;
        score -= countMojibake(text) * 3;
        score -= countSuspiciousPairs(text) * 2;
        if (containsCyrillic(text)) {
            score += 6;
        }
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (Character.isLetterOrDigit(c) || Character.isSpaceChar(c) || "()-_.,®".indexOf(c) >= 0) {
                score++;
            }
        }
        return score;
    }

    private static int countSuspiciousPairs(String text) {
        int count = 0;
        for (int i = 0; i < text.length() - 1; i++) {
            char first = text.charAt(i);
            char second = text.charAt(i + 1);
            if ((first == '\u0420' || first == '\u0421') && !Character.isSpaceChar(second) && second != '(' && second != ')') {
                Character.UnicodeBlock block = Character.UnicodeBlock.of(second);
                if (block == Character.UnicodeBlock.CYRILLIC || block == Character.UnicodeBlock.LATIN_1_SUPPLEMENT || block == Character.UnicodeBlock.GENERAL_PUNCTUATION) {
                    count++;
                }
            }
        }
        return count;
    }

}

class LegacyIconButton extends GuiButton {

    private ResourceLocation icon;
    private int sourceSize;
    private double uMin;
    private double vMin;
    private double uMax;
    private double vMax;
    private String tooltip;

    LegacyIconButton(int id, int x, int y, int width, int height, ResourceLocation icon, int sourceSize) {
        super(id, x, y, width, height, "");
        this.icon = icon;
        this.sourceSize = sourceSize;
        this.uMin = 0D;
        this.vMin = 0D;
        this.uMax = 1D;
        this.vMax = 1D;
    }

    void setIcon(ResourceLocation icon, int sourceSize) {
        this.icon = icon;
        this.sourceSize = sourceSize;
        this.uMin = 0D;
        this.vMin = 0D;
        this.uMax = 1D;
        this.vMax = 1D;
    }

    void setIconRegion(ResourceLocation icon, int sourceSize, double uMin, double vMin, double uMax, double vMax) {
        this.icon = icon;
        this.sourceSize = sourceSize;
        this.uMin = uMin;
        this.vMin = vMin;
        this.uMax = uMax;
        this.vMax = vMax;
    }

    void setTooltip(String tooltip) {
        this.tooltip = tooltip;
    }

    String getTooltip() {
        return tooltip;
    }

    boolean isHovered() {
        return field_82253_i;
    }

    @Override
    public void drawButton(Minecraft minecraft, int mouseX, int mouseY) {
        if (!drawButton) {
            return;
        }
        field_82253_i = mouseX >= xPosition && mouseY >= yPosition && mouseX < xPosition + width && mouseY < yPosition + height;
        int background = !enabled ? 0xFF606060 : (field_82253_i ? 0xFF9E9E9E : 0xFF7B7B7B);
        LegacyUiRender.INSTANCE.drawButtonPanel(xPosition, yPosition, width, height, background);
        if (icon != null) {
            int targetSize = Math.min(width - 4, height - 4);
            LegacyUiRender.INSTANCE.drawIcon(minecraft, icon, xPosition + (width - targetSize) / 2, yPosition + (height - targetSize) / 2, sourceSize, targetSize, uMin, vMin, uMax, vMax);
        }
    }

}

class LegacyHitboxButton extends GuiButton {

    LegacyHitboxButton(int id, int x, int y, int width, int height) {
        super(id, x, y, width, height, "");
    }

    @Override
    public void drawButton(Minecraft minecraft, int mouseX, int mouseY) {
        field_82253_i = mouseX >= xPosition && mouseY >= yPosition && mouseX < xPosition + width && mouseY < yPosition + height;
    }

}

abstract class LegacySliderButton extends GuiButton {

    private final double minimumValue;
    private final double maximumValue;
    private final String prefix;
    private boolean darkStyle;
    private boolean dragging;
    private double currentValue;

    LegacySliderButton(int id, int x, int y, int width, double minimumValue, double maximumValue, double currentValue, String prefix) {
        super(id, x, y, width, 20, "");
        this.minimumValue = minimumValue;
        this.maximumValue = maximumValue;
        this.prefix = prefix;
        this.darkStyle = false;
        this.dragging = false;
        this.currentValue = clamp(currentValue, minimumValue, maximumValue);
        updateDisplay();
    }

    @Override
    public void drawButton(Minecraft minecraft, int mouseX, int mouseY) {
        if (!drawButton) {
            return;
        }

        field_82253_i = mouseX >= xPosition && mouseY >= yPosition && mouseX < xPosition + width && mouseY < yPosition + height;
        if (darkStyle) {
            LegacyUiRender.INSTANCE.drawDarkPanel(xPosition, yPosition, width, height, enabled ? 0xFF3F3F3F : 0xFF363636);
        } else {
            LegacyUiRender.INSTANCE.drawButtonPanel(xPosition, yPosition, width, height, enabled ? 0xFF4A4A4A : 0xFF363636);
        }

        int trackLeft = xPosition + 4;
        int trackTop = yPosition + 13;
        int trackWidth = width - 8;
        drawRect(trackLeft, trackTop, trackLeft + trackWidth, trackTop + 2, 0xFF7F7F7F);

        int knobX = trackLeft + (int) Math.round(normalizedValue() * (trackWidth - 6));
        drawRect(knobX, yPosition + 10, knobX + 6, yPosition + 16, enabled ? 0xFFE2E2E2 : 0xFF9B9B9B);
        drawCenteredString(minecraft.fontRenderer, displayString, xPosition + width / 2, yPosition + 3, enabled ? 0xFFFFFF : 0xA0A0A0);

        if (dragging) {
            updateFromMouse(mouseX);
        }
    }

    @Override
    public boolean mousePressed(Minecraft minecraft, int mouseX, int mouseY) {
        if (!enabled || !drawButton) {
            return false;
        }
        boolean pressed = super.mousePressed(minecraft, mouseX, mouseY);
        if (pressed) {
            dragging = true;
            updateFromMouse(mouseX);
        }
        return pressed;
    }

    @Override
    protected void mouseDragged(Minecraft minecraft, int mouseX, int mouseY) {
        if (dragging) {
            updateFromMouse(mouseX);
        }
    }

    @Override
    public void mouseReleased(int mouseX, int mouseY) {
        dragging = false;
    }

    protected abstract String formatValue(double value);

    protected abstract void onValueChanged(double value);

    void setDarkStyle(boolean darkStyle) {
        this.darkStyle = darkStyle;
    }

    boolean isDragging() {
        return dragging;
    }

    private void updateFromMouse(int mouseX) {
        int trackLeft = xPosition + 4;
        int trackWidth = width - 8;
        double normalized = clamp((double) (mouseX - trackLeft) / (double) Math.max(1, trackWidth - 6), 0D, 1D);
        currentValue = minimumValue + (maximumValue - minimumValue) * normalized;
        updateDisplay();
        onValueChanged(currentValue);
    }

    private double normalizedValue() {
        if (maximumValue <= minimumValue) {
            return 0D;
        }
        return (currentValue - minimumValue) / (maximumValue - minimumValue);
    }

    private void updateDisplay() {
        displayString = prefix + ": " + formatValue(currentValue);
    }

    private static double clamp(double value, double min, double max) {
        return value < min ? min : (value > max ? max : value);
    }

}

class LegacyUiRender extends Gui {

    static final LegacyUiRender INSTANCE = new LegacyUiRender();

    void drawPanel(int x, int y, int width, int height) {
        drawRect(x, y, x + width, y + height, 0xFFD9D9D9);
        drawRect(x, y, x + width, y + 1, 0xFFFFFFFF);
        drawRect(x, y, x + 1, y + height, 0xFFFFFFFF);
        drawRect(x + width - 1, y, x + width, y + height, 0xFF5A5A5A);
        drawRect(x, y + height - 1, x + width, y + height, 0xFF5A5A5A);
    }

    void drawInset(int x, int y, int width, int height) {
        drawRect(x, y, x + width, y + height, 0xFF3F3F3F);
        drawRect(x, y, x + width, y + 1, 0xFF111111);
        drawRect(x, y, x + 1, y + height, 0xFF111111);
        drawRect(x + width - 1, y, x + width, y + height, 0xFFE8E8E8);
        drawRect(x, y + height - 1, x + width, y + height, 0xFFE8E8E8);
    }

    void drawRowBackground(int x, int y, int width, int height) {
        drawRect(x, y, x + width, y + height, 0x665F5F5F);
    }

    void drawButtonPanel(int x, int y, int width, int height, int background) {
        drawRect(x, y, x + width, y + height, background);
        drawRect(x, y, x + width, y + 1, 0xFFE0E0E0);
        drawRect(x, y, x + 1, y + height, 0xFFE0E0E0);
        drawRect(x + width - 1, y, x + width, y + height, 0xFF1A1A1A);
        drawRect(x, y + height - 1, x + width, y + height, 0xFF1A1A1A);
    }

    void drawDarkPanel(int x, int y, int width, int height, int background) {
        drawRect(x, y, x + width, y + height, background);
        drawRect(x, y, x + width, y + 1, 0xFF151515);
        drawRect(x, y, x + 1, y + height, 0xFF151515);
        drawRect(x + width - 1, y, x + width, y + height, 0xFF151515);
        drawRect(x, y + height - 1, x + width, y + height, 0xFF151515);
    }

    void drawOutline(int x, int y, int size, int color) {
        int thickness = 2;
        drawRect(x - thickness, y - thickness, x + size + thickness, y, color);
        drawRect(x - thickness, y + size, x + size + thickness, y + size + thickness, color);
        drawRect(x - thickness, y, x, y + size, color);
        drawRect(x + size, y, x + size + thickness, y + size, color);
    }

    void drawSearchIcon(int x, int y, int color) {
        drawRect(x + 1, y, x + 5, y + 1, color);
        drawRect(x, y + 1, x + 1, y + 5, color);
        drawRect(x + 5, y + 1, x + 6, y + 5, color);
        drawRect(x + 1, y + 5, x + 5, y + 6, color);
        drawRect(x + 4, y + 4, x + 7, y + 5, color);
        drawRect(x + 5, y + 5, x + 8, y + 6, color);
        drawRect(x + 6, y + 6, x + 9, y + 7, color);
    }

    void drawUnicodeString(net.minecraft.client.gui.FontRenderer fontRenderer, String text, int x, int y, int color) {
        if (fontRenderer == null || text == null) {
            return;
        }
        boolean previous = fontRenderer.getUnicodeFlag();
        try {
            fontRenderer.setUnicodeFlag(true);
            fontRenderer.drawString(text, x, y, color);
        } finally {
            fontRenderer.setUnicodeFlag(previous);
        }
    }

    void drawCenteredPlainString(net.minecraft.client.gui.FontRenderer fontRenderer, String text, int centerX, int y, int color) {
        if (fontRenderer == null || text == null) {
            return;
        }
        fontRenderer.drawString(text, centerX - fontRenderer.getStringWidth(text) / 2, y, color);
    }

    void drawTooltip(net.minecraft.client.gui.FontRenderer fontRenderer, String text, int mouseX, int mouseY, int screenWidth, int screenHeight) {
        if (fontRenderer == null || text == null || text.length() == 0) {
            return;
        }
        int tooltipWidth = fontRenderer.getStringWidth(text);
        int x = mouseX + 12;
        int y = mouseY - 12;
        if (x + tooltipWidth + 8 > screenWidth) {
            x = screenWidth - tooltipWidth - 8;
        }
        if (y < 4) {
            y = 4;
        }
        if (y + 12 > screenHeight) {
            y = screenHeight - 12;
        }
        drawRect(x - 3, y - 3, x + tooltipWidth + 3, y + 10, 0xF0100010);
        fontRenderer.drawString(text, x, y, 0xFFFFFF);
    }

    void drawIcon(Minecraft minecraft, ResourceLocation icon, int x, int y, int sourceSize, int targetSize) {
        drawIcon(minecraft, icon, x, y, sourceSize, targetSize, 0D, 0D, 1D, 1D);
    }

    void drawIcon(Minecraft minecraft, ResourceLocation icon, int x, int y, int sourceSize, int targetSize, double uMin, double vMin, double uMax, double vMax) {
        if (minecraft == null || icon == null) {
            return;
        }
        minecraft.renderEngine.bindTexture(icon);
        GL11.glColor4f(1F, 1F, 1F, 1F);
        Tessellator tessellator = Tessellator.instance;
        tessellator.startDrawingQuads();
        tessellator.addVertexWithUV((double) x, (double) (y + targetSize), this.zLevel, uMin, vMax);
        tessellator.addVertexWithUV((double) (x + targetSize), (double) (y + targetSize), this.zLevel, uMax, vMax);
        tessellator.addVertexWithUV((double) (x + targetSize), (double) y, this.zLevel, uMax, vMin);
        tessellator.addVertexWithUV((double) x, (double) y, this.zLevel, uMin, vMin);
        tessellator.draw();
    }

    void drawPlayerHead(Minecraft minecraft, String username, int x, int y, int size) {
        if (minecraft == null || username == null || username.length() == 0) {
            return;
        }
        ResourceLocation skinLocation = AbstractClientPlayer.getLocationSkin(username);
        AbstractClientPlayer.getDownloadImageSkin(skinLocation, username);
        drawTextureRegion(minecraft, skinLocation, x, y, size, size, 64D, 32D, 8D, 8D, 8D, 8D);
        drawTextureRegion(minecraft, skinLocation, x, y, size, size, 64D, 32D, 40D, 8D, 8D, 8D);
    }

    private void drawTextureRegion(Minecraft minecraft, ResourceLocation texture, int x, int y, int width, int height, double textureWidth, double textureHeight, double u, double v, double regionWidth, double regionHeight) {
        if (minecraft == null || texture == null) {
            return;
        }
        minecraft.renderEngine.bindTexture(texture);
        GL11.glColor4f(1F, 1F, 1F, 1F);
        double uMin = u / textureWidth;
        double vMin = v / textureHeight;
        double uMax = (u + regionWidth) / textureWidth;
        double vMax = (v + regionHeight) / textureHeight;
        Tessellator tessellator = Tessellator.instance;
        tessellator.startDrawingQuads();
        tessellator.addVertexWithUV((double) x, (double) (y + height), this.zLevel, uMin, vMax);
        tessellator.addVertexWithUV((double) (x + width), (double) (y + height), this.zLevel, uMax, vMax);
        tessellator.addVertexWithUV((double) (x + width), (double) y, this.zLevel, uMax, vMin);
        tessellator.addVertexWithUV((double) x, (double) y, this.zLevel, uMin, vMin);
        tessellator.draw();
    }

}
