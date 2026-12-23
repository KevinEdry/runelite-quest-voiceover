package com.quest.voiceover.features;

import com.quest.voiceover.QuestVoiceoverConfig;
import com.quest.voiceover.modules.audio.SoundPreloader;
import com.quest.voiceover.modules.database.UpcomingLineFinder;
import com.quest.voiceover.modules.dialog.DialogManager;
import com.quest.voiceover.utility.MessageUtility;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.Client;
import net.runelite.client.callback.ClientThread;

import javax.inject.Inject;
import javax.inject.Singleton;
import java.util.ArrayList;
import java.util.List;

@Slf4j
@Singleton
public class VoiceLinePreloadHandler {

    private static final int UPCOMING_LINE_COUNT = 5;

    @Inject
    private Client client;

    @Inject
    private ClientThread clientThread;

    @Inject
    private QuestVoiceoverConfig config;

    @Inject
    private DialogManager dialogManager;

    @Inject
    private UpcomingLineFinder upcomingLineFinder;

    @Inject
    private SoundPreloader soundPreloader;

    public void handleLinePlayed(String questName, String characterName, String text, String fileName) {
        if (!config.preloadVoiceLines()) {
            return;
        }

        List<String> upcomingSounds = upcomingLineFinder.findSoundsAfterLine(
            questName, characterName, text, getVoicedPlayer(), UPCOMING_LINE_COUNT);
        soundPreloader.preloadAfter(fileName, upcomingSounds);
    }

    /**
     * The options are only filled in after the widget has loaded, so reading them has to wait.
     */
    public void handleDialogOptionsOpened(String questName, String playerName) {
        if (!config.preloadVoiceLines() || questName == null) {
            return;
        }
        clientThread.invokeLater(() -> preloadDialogOptions(questName, playerName));
    }

    public void stop() {
        soundPreloader.cancelPending();
    }

    private void preloadDialogOptions(String questName, String playerName) {
        String playerCharacter = config.playerVoice().getCharacterName(client);
        String voicedPlayer = getVoicedPlayer();

        List<String> optionSounds = new ArrayList<>();
        for (String option : dialogManager.getDialogOptions()) {
            String optionText = MessageUtility.cleanWidgetText(option, playerName);
            optionSounds.addAll(upcomingLineFinder.findSoundsForOption(questName, playerCharacter, optionText, voicedPlayer));
        }

        if (optionSounds.isEmpty()) {
            return;
        }
        log.debug("Preloading {} dialog options for {}", optionSounds.size(), questName);
        soundPreloader.preload(optionSounds);
    }

    private String getVoicedPlayer() {
        return config.voicePlayerDialog() ? config.playerVoice().getCharacterName(client) : null;
    }
}
