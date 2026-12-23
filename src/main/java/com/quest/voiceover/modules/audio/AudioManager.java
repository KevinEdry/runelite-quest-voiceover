package com.quest.voiceover.modules.audio;

import com.quest.voiceover.Constants;
import com.quest.voiceover.QuestVoiceoverConfig;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.Client;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;

import javax.inject.Inject;
import javax.inject.Singleton;

@Slf4j
@Singleton
public class AudioManager {

    private static final int PLAYBACK_GRACE_PERIOD_TICKS = 1;
    private static final int FULL_VOLUME_PERCENTAGE = 100;

    @Inject
    private QuestVoiceoverConfig config;

    @Inject
    private Client client;

    @Inject
    private AudioDuckingManager audioDuckingManager;

    @Inject
    private AudioQueueManager audioQueueManager;

    @Inject
    private AudioChannelsManager audioChannelsManager;

    private final StreamingMp3Player audioPlayer;
    private int playbackStartTick;

    /**
     * Game state should only be read on the client thread, but playback also starts from the audio
     * thread (queued lines) and the Swing thread (overlay skip button), so the game's master
     * volume is cached here whenever it changes.
     */
    private volatile int gameMasterVolume = FULL_VOLUME_PERCENTAGE;

    @Inject
    private AudioManager(OkHttpClient okHttpClient) {
        this.audioPlayer = new StreamingMp3Player(okHttpClient, this::onPlaybackComplete);
    }

    public int getPlaybackPositionMillis() {
        return audioPlayer.getPositionMillis();
    }

    public void play(String fileName, String questName, String characterName) {
        if (fileName == null || fileName.isEmpty()) {
            log.warn("Attempted to play null or empty fileName");
            return;
        }

        if (shouldQueueAdditionalLines() && isPlaying()) {
            audioQueueManager.add(fileName, questName, characterName);
            return;
        }

        audioQueueManager.clear();
        audioQueueManager.setCurrentlyPlaying(fileName, questName, characterName);

        playbackStartTick = client.getTickCount();

        startPlayback(fileName);
        audioDuckingManager.duck();
    }

    public void pause() {
        audioPlayer.pause();
        log.info("Audio paused");
    }

    public void resume() {
        audioPlayer.resume();
        log.info("Audio resumed");
    }

    public boolean isPaused() {
        return audioPlayer.isPaused();
    }

    public void refreshVolume() {
        audioPlayer.setVolume(effectiveVolume());
    }

    /**
     * Must be called on the client thread.
     */
    public void syncGameMasterVolume() {
        gameMasterVolume = audioChannelsManager.getMasterVolume();
        log.debug("Game master volume is {}%", gameMasterVolume);
        refreshVolume();
    }

    /**
     * The game's master volume scales the voiceover like any other in-game audio, so muting
     * or lowering the game also mutes or lowers the voices.
     */
    private int effectiveVolume() {
        if (config.mute()) {
            return 0;
        }
        return config.volume() * gameMasterVolume / FULL_VOLUME_PERCENTAGE;
    }

    public void stop() {
        if (shouldPreserveActivePlayback()) {
            return;
        }

        int currentTick = client.getTickCount();
        boolean pastGracePeriod = currentTick > playbackStartTick + PLAYBACK_GRACE_PERIOD_TICKS;
        if (pastGracePeriod) {
            stopAll();
        }
    }

    public void stopImmediately() {
        if (shouldPreserveActivePlayback()) {
            return;
        }
        stopAll();
    }

    /**
     * Queuing stacks every advancing line so each plays in full. When the user opts to
     * finish only the last line, advancing must interrupt instead so audio stays in sync
     * with the dialog they are clicking through.
     */
    private boolean shouldQueueAdditionalLines() {
        return config.audioQueuing() && !config.finishLastLine();
    }

    /**
     * Both queuing and finish-last-line let the currently playing line ride out when the
     * dialog closes, so leaving an NPC does not cut the voiceover off mid-sentence.
     */
    private boolean shouldPreserveActivePlayback() {
        return config.audioQueuing() || config.finishLastLine();
    }

    public void stopAll() {
        audioQueueManager.clear();
        audioPlayer.stop();
        audioDuckingManager.restore();
    }

    public void skipToNext() {
        if (!isPlaying()) {
            return;
        }

        QueuedAudio next = audioQueueManager.poll();
        if (next == null) {
            stopAll();
            return;
        }

        log.info("Skipping to next: {}", next.getFileName());
        audioQueueManager.setCurrentlyPlaying(next.getFileName(), next.getQuestName(), next.getCharacterName());
        startPlayback(next.getFileName());
    }

    public boolean isPlaying() {
        return audioPlayer.isPlaying() || !audioQueueManager.isEmpty();
    }

    private void onPlaybackComplete() {
        QueuedAudio next = audioQueueManager.poll();
        if (next == null) {
            audioDuckingManager.restore();
            return;
        }

        log.info("Playing next from queue: {}", next.getFileName());
        audioQueueManager.setCurrentlyPlaying(next.getFileName(), next.getQuestName(), next.getCharacterName());
        startPlayback(next.getFileName());
    }

    private void startPlayback(String fileName) {
        refreshVolume();
        audioPlayer.setSpeed(config.playbackSpeed().getMultiplier());
        audioPlayer.play(soundUrl(fileName));
        log.info("Playing audio: {}", fileName);
    }

    private HttpUrl soundUrl(String fileName) {
        return Constants.RAW_GITHUB_SOUND_BRANCH_URL.newBuilder()
            .addPathSegment(fileName)
            .build();
    }
}
