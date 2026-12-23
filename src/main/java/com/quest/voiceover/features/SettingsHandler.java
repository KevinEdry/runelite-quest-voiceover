package com.quest.voiceover.features;

import com.quest.voiceover.QuestVoiceoverPlugin;
import net.runelite.api.MenuAction;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.eventbus.EventBus;
import net.runelite.client.events.OverlayMenuClicked;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.ui.overlay.Overlay;
import net.runelite.client.ui.overlay.OverlayManager;
import net.runelite.client.ui.overlay.OverlayMenuEntry;

import javax.inject.Inject;
import javax.inject.Singleton;
import java.awt.*;

@Singleton
public class SettingsHandler {

    private static final OverlayMenuEntry CONFIGURE_MENU_ENTRY = new OverlayMenuEntry(
        MenuAction.RUNELITE_OVERLAY_CONFIG, OverlayManager.OPTION_CONFIGURE, "Quest Voiceover");

    @Inject
    private QuestVoiceoverPlugin plugin;

    @Inject
    private EventBus eventBus;

    @Inject
    private ClientThread clientThread;

    /**
     * RuneLite has no direct API for opening a plugin's configuration page, but its config
     * plugin opens one whenever an overlay's "Configure" menu entry is clicked, so this posts
     * the same event. It is posted on the client thread because that is where RuneLite posts
     * real overlay menu clicks.
     */
    public void openSettings() {
        OverlayMenuClicked configureClicked =
            new OverlayMenuClicked(CONFIGURE_MENU_ENTRY, new PluginReferenceOverlay(plugin));
        clientThread.invokeLater(() -> eventBus.post(configureClicked));
    }

    /**
     * The event can only identify a plugin through an overlay, so this stand-in carries the
     * reference. It is never registered with the overlay manager, so it is never displayed.
     */
    private static final class PluginReferenceOverlay extends Overlay {

        private PluginReferenceOverlay(Plugin plugin) {
            super(plugin);
        }

        @Override
        public Dimension render(Graphics2D graphics) {
            return null;
        }
    }
}
