package com.quest.voiceover.features;

import com.quest.voiceover.features.voiceover.overlay.VoiceoverOverlayHandler;
import net.runelite.api.MenuAction;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.eventbus.EventBus;
import net.runelite.client.events.OverlayMenuClicked;
import net.runelite.client.ui.overlay.OverlayManager;
import net.runelite.client.ui.overlay.OverlayMenuEntry;

import javax.inject.Inject;
import javax.inject.Singleton;

@Singleton
public class SettingsHandler {

    private static final OverlayMenuEntry CONFIGURE_MENU_ENTRY = new OverlayMenuEntry(
        MenuAction.RUNELITE_OVERLAY_CONFIG, OverlayManager.OPTION_CONFIGURE, "Quest Voiceover");

    @Inject
    private EventBus eventBus;

    @Inject
    private ClientThread clientThread;

    @Inject
    private VoiceoverOverlayHandler voiceoverOverlay;

    /**
     * RuneLite has no public API for opening a plugin's configuration page, but its config
     * plugin opens one whenever an overlay's "Configure" menu entry is clicked. Simulating that
     * click for the voiceover overlay opens this plugin's settings. It is posted on the client
     * thread because that is where RuneLite posts real overlay menu clicks.
     */
    public void openSettings() {
        OverlayMenuClicked configureClicked = new OverlayMenuClicked(CONFIGURE_MENU_ENTRY, voiceoverOverlay);
        clientThread.invokeLater(() -> eventBus.post(configureClicked));
    }
}
