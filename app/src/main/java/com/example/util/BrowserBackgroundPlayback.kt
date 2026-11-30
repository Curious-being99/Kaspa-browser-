package com.example.util

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.webkit.WebView
import org.json.JSONArray
import org.json.JSONObject
import java.lang.ref.WeakReference

object BrowserBackgroundPlayback {
    private const val POLL_INTERVAL_MS = 1000L
    private val handler = Handler(Looper.getMainLooper())
    private var webViewRef: WeakReference<WebView>? = null
    private var appContext: Context? = null
    private var enabled = false
    private var hasObservedPlayback = false
    private var lastPlaying = false
    private var lastTitle = ""
    var onMediaStateChanged: ((playing: Boolean, title: String, url: String) -> Unit)? = null
    private var lastUrl = ""

    private var lastDurationMs = 0L
    private var lastServiceUpdateMs = 0L

    private val poll = object : Runnable {
        override fun run() {
            if (!enabled) return
            val webView = webViewRef?.get()
            if (webView == null) {
                handler.postDelayed(this, POLL_INTERVAL_MS)
                return
            }

            runCatching {
                webView.evaluateJavascript(MEDIA_STATE_SCRIPT) { raw ->
                    if (!enabled || webViewRef?.get() !== webView) return@evaluateJavascript
                    runCatching {
                        val decoded = JSONArray("[$raw]").optString(0)
                        val state = JSONObject(decoded)
                        val playing = state.optBoolean("playing", false)
                        val title = state.optString("title").take(180)
                        val artist = state.optString("artist").take(120)
                        val album = state.optString("album").take(120)
                        val url = state.optString("url").take(2048)
                        val positionMs = state.optLong("position", 0L)
                        val durationMs = state.optLong("duration", 0L)
                        val normalizedTitle = title.ifBlank { url }

                        val now = System.currentTimeMillis()
                        val durationDiscovered = playing && lastDurationMs == 0L && durationMs > 0L
                        val periodicSync = playing && (now - lastServiceUpdateMs >= 3000L)
                        val stateChanged = playing != lastPlaying ||
                            normalizedTitle != lastTitle ||
                            url != lastUrl
                        val changed = stateChanged || durationDiscovered || periodicSync
                        val wasPlaying = lastPlaying

                        lastPlaying = playing
                        lastTitle = normalizedTitle
                        lastUrl = url
                        if (durationMs > 0L) lastDurationMs = durationMs
                        if (playing) hasObservedPlayback = true

                        onMediaStateChanged?.invoke(playing, lastTitle, lastUrl)

                        if (changed && (hasObservedPlayback || playing || wasPlaying)) {
                            lastServiceUpdateMs = now
                            val context = appContext ?: return@runCatching
                            val intent = Intent(context, BrowserMediaPlaybackService::class.java)
                                .setAction(BrowserMediaPlaybackService.ACTION_UPDATE)
                                .putExtra(BrowserMediaPlaybackService.EXTRA_PLAYING, playing)
                                .putExtra(BrowserMediaPlaybackService.EXTRA_TITLE, lastTitle)
                                .putExtra(BrowserMediaPlaybackService.EXTRA_ARTIST, artist)
                                .putExtra(BrowserMediaPlaybackService.EXTRA_ALBUM, album)
                                .putExtra(BrowserMediaPlaybackService.EXTRA_URL, lastUrl)
                                .putExtra(BrowserMediaPlaybackService.EXTRA_POSITION, positionMs)
                                .putExtra(BrowserMediaPlaybackService.EXTRA_DURATION, durationMs)
                            runCatching {
                                if (playing) {
                                    androidx.core.content.ContextCompat.startForegroundService(context, intent)
                                } else {
                                    context.startService(intent)
                                }
                            }
                        }
                    }
                }
            }
            handler.postDelayed(this, POLL_INTERVAL_MS)
        }
    }

    fun getBackgroundPlaybackScript(): String = BRAVE_BG_PLAYBACK_SCRIPT

    fun configure(context: Context, webView: WebView?, isEnabled: Boolean) {
        val previousWebView = webViewRef?.get()
        appContext = context.applicationContext
        webViewRef = webView?.let(::WeakReference)
        enabled = isEnabled
        handler.removeCallbacks(poll)
        if (previousWebView !== webView) {
            hasObservedPlayback = false
            lastPlaying = false
            lastDurationMs = 0L
            lastServiceUpdateMs = 0L
        }
        if (isEnabled) {
            webView?.post {
                webView.evaluateJavascript(BRAVE_BG_PLAYBACK_SCRIPT, null)
            }
            handler.post(poll)
        } else {
            hasObservedPlayback = false
            lastPlaying = false
            lastTitle = ""
            lastUrl = ""
            lastDurationMs = 0L
            runCatching {
                context.stopService(Intent(context, BrowserMediaPlaybackService::class.java))
            }
        }
    }

