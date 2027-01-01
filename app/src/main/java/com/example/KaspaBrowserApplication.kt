package com.example

import android.app.Application
import com.example.network.NativeWalletSignerLibrary
import com.example.security.ThreatPolicyAndroid

/** Initializes native Android TLS trust before any native Rusty-Kaspa networking. */
class KaspaBrowserApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        // Expose Chromium DevTools Protocol only in debuggable builds. Release APKs
        // must never expose a remote debugging endpoint.
        android.webkit.WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG)
        NativeWalletSignerLibrary.initializeAndroidTls(this)
        // Do not expose wallet signing until the encrypted Rust threat policy is restored.
        ThreatPolicyAndroid.initialize(this)
    }
}
