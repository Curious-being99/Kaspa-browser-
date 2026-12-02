package com.example.util

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

object FullscreenVideoController {

    private val mainHandler = Handler(Looper.getMainLooper())

    tailrec fun findActivity(context: Context?): Activity? {
        return when (context) {
            is Activity -> context
            is ContextWrapper -> findActivity(context.baseContext)
            else -> null
        }
    }

    fun runOnMainThread(action: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            action()
        } else {
            mainHandler.post(action)
        }
    }

    fun isLandscape(context: Context): Boolean {
        val cfg = findActivity(context)?.resources?.configuration ?: context.resources.configuration
        return cfg.orientation == Configuration.ORIENTATION_LANDSCAPE
    }

    fun setImmersiveFullscreen(context: Context, fullscreenLandscape: Boolean) {
        runOnMainThread {
            val activity = findActivity(context) ?: return@runOnMainThread
            val window = activity.window ?: return@runOnMainThread
            try {
                activity.requestedOrientation = if (fullscreenLandscape) {
                    ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                } else {
                    ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                }
            } catch (_: Throwable) {}

            try {
                val controller = WindowCompat.getInsetsController(window, window.decorView)
                controller.systemBarsBehavior =
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                if (fullscreenLandscape) {
                    controller.hide(WindowInsetsCompat.Type.systemBars())
                } else {
                    controller.show(WindowInsetsCompat.Type.systemBars())
                }
            } catch (_: Throwable) {}
        }
    }

    fun toggleOrientationWhileFullscreen(context: Context) {
        runOnMainThread {
            val activity = findActivity(context) ?: return@runOnMainThread
            try {
                val currentlyLandscape = isLandscape(activity)
                activity.requestedOrientation = if (currentlyLandscape) {
                    ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                } else {
                    ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                }
            } catch (_: Throwable) {}
        }
    }

    fun attachCustomViewToContainer(container: FrameLayout, videoView: View) {
        val currentParent = videoView.parent
        if (currentParent === container) {
            return
        }
        if (currentParent is ViewGroup) {
            try {
                currentParent.removeView(videoView)
            } catch (_: Throwable) {}
        }
        container.removeAllViews()
        container.addView(
            videoView,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
    }

    fun detachCustomView(videoView: View?) {
        val parent = videoView?.parent
        if (parent is ViewGroup) {
            try {
                parent.removeView(videoView)
            } catch (_: Throwable) {}
        }
    }
}