    fun control(play: Boolean) {
        val webView = webViewRef?.get() ?: return
        val js = if (play) {
            "window.__kaspa_user_pause_allowed = false;\n$MEDIA_PLAY_SCRIPT"
        } else {
            "window.__kaspa_user_pause_allowed = true;\n$MEDIA_PAUSE_SCRIPT;\nsetTimeout(function() { window.__kaspa_user_pause_allowed = false; }, 1000);"
        }
        webView.post {
            if (enabled && webViewRef?.get() === webView) {
                webView.evaluateJavascript(js, null)
            }
        }
    }

    fun skipToNext() = dispatchTrackAction("nexttrack")
    fun skipToPrevious() = dispatchTrackAction("previoustrack")

    private fun dispatchTrackAction(action: String) {
        val webView = webViewRef?.get() ?: return
        val js = """
            (function() {
                var action = "$action";
                var handlers = window.__kb_media_action_handlers || {};
                var handler = handlers[action];
                if (typeof handler === 'function') {
                    try { handler.call(navigator.mediaSession, { action: action }); return true; } catch (_) {}
                }
                var labels = action === 'nexttrack' ? /next|skip forward|forward track/i : /previous|prev|back track|skip back/i;
                var selectors = ['button[aria-label]', '[role="button"][aria-label]', 'button[title]', '[role="button"][title]', 'button[data-testid]', '[role="button"][data-testid]'];
                for (var i = 0; i < selectors.length; i++) {
                    var nodes = document.querySelectorAll(selectors[i]);
                    for (var j = 0; j < nodes.length; j++) {
                        var node = nodes[j];
                        var label = [node.getAttribute('aria-label'), node.getAttribute('title'), node.getAttribute('data-testid')].join(' ');
                        if (labels.test(label) && !node.disabled) { node.click(); return true; }
                    }
                }
                return false;
            })()
        """.trimIndent()
        webView.post {
            if (enabled && webViewRef?.get() === webView) webView.evaluateJavascript(js, null)
        }
    }

    fun seekTo(positionMs: Long) {
        val webView = webViewRef?.get() ?: return
        val posSeconds = positionMs / 1000.0
        val js = """
            (function() {
                var visited = [];
                function scan(win) {
                    try {
                        if (!win || visited.indexOf(win) !== -1) return;
                        visited.push(win);
                        win.document.querySelectorAll('audio,video').forEach(function(el) {
                            try { el.currentTime = $posSeconds; } catch(_) {}
                        });
                        var frames = win.document.querySelectorAll('iframe,frame');
                        for (var i = 0; i < frames.length; i++) {
                            try { scan(frames[i].contentWindow); } catch (_) {}
                        }
                    } catch (_) {}
                }
                scan(window);
            })()
        """.trimIndent()
        webView.post {
            if (enabled && webViewRef?.get() === webView) {
                webView.evaluateJavascript(js, null)
            }
        }
    }

