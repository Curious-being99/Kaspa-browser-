package com.example

import android.app.Application
import com.example.network.NativeWalletSignerLibrary

/** Initializes native Android TLS trust before any native Rusty-Kaspa networking. */
class KaspaBrowserApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        NativeWalletSignerLibrary.initializeAndroidTls(this)
    }
}
