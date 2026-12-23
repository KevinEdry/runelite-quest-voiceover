package com.quest.voiceover.modules.audio;

import com.quest.voiceover.Constants;
import lombok.Value;
import lombok.extern.slf4j.Slf4j;
import net.runelite.client.RuneLite;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

import javax.inject.Inject;
import javax.inject.Singleton;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.regex.Pattern;

@Slf4j
@Singleton
public class SoundCache {

    private static final Pattern SOUND_FILE_NAME = Pattern.compile("[0-9a-f]{32}\\.mp3");
    private static final String SOUND_FILE_GLOB = "*.mp3";
    private static final String PARTIAL_DOWNLOAD_SUFFIX = ".part";
    private static final Duration ABANDONED_DOWNLOAD_AGE = Duration.ofDays(1);
    private static final String DATABASE_VERSION_FILE_NAME = ".database-version";
    private static final String UNKNOWN_DATABASE_VERSION = "Unknown";
    private static final long MAX_CACHE_BYTES = 512L * 1024 * 1024;

    private final OkHttpClient okHttpClient;
    private final HttpUrl soundsUrl;
    private final Path cacheDirectory;
    private final long maxCacheBytes;
    private final Map<String, CompletableFuture<Path>> downloadsInProgress = new ConcurrentHashMap<>();

    private volatile Runnable changeListener = () -> {};
    private volatile Stats stats = new Stats(0, 0);

    @Inject
    private SoundCache(OkHttpClient okHttpClient) {
        this(
            okHttpClient,
            Constants.RAW_GITHUB_SOUND_BRANCH_URL,
            Path.of(RuneLite.RUNELITE_DIR.getPath(), "quest-voiceover", "sounds"),
            MAX_CACHE_BYTES
        );
    }

    SoundCache(OkHttpClient okHttpClient, HttpUrl soundsUrl, Path cacheDirectory, long maxCacheBytes) {
        this.okHttpClient = okHttpClient;
        this.soundsUrl = soundsUrl;
        this.cacheDirectory = cacheDirectory;
        this.maxCacheBytes = maxCacheBytes;
    }

    public void setChangeListener(Runnable changeListener) {
        this.changeListener = changeListener;
    }

    /**
     * Regenerated voice lines keep their file name, so sounds cached under an older
     * database version may no longer match what the database points to.
     */
    public void initialize(String databaseVersion) {
        synchronized (this) {
            try {
                Files.createDirectories(cacheDirectory);
                deleteAbandonedDownloads();
                if (isFromDifferentDatabase(databaseVersion)) {
                    deleteAllSounds();
                    Files.writeString(databaseVersionFile(), databaseVersion);
                }
                evictLeastRecentlyPlayed();
                recount();
            } catch (IOException e) {
                log.error("Failed to initialize sound cache", e);
            }
        }
        changeListener.run();
    }

    public void clear() {
        synchronized (this) {
            try {
                deleteAllSounds();
                recount();
            } catch (IOException e) {
                log.error("Failed to clear sound cache", e);
            }
        }
        changeListener.run();
    }

    public Stats getStats() {
        return stats;
    }

    /**
     * Reads the whole sound into memory so no file handle stays open during playback:
     * Windows refuses to delete open files, which would make clearing the cache fail.
     */
    public InputStream open(String fileName) throws IOException {
        return new ByteArrayInputStream(Files.readAllBytes(fetch(fileName)));
    }

    /**
     * Playback and speech highlighting ask for the same line at the same moment, so
     * concurrent callers share a single download.
     */
    public Path fetch(String fileName) throws IOException {
        if (!SOUND_FILE_NAME.matcher(fileName).matches()) {
            throw new IOException("Unexpected sound file name: " + fileName);
        }

        Path soundFile = cacheDirectory.resolve(fileName);
        if (Files.exists(soundFile)) {
            markRecentlyPlayed(soundFile);
            return soundFile;
        }

        CompletableFuture<Path> download = new CompletableFuture<>();
        CompletableFuture<Path> downloadInProgress = downloadsInProgress.putIfAbsent(fileName, download);
        if (downloadInProgress != null) {
            return awaitDownload(downloadInProgress);
        }

        try {
            if (!Files.exists(soundFile)) {
                download(fileName, soundFile);
            }
            download.complete(soundFile);
            return soundFile;
        } catch (IOException | RuntimeException exception) {
            download.completeExceptionally(exception);
            throw exception;
        } finally {
            downloadsInProgress.remove(fileName);
        }
    }

    private Path awaitDownload(CompletableFuture<Path> download) throws IOException {
        try {
            return download.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new InterruptedIOException("Interrupted while waiting for sound download");
        } catch (ExecutionException e) {
            throw new IOException("Sound download failed", e.getCause());
        }
    }