    private const val BRAVE_BG_PLAYBACK_SCRIPT = """
        (function() {
            if (window.__brave_bg_playback_installed__) return;

            var host = '';
            var path = '';
            var search = '';
            try {
                host = (window.location && window.location.hostname) ? window.location.hostname.toLowerCase() : '';
                path = (window.location && window.location.pathname) ? window.location.pathname.toLowerCase() : '';
                search = (window.location && window.location.search) ? window.location.search.toLowerCase() : '';
            } catch (e) {}

            // Never modify visibility, focus, or media prototypes on CAPTCHA, anti-bot, auth, or payment pages
            if (host.indexOf('challenges.cloudflare.com') !== -1 ||
                host.indexOf('cloudflare.com') !== -1 ||
                host.indexOf('hcaptcha.com') !== -1 ||
                host.indexOf('recaptcha.net') !== -1 ||
                host.indexOf('arkoselabs.com') !== -1 ||
                host.indexOf('octocaptcha.com') !== -1 ||
                host.indexOf('geetest.com') !== -1 ||
                host.indexOf('friendlycaptcha.com') !== -1 ||
                host.indexOf('captcha-delivery.com') !== -1 ||
                host.indexOf('datadome') !== -1 ||
                host.indexOf('perimeterx') !== -1 ||
                host.indexOf('accounts.google.com') !== -1 ||
                host.indexOf('appleid.apple.com') !== -1 ||
                host.indexOf('login.microsoftonline.com') !== -1 ||
                host.indexOf('auth0.com') !== -1 ||
                host.indexOf('okta.com') !== -1 ||
                host.indexOf('stripe.com') !== -1 ||
                host.indexOf('paypal.com') !== -1 ||
                path.indexOf('/cdn-cgi/') !== -1 ||
                path.indexOf('/recaptcha') !== -1 ||
                path.indexOf('/turnstile') !== -1 ||
                search.indexOf('__cf_chl_') !== -1) {
                return;
            }
            try {
                if ((document.title && document.title.indexOf('Just a moment') !== -1) ||
                    document.getElementById('challenge-running') ||
                    document.getElementById('challenge-form') ||
                    document.querySelector('script[src*="/cdn-cgi/challenge-platform"], div.cf-turnstile')) {
                    return;
                }
            } catch (e) {}
            window.__brave_bg_playback_installed__ = true;

            var isKnownMediaHost = host.indexOf('youtube.com') !== -1 ||
                host.indexOf('youtube-nocookie.com') !== -1 ||
                host.indexOf('youtu.be') !== -1 ||
                host.indexOf('vimeo.com') !== -1 ||
                host.indexOf('dailymotion.com') !== -1 ||
                host.indexOf('twitch.tv') !== -1 ||
                host.indexOf('spotify.com') !== -1 ||
                host.indexOf('soundcloud.com') !== -1 ||
                host.indexOf('bandcamp.com') !== -1 ||
                host.indexOf('mixcloud.com') !== -1 ||
                host.indexOf('rumble.com') !== -1 ||
                host.indexOf('kick.com') !== -1 ||
                host.indexOf('bilibili.com') !== -1;

            // Skip unrelated third-party iframes (e.g. verification/CAPTCHA embeds)
            if (window.top !== window.self && !isKnownMediaHost) {
                return;
            }

            var lastUserInteractionTime = 0;
            var lastVisibilityTransitionTime = 0;
            var hooksInstalled = false;

            function installPlaybackHooks() {
                if (hooksInstalled) return;
                hooksInstalled = true;

                try {
                    var mediaSession = navigator.mediaSession;
                    if (mediaSession && !mediaSession.__kb_handlers_wrapped && mediaSession.setActionHandler) {
                        var originalSetActionHandler = mediaSession.setActionHandler.bind(mediaSession);
                        var handlers = window.__kb_media_action_handlers = window.__kb_media_action_handlers || {};
                        mediaSession.setActionHandler = function(action, handler) {
                            if (action === 'nexttrack' || action === 'previoustrack' || action === 'play' || action === 'pause' || action === 'seekto') handlers[action] = handler;
                            return originalSetActionHandler(action, handler);
                        };
                        mediaSession.__kb_handlers_wrapped = true;
                    }
                } catch (e) {}

                try {
                    Object.defineProperty(document, 'hidden', {
                        get: function() { return false; },
                        configurable: true
                    });
                    Object.defineProperty(document, 'visibilityState', {
                        get: function() { return 'visible'; },
                        configurable: true
                    });
                    Object.defineProperty(document, 'webkitVisibilityState', {
                        get: function() { return 'visible'; },
                        configurable: true
                    });
                    document.hasFocus = function() { return true; };
                } catch (e) {}

                try {
                    document.addEventListener('visibilitychange', function(e) {
                        lastVisibilityTransitionTime = Date.now();
                        if (e && e.stopImmediatePropagation) e.stopImmediatePropagation();
                    }, true);
                    window.addEventListener('pagehide', function(e) {
                        lastVisibilityTransitionTime = Date.now();
                        if (e && e.stopImmediatePropagation) e.stopImmediatePropagation();
                    }, true);
                    window.addEventListener('blur', function() {
                        lastVisibilityTransitionTime = Date.now();
                    }, true);
                } catch (e) {}

                try {
                    ['click', 'pointerdown', 'touchstart', 'keydown'].forEach(function(evtName) {
                        window.addEventListener(evtName, function() {
                            lastUserInteractionTime = Date.now();
                        }, true);
                    });

                    var origPause = HTMLMediaElement.prototype.pause;
                    HTMLMediaElement.prototype.pause = function() {
                        var now = Date.now();
                        var recentlyBackgrounded = (now - lastVisibilityTransitionTime) < 1500;
                        var isUserTriggered = window.__kaspa_user_pause_allowed || ((now - lastUserInteractionTime) < 800);
                        if (recentlyBackgrounded && !isUserTriggered) {
                            return;
                        }
                        return origPause.apply(this, arguments);
                    };
                } catch (e) {}

                try {
                    var AudioCtx = window.AudioContext || window.webkitAudioContext;
                    if (AudioCtx && AudioCtx.prototype) {
                        var origSuspend = AudioCtx.prototype.suspend;
                        if (origSuspend) {
                            AudioCtx.prototype.suspend = function() {
                                var now = Date.now();
                                var recentlyBackgrounded = (now - lastVisibilityTransitionTime) < 1500;
                                var isUserTriggered = window.__kaspa_user_pause_allowed || ((now - lastUserInteractionTime) < 800);
                                if (recentlyBackgrounded && !isUserTriggered) {
                                    return Promise.resolve();
                                }
                                return origSuspend.apply(this, arguments);
                            };
                        }
                    }
                } catch (e) {}
            }

            if (isKnownMediaHost) {
                installPlaybackHooks();
            } else {
                // Only activate visibility/focus/pause overrides if the page actually plays audio/video
                document.addEventListener('play', function(e) {
                    if (e && e.target && (e.target.tagName === 'AUDIO' || e.target.tagName === 'VIDEO')) {
                        installPlaybackHooks();
                    }
                }, true);
            }
        })();
    """

