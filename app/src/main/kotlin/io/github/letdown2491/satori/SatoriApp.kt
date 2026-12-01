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
import coil3.request.ImageResult
import coil3.video.VideoFrameDecoder
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import io.github.letdown2491.satori.db.SatoriObjectBox
import io.github.letdown2491.satori.nostr.BlossomUri
import io.github.letdown2491.satori.relay.HttpClientFactory
import io.github.letdown2491.satori.relay.TorManager
import io.github.letdown2491.satori.repo.BlossomRepository
import io.github.letdown2491.satori.repo.BlossomUriResolver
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

    override fun newImageLoader(context: android.content.Context): ImageLoader {
        // Resolves BUD-10 `blossom:` URIs before the network fetcher sees the
        // request. One KeyRepository, read per resolution, so the account
        // switcher is picked up without rebuilding the loader.
        val keyRepo = KeyRepository(context)
        val resolver = BlossomUriResolver(
            // GET-and-verify downloads whole blobs (hash-checked before use),
            // so the per-attempt budget has room for a multi-MB image on a
            // slow server; the factory keeps Tor routing current per fetch.
            httpClient = {
                HttpClientFactory.getImageClient().newBuilder()
                    .connectTimeout(6, TimeUnit.SECONDS)
                    .callTimeout(20, TimeUnit.SECONDS)
                    .build()
            },
            accountServers = {
                BlossomRepository.readServersFromPrefs(context, keyRepo.getPubkeyHex())
            },
        )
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
                add(BlossomUriInterceptor(resolver))
            }
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(context, percent = 0.15)
                    .build()
            }
            .crossfade(true)
            .build()
    }

    /** Rewrites `blossom:` model strings to their resolved https URL; every other request passes through. */
    private class BlossomUriInterceptor(private val resolver: BlossomUriResolver) : Interceptor {
        override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
            val data = chain.request.data as? String
            if (data == null || !data.startsWith(BlossomUri.SCHEME, ignoreCase = true)) {
                return chain.proceed()
            }
            val resolved = resolver.resolve(data)
                // No server answered — proceed and let the fetch fail as a normal image error.
                ?: return chain.proceed()
            return chain.withRequest(chain.request.newBuilder().data(resolved).build()).proceed()
        }
    }
}
