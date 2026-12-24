package io.github.letdown2491.satori

import android.app.Application
import android.os.Build
import android.util.Log
import androidx.profileinstaller.ProfileVerifier
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.gif.AnimatedImageDecoder
import coil3.gif.GifDecoder
import coil3.intercept.Interceptor
import coil3.memory.MemoryCache
import coil3.request.ErrorResult
import coil3.request.ImageResult
import coil3.video.VideoFrameDecoder
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import io.github.letdown2491.satori.db.SatoriObjectBox
import io.github.letdown2491.satori.nostr.BlossomUri
import io.github.letdown2491.satori.relay.HttpClientFactory
import io.github.letdown2491.satori.relay.TorManager
import io.github.letdown2491.satori.repo.BlossomDownloader
import io.github.letdown2491.satori.repo.BlossomHealer
import io.github.letdown2491.satori.repo.BlossomRepository
import io.github.letdown2491.satori.repo.BlossomUriResolver
import io.github.letdown2491.satori.repo.CheckedCopies
import io.github.letdown2491.satori.repo.CheckedCopyFolder
import io.github.letdown2491.satori.repo.MediaServers
import io.github.letdown2491.satori.repo.DiagnosticLogger
import io.github.letdown2491.satori.repo.KeyRepository
import io.github.letdown2491.satori.repo.TorPreferences
import io.github.letdown2491.satori.repo.ZapSender
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import okhttp3.Call

class SatoriApp : Application(), SingletonImageLoader.Factory {

    override fun onCreate() {
        super.onCreate()
        CrashHandler.install(this)
        DiagnosticLogger.init(this)
        TorPreferences.init(this)
        TorManager.init()
        if (TorPreferences.isEnabled()) {
            // Fail-closed BEFORE any repo init can touch the network: every client
            // built from here on routes to a dead SOCKS port until Tor bootstraps.
            HttpClientFactory.setTorSocks(HttpClientFactory.TorSocks.Pending)
            MainScope().launch {
                TorManager.start()?.let {
                    HttpClientFactory.setTorSocks(HttpClientFactory.TorSocks.Ready(it))
                }
            }
        }
        SatoriObjectBox.init(this)
        ZapSender.init(this)
        HttpClientFactory.blossomStreams = blossomLinks
        reportBaselineProfileStatus()
    }

    // Sideloaded installs get no install-time AOT from the store, so surface whether the
    // bundled baseline profile was actually compiled (adb logcat -s ProfileVerifier)
    private fun reportBaselineProfileStatus() {
        // Daemon thread, shut down after the one-shot check so it doesn't linger for
        // the app's lifetime (thread creation/teardown is costlier under GrapheneOS
        // exec-based spawning).
        val executor = Executors.newSingleThreadExecutor { r ->
            Thread(r, "baseline-profile-check").apply { isDaemon = true }
        }
        executor.execute {
            try {
                val status = ProfileVerifier.getCompilationStatusAsync().get(20, TimeUnit.SECONDS)
                val msg = "compiledWithProfile=${status.isCompiledWithProfile} " +
                    "enqueuedForCompilation=${status.hasProfileEnqueuedForCompilation()} " +
                    "installResultCode=${status.profileInstallResultCode}"
                Log.i("ProfileVerifier", msg)
                DiagnosticLogger.log("ProfileVerifier", msg)
            } catch (e: Exception) {
                Log.w("ProfileVerifier", "status check failed: ${e.message}")
            }
        }
        executor.shutdown()
    }

    // One download path, size cap and download limit for both `blossom:` links (#83) and pictures
    // found on the poster's other servers (#82): the bytes a picture is checked against are the
    // bytes it is shown from.
    private val downloader = BlossomDownloader()
    private val copies by lazy {
        val folder = CheckedCopyFolder(java.io.File(cacheDir, "blossom-copies"))
        CheckedCopies(downloader::download, folder::keep, folder::has)
    }
    private val healer by lazy { BlossomHealer(serversOf = MediaServers::of, copies = copies) }

    /** Finds what a `blossom:` link names, for pictures here and for players in [HttpClientFactory]. */
    private val blossomLinks by lazy {
        // Read per resolution, so switching accounts is picked up.
        val keyRepo = KeyRepository(this)
        BlossomUriResolver(
            copies = copies,
            serversOf = MediaServers::of,
            plays = BlossomDownloader(HttpClientFactory::getMediaClient)::plays,
            // An anonymous session must not show up at the account's own servers.
            accountServers = {
                keyRepo.identity.accountOnly(BlossomRepository.readServersFromPrefs(this, keyRepo.getPubkeyHex()))
            },
        )
    }

    override fun newImageLoader(context: android.content.Context): ImageLoader {
        return ImageLoader.Builder(context)
            .components {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    add(AnimatedImageDecoder.Factory())
                } else {
                    add(GifDecoder.Factory())
                }
                add(VideoFrameDecoder.Factory())
                // Coil caches the callFactory lambda's result forever; the delegating
                // Call.Factory re-resolves the current client per request so a Tor
                // toggle applies to image loading without an app restart.
                add(OkHttpNetworkFetcherFactory(callFactory = {
                    Call.Factory { request -> HttpClientFactory.getImageClient().newCall(request) }
                }))
                add(BlossomUriInterceptor(blossomLinks, healer))
            }
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(context, percent = 0.15)
                    .build()
            }
            .crossfade(true)
            .build()
    }

    /**
     * Rewrites `blossom:` model strings to a checked copy of the picture (#83). Any other picture that fails
     * is looked for on its poster's media servers when its link is a Blossom address (#82).
     */
    private class BlossomUriInterceptor(
        private val resolver: BlossomUriResolver,
        private val healer: BlossomHealer,
    ) : Interceptor {
        override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
            val data = chain.request.data as? String
            if (data == null || !data.startsWith(BlossomUri.SCHEME, ignoreCase = true)) {
                val result = chain.proceed()
                if (result !is ErrorResult || data == null || !data.startsWith("https://", ignoreCase = true)) return result
                val author = MediaServers.authorOf(data) ?: return result
                val copy = healer.heal(data, author) ?: return result
                return chain.withRequest(chain.request.newBuilder().data(copy).build()).proceed()
            }
            val resolved = resolver.resolve(data)
                // No server answered — proceed and let the fetch fail as a normal image error.
                ?: return chain.proceed()
            return chain.withRequest(chain.request.newBuilder().data(resolved).build()).proceed()
        }
    }
}