    private const val MEDIA_STATE_SCRIPT = """
        (function() {
            var result = {playing:false, title:document.title || '', artist:'', album:'', url:location.href, position:0, duration:0};
            var visited = [];
            function scan(win) {
                try {
                    if (!win || visited.indexOf(win) !== -1) return;
                    visited.push(win);
                    var doc = win.document;
                    var media = Array.from(doc.querySelectorAll('audio,video'));
                    var active = media.find(function(el) { return !el.paused && !el.ended; });
                    var current = active || media.find(function(el) { return !el.ended; });
                    var session = win.navigator && win.navigator.mediaSession;
                    var sessionPlaying = !!(session && session.playbackState === 'playing');
                    
                    if (current) {
                        result.position = Math.floor((current.currentTime || 0) * 1000);
                        result.duration = Math.floor((current.duration || 0) * 1000);
                    }
                    if (session && session.metadata) {
                        if (session.metadata.title) result.title = session.metadata.title;
                        if (session.metadata.artist) result.artist = session.metadata.artist;
                        if (session.metadata.album) result.album = session.metadata.album;
                    }
                    if (session && session.positionState) {
                        try {
                            if (session.positionState.duration) result.duration = Math.floor(session.positionState.duration * 1000);
                            if (session.positionState.position) result.position = Math.floor(session.positionState.position * 1000);
                        } catch (_) {}
                    }
                    if (active || sessionPlaying) {
                        result.playing = true;
                        if (current && current.getAttribute('title')) {
                            result.title = result.title || current.getAttribute('title');
                        } else if (doc.title) {
                            result.title = result.title || doc.title;
                        }
                        result.url = win.location.href || result.url;
                        return;
                    }
                    var frames = doc.querySelectorAll('iframe,frame');
                    for (var i = 0; i < frames.length; i++) {
                        try {
                            scan(frames[i].contentWindow);
                            if (result.playing) return;
                        } catch (_) {}
                    }
                } catch (_) {}
            }
            scan(window);
            return JSON.stringify(result);
        })()
    """

    private const val MEDIA_PLAY_SCRIPT = """
        (function() {
            var visited = [];
            function scan(win) {
                try {
                    if (!win || visited.indexOf(win) !== -1) return;
                    visited.push(win);
                    var doc = win.document;
                    var media = Array.from(doc.querySelectorAll('audio,video'));
                    var target = media.find(function(el) { return !el.paused && !el.ended; }) || media.find(function(el) { return !el.ended; });
                    if (target) {
                        var promise = target.play();
                        if (promise && promise.catch) promise.catch(function() {});
                    }
                    var frames = doc.querySelectorAll('iframe,frame');
                    for (var i = 0; i < frames.length; i++) {
                        try { scan(frames[i].contentWindow); } catch (_) {}
                    }
                } catch (_) {}
            }
            scan(window);
        })()
    """

    private const val MEDIA_PAUSE_SCRIPT = """
        (function() {
            var visited = [];
            function scan(win) {
                try {
                    if (!win || visited.indexOf(win) !== -1) return;
                    visited.push(win);
                    win.document.querySelectorAll('audio,video').forEach(function(el) {
                        if (!el.paused) el.pause();
                    });
                    var frames = win.document.querySelectorAll('iframe,frame');
                    for (var i = 0; i < frames.length; i++) {
                        try { scan(frames[i].contentWindow); } catch (_) {}
                    }
                } catch (_) {}
            }
            scan(window);
        })()
    """
}
