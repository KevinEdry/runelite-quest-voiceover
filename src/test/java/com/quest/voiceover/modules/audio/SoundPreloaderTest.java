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
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class SoundPreloaderTest {

    private static final List<String> SOUNDS = IntStream.range(0, 8)
        .mapToObj(index -> String.format("%032x.mp3", index))
        .collect(Collectors.toList());
    private static final long UNEXPECTED_REQUEST_WAIT_MILLISECONDS = 300;

    @Rule
    public final TemporaryFolder temporaryFolder = new TemporaryFolder();

    private final Set<String> requestedSounds = ConcurrentHashMap.newKeySet();
    private final CountDownLatch responseGate = new CountDownLatch(1);
    private final ExecutorService serverExecutor = Executors.newCachedThreadPool();
    private volatile int responseStatus = 200;
    private HttpServer server;
    private SoundCache soundCache;
    private SoundPreloader soundPreloader;

    @Before
    public void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.setExecutor(serverExecutor);
        server.createContext("/sounds/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            requestedSounds.add(path.substring(path.lastIndexOf('/') + 1));
            awaitGate();
            exchange.sendResponseHeaders(responseStatus, 1);
            exchange.getResponseBody().write(1);
            exchange.close();
        });
        server.start();

        HttpUrl soundsUrl = HttpUrl.get("http://127.0.0.1:" + server.getAddress().getPort() + "/sounds");
        soundCache = new SoundCache(new OkHttpClient(), soundsUrl, temporaryFolder.getRoot().toPath(), Long.MAX_VALUE);
        soundPreloader = new SoundPreloader(soundCache);
    }

    @After
    public void stopServer() {
        responseGate.countDown();
        server.stop(0);
        serverExecutor.shutdownNow();
    }

    @Test
    public void waitsForThePlayingLineBeforePreloading() throws InterruptedException {
        soundPreloader.preloadAfter(SOUNDS.get(0), SOUNDS.subList(1, 4));

        awaitRequests(1);
        Thread.sleep(UNEXPECTED_REQUEST_WAIT_MILLISECONDS);
        assertEquals(Set.of(SOUNDS.get(0)), requestedSounds);

        responseGate.countDown();
        awaitCachedSounds(4);
    }

    @Test
    public void dropsPendingSoundsWhenTheDialogMovesOn() throws InterruptedException {
        soundPreloader.preload(SOUNDS.subList(0, 7));
        awaitRequests(3);

        soundPreloader.preload(SOUNDS.subList(7, 8));
        responseGate.countDown();
        awaitCachedSounds(4);
        Thread.sleep(UNEXPECTED_REQUEST_WAIT_MILLISECONDS);

        assertEquals(Set.of(SOUNDS.get(0), SOUNDS.get(1), SOUNDS.get(2), SOUNDS.get(7)), requestedSounds);
    }

    @Test
    public void skipsPreloadingWhenThePlayingLineCannotBeDownloaded() throws InterruptedException {
        responseStatus = 404;
        responseGate.countDown();

        soundPreloader.preloadAfter(SOUNDS.get(0), SOUNDS.subList(1, 4));
        awaitRequests(1);
        Thread.sleep(UNEXPECTED_REQUEST_WAIT_MILLISECONDS);

        assertEquals(Set.of(SOUNDS.get(0)), requestedSounds);
    }

    private void awaitRequests(int count) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (requestedSounds.size() < count && System.nanoTime() < deadline) {
            Thread.sleep(10);
        }
        assertEquals(count, requestedSounds.size());
    }

    private void awaitCachedSounds(int count) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (soundCache.getStats().getFileCount() < count && System.nanoTime() < deadline) {
            Thread.sleep(10);
        }
        assertEquals(count, soundCache.getStats().getFileCount());
    }

    private void awaitGate() {
        try {
            assertTrue(responseGate.await(10, TimeUnit.SECONDS));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
