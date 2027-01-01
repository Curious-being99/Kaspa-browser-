package com.example

import android.app.Application
import com.example.network.NativeWalletSignerLibrary
import com.example.security.ThreatPolicyAndroid
import java.util.concurrent.Executors

/** Initializes native Android TLS trust before any native Rusty-Kaspa networking. */
class KaspaBrowserApplication : Application() {
    private val threatFeedExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "kaspa-threat-feed-refresh").apply { isDaemon = true }
    }
    override fun onCreate() {
        super.onCreate()
        // Expose Chromium DevTools Protocol only in debuggable builds. Release APKs
        // must never expose a remote debugging endpoint.
        android.webkit.WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG)
        NativeWalletSignerLibrary.initializeAndroidTls(this)
        // Do not expose wallet signing until the encrypted Rust threat policy is restored.
        val threatPolicy = ThreatPolicyAndroid.initialize(this)
        // Refresh only after the encrypted policy has been restored and the native
        // signer is initialized. A missing endpoint/root simply leaves the feed unavailable.
        threatFeedExecutor.execute { threatPolicy.refreshFeed() }
    }
}
