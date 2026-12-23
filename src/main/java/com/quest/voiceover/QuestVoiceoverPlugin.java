package com.quest.voiceover;

import com.google.inject.Provides;
import com.quest.voiceover.features.ChangelogHandler;
import com.quest.voiceover.features.QuestListIndicatorHandler;
import com.quest.voiceover.features.voiceover.overlay.VoiceoverOverlayHandler;
import com.quest.voiceover.features.voiceover.overlay.VoiceoverOverlayMouseListener;
import com.quest.voiceover.features.VoiceLinePreloadHandler;
import com.quest.voiceover.features.VoiceoverHandler;
import com.quest.voiceover.modules.audio.AudioDuckingManager;
import com.quest.voiceover.modules.audio.AudioManager;
import com.quest.voiceover.modules.audio.SoundCache;
import com.quest.voiceover.modules.database.DatabaseManager;
import com.quest.voiceover.modules.database.DatabaseVersionManager;
import com.quest.voiceover.modules.dialog.DialogManager;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.ChatMessageType;
import net.runelite.api.Client;
import net.runelite.api.GameState;
import net.runelite.api.events.*;
import net.runelite.api.widgets.InterfaceID;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.input.MouseManager;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.ui.ClientToolbar;
import net.runelite.client.ui.NavigationButton;
import net.runelite.client.ui.overlay.OverlayManager;
import net.runelite.client.util.ImageUtil;
import okhttp3.OkHttpClient;

import javax.inject.Inject;
import javax.swing.*;
import java.awt.image.BufferedImage;
import java.util.Set;
import java.util.concurrent.ScheduledExecutorService;

@Slf4j
@PluginDescriptor(name = "Quest Voiceover")
public class QuestVoiceoverPlugin extends Plugin {

    @Inject
    private Client client;

    @Inject
    private OkHttpClient okHttpClient;

    @Inject
    private ScheduledExecutorService executor;

    @Inject
    private DatabaseManager databaseManager;

    @Inject
    private AudioManager audioManager;

    @Inject
    private AudioDuckingManager audioDuckingManager;

    @Inject
    private SoundCache soundCache;

    @Inject
    private VoiceoverHandler voiceoverHandler;

    @Inject
    private VoiceLinePreloadHandler voiceLinePreloadHandler;

    @Inject
    private QuestListIndicatorHandler questListIndicatorHandler;

    @Inject
    private ChangelogHandler changelogHandler;

    @Inject
    private DialogManager dialogManager;

    @Inject
    private ClientToolbar clientToolbar;

    @Inject
    private OverlayManager overlayManager;

    @Inject
    private MouseManager mouseManager;

    @Inject
    private VoiceoverOverlayHandler voiceoverOverlay;

    @Inject
    private QuestVoiceoverConfig config;

    private QuestVoiceoverPanel panel;
    private NavigationButton navigationButton;
    private String playerName;
    private VoiceoverOverlayMouseListener voiceoverMouseListener;

    @Override
    protected void startUp() {
        panel = new QuestVoiceoverPanel(soundCache);
        final BufferedImage icon = ImageUtil.loadImageResource(getClass(), "icon.png");
        navigationButton = NavigationButton.builder()
            .tooltip("Quest Voiceover")
            .icon(icon)
            .priority(10)
            .panel(panel)
            .build();
        clientToolbar.addNavigation(navigationButton);

        overlayManager.add(voiceoverOverlay);
        voiceoverMouseListener = new VoiceoverOverlayMouseListener(voiceoverOverlay);
        mouseManager.registerMouseListener(voiceoverMouseListener);

        executor.submit(this::initializeDatabase);
        log.info("Quest Voiceover plugin started");
    }

    @Override
    protected void shutDown() throws Exception {
        audioManager.stopAll();
        voiceLinePreloadHandler.stop();
        databaseManager.closeConnection();
        clientToolbar.removeNavigation(navigationButton);
        overlayManager.remove(voiceoverOverlay);
        mouseManager.unregisterMouseListener(voiceoverMouseListener);
        log.info("Quest Voiceover plugin stopped");
    }

    @Subscribe
    public void onChatMessage(ChatMessage event) {
        if (event.getType() != ChatMessageType.DIALOG) {
            return;
        }

        initializePlayerNameIfNeeded();
        voiceoverHandler.handleDialogMessage(event.getMessage(), playerName);
    }

    @Subscribe
    public void onMenuOptionClicked(MenuOptionClicked event) {
        if (event.getMenuOption().equals("Continue")) {
            voiceoverHandler.stopVoiceover();
        }
    }

    @Subscribe
    public void onWidgetLoaded(WidgetLoaded event) {
        if (isDialogWidget(event.getGroupId())) {
            voiceoverHandler.handleDialogOpened();
        }

        if (event.getGroupId() == InterfaceID.DIALOG_OPTION) {
            voiceLinePreloadHandler.handleDialogOptionsOpened(voiceoverHandler.getCurrentQuestName(), playerName);
        }

        if (event.getGroupId() == InterfaceID.QUEST_LIST) {
            questListIndicatorHandler.onQuestListOpened();
        }
    }

    @Subscribe
    public void onWidgetClosed(WidgetClosed event) {
        if (isDialogWidget(event.getGroupId())) {
            voiceoverHandler.stopVoiceover();
        }

        if (event.getGroupId() == InterfaceID.QUEST_LIST) {
            questListIndicatorHandler.onQuestListClosed();
        }
    }

    @Subscribe
    public void onGameStateChanged(GameStateChanged event) {
        if (event.getGameState() == GameState.LOGGED_IN) {
            changelogHandler.checkForUpdate();
        }
    }

    @Subscribe
    public void onGameTick(GameTick event) {
        questListIndicatorHandler.onGameTick();

        boolean audioPlaying = audioManager.isPlaying();
        boolean dialogOpen = dialogManager.isPlayerOrNpcDialogOpen();

        if (audioPlaying && !dialogOpen) {
            log.debug("Stopping voiceover - dialog closed");
            audioManager.stopImmediately();
        }
    }

    private boolean isPlayerMoving() {
        var player = client.getLocalPlayer();
        if (player == null) {
            return false;
        }
        int poseAnimation = player.getPoseAnimation();
        int idleAnimation = player.getIdlePoseAnimation();
        return poseAnimation != idleAnimation || client.getLocalDestinationLocation() != null;
    }

    @Provides
    QuestVoiceoverConfig provideConfig(ConfigManager configManager) {
        return configManager.getConfig(QuestVoiceoverConfig.class);
    }

    private void initializeDatabase() {
        DatabaseVersionManager.prepareDatabaseSource(okHttpClient);
        soundCache.initialize(DatabaseVersionManager.getDatabaseVersion());
        databaseManager.initializeConnection();
        Set<String> voicedQuests = databaseManager.getVoicedQuests();
        questListIndicatorHandler.setVoicedQuests(voicedQuests);
        int voiceLineCount = databaseManager.getVoiceLineCount();
        SwingUtilities.invokeLater(() -> panel.updateInfo(databaseManager, voicedQuests, voiceLineCount));
        log.info("Database initialized");
    }

    private void initializePlayerNameIfNeeded() {
        if (playerName == null) {
            playerName = client.getLocalPlayer().getName();
        }
    }

    private boolean isDialogWidget(int groupId) {
        return groupId == InterfaceID.DIALOG_NPC
            || groupId == InterfaceID.DIALOG_PLAYER
            || groupId == InterfaceID.DIALOG_OPTION;
    }
}
