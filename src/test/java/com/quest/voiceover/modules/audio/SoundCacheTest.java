package com.quest.voiceover.modules.audio;

import com.sun.net.httpserver.HttpServer;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class SoundCacheTest {

    private static final byte[] SOUND = "sound-bytes".getBytes(StandardCharsets.UTF_8);
    private static final String FIRST_SOUND = "00000000000000000000000000000001.mp3";
    private static final String SECOND_SOUND = "00000000000000000000000000000002.mp3";
    private static final String THIRD_SOUND = "00000000000000000000000000000003.mp3";

    @Rule
    public final TemporaryFolder temporaryFolder = new TemporaryFolder();

    private final AtomicInteger requestCount = new AtomicInteger();
    private final ExecutorService serverExecutor = Executors.newCachedThreadPool();
    private volatile CountDownLatch responseGate = new CountDownLatch(0);
    private volatile int responseStatus = 200;
    private HttpServer server;
    private Path cacheDirectory;

    @Before
    public void startServer() throws IOException {
        cacheDirectory = temporaryFolder.getRoot().toPath().resolve("sounds");
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.setExecutor(serverExecutor);
        server.createContext("/sounds/", exchange -> {
            requestCount.incrementAndGet();
            awaitGate();
            exchange.sendResponseHeaders(responseStatus, SOUND.length);
            exchange.getResponseBody().write(SOUND);
            exchange.close();
        });
        server.start();
    }

    @After
    public void stopServer() {
        server.stop(0);
        serverExecutor.shutdownNow();
    }

    @Test
    public void downloadsOnceThenServesFromDisk() throws IOException {
        SoundCache cache = createCache(Long.MAX_VALUE);

        assertArrayEquals(SOUND, cache.open(FIRST_SOUND).readAllBytes());
        assertArrayEquals(SOUND, cache.open(FIRST_SOUND).readAllBytes());

        assertEquals(1, requestCount.get());
        assertEquals(new SoundCache.Stats(1, SOUND.length), cache.getStats());
    }

    @Test
    public void concurrentRequestsShareOneDownload() throws Exception {
        SoundCache cache = createCache(Long.MAX_VALUE);
        responseGate = new CountDownLatch(1);
        ExecutorService callers = Executors.newFixedThreadPool(2);

        try {
            Future<Path> playback = callers.submit(() -> cache.fetch(FIRST_SOUND));
            Future<Path> highlighting = callers.submit(() -> cache.fetch(FIRST_SOUND));
            Thread.sleep(200);
            responseGate.countDown();

            assertEquals(playback.get(5, TimeUnit.SECONDS), highlighting.get(5, TimeUnit.SECONDS));
            assertEquals(1, requestCount.get());
        } finally {
            callers.shutdownNow();
        }
    }

    @Test
    public void failedDownloadLeavesNothingBehindAndCanBeRetried() throws IOException {
        SoundCache cache = createCache(Long.MAX_VALUE);
        responseStatus = 404;

        assertFetchFails(cache, FIRST_SOUND);
        assertEquals(0, countFilesInCache());

        responseStatus = 200;
        assertTrue(Files.exists(cache.fetch(FIRST_SOUND)));
    }

    @Test
    public void rejectsFileNamesThatCouldEscapeTheCacheDirectory() {
        SoundCache cache = createCache(Long.MAX_VALUE);

        assertFetchFails(cache, "../" + FIRST_SOUND);
        assertEquals(0, requestCount.get());
    }

    @Test
    public void clearRemovesEverySoundAndNotifiesListener() throws IOException {
        SoundCache cache = createCache(Long.MAX_VALUE);
        AtomicInteger notifications = new AtomicInteger();
        cache.setChangeListener(notifications::incrementAndGet);
        cache.fetch(FIRST_SOUND);
        cache.fetch(SECOND_SOUND);

        cache.clear();

        assertEquals(0, countFilesInCache());
        assertEquals(new SoundCache.Stats(0, 0), cache.getStats());
        assertEquals(3, notifications.get());
    }

    @Test
    public void keepsSoundsUntilTheDatabaseVersionChanges() throws IOException {
        SoundCache cache = createCache(Long.MAX_VALUE);
        cache.initialize("version-1");
        cache.fetch(FIRST_SOUND);

        SoundCache sameDatabase = createCache(Long.MAX_VALUE);
        sameDatabase.initialize("version-1");
        assertEquals(1, sameDatabase.getStats().getFileCount());

        SoundCache databaseUnavailable = createCache(Long.MAX_VALUE);
        databaseUnavailable.initialize("Unknown");
        assertEquals(1, databaseUnavailable.getStats().getFileCount());

        SoundCache updatedDatabase = createCache(Long.MAX_VALUE);
        updatedDatabase.initialize("version-2");
        assertEquals(0, updatedDatabase.getStats().getFileCount());
    }

    @Test
    public void evictsLeastRecentlyPlayedSoundsWhenOverTheLimit() throws IOException {
        SoundCache cache = createCache(SOUND.length * 2L);
        cache.initialize("version-1");
        setLastPlayed(cache.fetch(FIRST_SOUND), 1_000);
        setLastPlayed(cache.fetch(SECOND_SOUND), 2_000);
        setLastPlayed(cache.fetch(THIRD_SOUND), 3_000);
        cache.fetch(FIRST_SOUND);

        cache.initialize("version-1");

        assertTrue(Files.exists(cacheDirectory.resolve(FIRST_SOUND)));
        assertFalse(Files.exists(cacheDirectory.resolve(SECOND_SOUND)));
        assertTrue(Files.exists(cacheDirectory.resolve(THIRD_SOUND)));
        assertEquals(new SoundCache.Stats(2, SOUND.length * 2L), cache.getStats());
    }

    private SoundCache createCache(long maxCacheBytes) {
        HttpUrl soundsUrl = HttpUrl.get("http://127.0.0.1:" + server.getAddress().getPort() + "/sounds");
        return new SoundCache(new OkHttpClient(), soundsUrl, cacheDirectory, maxCacheBytes);
    }

    private static void assertFetchFails(SoundCache cache, String fileName) {
        try {
            cache.fetch(fileName);
        } catch (IOException expected) {
            return;
        }
        fail("Expected fetching " + fileName + " to fail");
    }

    private void awaitGate() {
        try {
            responseGate.await(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private long countFilesInCache() throws IOException {
        try (Stream<Path> files = Files.list(cacheDirectory)) {
            return files.count();
        }
    }

    private static void setLastPlayed(Path soundFile, long epochMillis) throws IOException {
        Files.setLastModifiedTime(soundFile, FileTime.fromMillis(epochMillis));
    }
}
