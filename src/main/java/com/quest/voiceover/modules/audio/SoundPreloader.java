package com.quest.voiceover.modules.audio;

import lombok.extern.slf4j.Slf4j;

import javax.inject.Inject;
import javax.inject.Singleton;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

@Slf4j
@Singleton
public class SoundPreloader {

    private static final int CONCURRENT_DOWNLOADS = 3;
    private static final int IDLE_THREAD_SECONDS = 30;

    private final SoundCache soundCache;
    private final ThreadPoolExecutor downloadExecutor;

    @Inject
    SoundPreloader(SoundCache soundCache) {
        this.soundCache = soundCache;
        this.downloadExecutor = new ThreadPoolExecutor(
            CONCURRENT_DOWNLOADS, CONCURRENT_DOWNLOADS,
            IDLE_THREAD_SECONDS, TimeUnit.SECONDS,
            new LinkedBlockingQueue<>(),
            SoundPreloader::createDownloadThread
        );
        this.downloadExecutor.allowCoreThreadTimeOut(true);
    }

    /**
     * Sounds still waiting from an earlier call are dropped: the dialog has moved on, and
     * they would delay the lines that are now closest.
     */
    public synchronized void preload(List<String> fileNames) {
        cancelPending();
        for (String fileName : fileNames) {
            downloadExecutor.execute(() -> fetch(fileName));
        }
    }

    /**
     * Waiting for the line that is about to play keeps the preloads from competing with it
     * for bandwidth, which would delay it on slow connections.
     */
    public synchronized void preloadAfter(String playingFileName, List<String> fileNames) {
        cancelPending();
        for (String fileName : fileNames) {
            downloadExecutor.execute(() -> {
                if (fetch(playingFileName)) {
                    fetch(fileName);
                }
            });
        }
    }

    public void cancelPending() {
        downloadExecutor.getQueue().clear();
    }

    private boolean fetch(String fileName) {
        try {
            soundCache.fetch(fileName);
            return true;
        } catch (IOException e) {
            log.debug("Failed to preload {}", fileName, e);
            return false;
        }
    }

    private static Thread createDownloadThread(Runnable download) {
        Thread thread = new Thread(download, "quest-voiceover-preload");
        thread.setDaemon(true);
        return thread;
    }
}