    private void download(String fileName, Path soundFile) throws IOException {
        Files.createDirectories(cacheDirectory);
        HttpUrl url = soundsUrl.newBuilder().addPathSegment(fileName).build();
        Request request = new Request.Builder().url(url).build();
        Path partialDownload = Files.createTempFile(cacheDirectory, fileName, PARTIAL_DOWNLOAD_SUFFIX);

        try (Response response = okHttpClient.newCall(request).execute()) {
            if (!response.isSuccessful() || response.body() == null) {
                throw new IOException("HTTP " + response.code() + " fetching " + url);
            }
            Files.copy(response.body().byteStream(), partialDownload, StandardCopyOption.REPLACE_EXISTING);
            store(partialDownload, soundFile);
        } finally {
            Files.deleteIfExists(partialDownload);
        }
        changeListener.run();
    }

    private synchronized void store(Path partialDownload, Path soundFile) throws IOException {
        boolean alreadyCounted = Files.exists(soundFile);
        long size = Files.size(partialDownload);

        try {
            Files.move(partialDownload, soundFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            // Another RuneLite client sharing this directory may have cached the same line first.
            if (!Files.exists(soundFile)) {
                throw e;
            }
        }

        if (!alreadyCounted) {
            stats = new Stats(stats.getFileCount() + 1, stats.getTotalBytes() + size);
        }
    }

    private void markRecentlyPlayed(Path soundFile) {
        try {
            Files.setLastModifiedTime(soundFile, FileTime.from(Instant.now()));
        } catch (IOException e) {
            log.debug("Failed to update last played time for {}", soundFile, e);
        }
    }

    private boolean isFromDifferentDatabase(String databaseVersion) throws IOException {
        if (UNKNOWN_DATABASE_VERSION.equals(databaseVersion)) {
            return false;
        }
        Path versionFile = databaseVersionFile();
        return !Files.exists(versionFile) || !Files.readString(versionFile).equals(databaseVersion);
    }

    private Path databaseVersionFile() {
        return cacheDirectory.resolve(DATABASE_VERSION_FILE_NAME);
    }

    private void deleteAllSounds() throws IOException {
        for (Path soundFile : listFiles(SOUND_FILE_GLOB)) {
            deleteQuietly(soundFile);
        }
    }

    /**
     * Only old partial downloads are abandoned; a recent one may belong to another
     * RuneLite client that is still downloading it.
     */
    private void deleteAbandonedDownloads() throws IOException {
        Instant abandonedBefore = Instant.now().minus(ABANDONED_DOWNLOAD_AGE);
        for (Path partialDownload : listFiles("*" + PARTIAL_DOWNLOAD_SUFFIX)) {
            if (Files.getLastModifiedTime(partialDownload).toInstant().isBefore(abandonedBefore)) {
                deleteQuietly(partialDownload);
            }
        }
    }

    private void evictLeastRecentlyPlayed() throws IOException {
        List<CachedSound> sounds = new ArrayList<>();
        long totalBytes = 0;
        for (Path soundFile : listFiles(SOUND_FILE_GLOB)) {
            CachedSound sound = new CachedSound(soundFile, Files.size(soundFile), Files.getLastModifiedTime(soundFile));
            sounds.add(sound);
            totalBytes += sound.getSize();
        }

        sounds.sort(Comparator.comparing(CachedSound::getLastPlayed));
        for (CachedSound sound : sounds) {
            if (totalBytes <= maxCacheBytes) {
                return;
            }
            deleteQuietly(sound.getFile());
            totalBytes -= sound.getSize();
        }
    }

    private void recount() throws IOException {
        int fileCount = 0;
        long totalBytes = 0;
        for (Path soundFile : listFiles(SOUND_FILE_GLOB)) {
            fileCount++;
            totalBytes += Files.size(soundFile);
        }
        stats = new Stats(fileCount, totalBytes);
    }

    private List<Path> listFiles(String glob) throws IOException {
        List<Path> files = new ArrayList<>();
        if (!Files.isDirectory(cacheDirectory)) {
            return files;
        }
        try (DirectoryStream<Path> directory = Files.newDirectoryStream(cacheDirectory, glob)) {
            directory.forEach(files::add);
        }
        return files;
    }

    private void deleteQuietly(Path file) {
        try {
            Files.deleteIfExists(file);
        } catch (IOException e) {
            log.warn("Failed to delete cached file {}", file, e);
        }
    }

    @Value
    public static class Stats {
        int fileCount;
        long totalBytes;
    }

    @Value
    private static class CachedSound {
        Path file;
        long size;
        FileTime lastPlayed;
    }
}
