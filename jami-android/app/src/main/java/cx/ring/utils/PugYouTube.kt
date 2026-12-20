/*
 *  Pug YouTube player.
 *
 *  This program is free software; you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation; either version 3 of the License, or
 *  (at your option) any later version.
 */
package cx.ring.utils

import android.annotation.SuppressLint
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout

/**
 * Plays YouTube links over the chat with YouTube's own embedded player (youtube-nocookie.com).
 * Nothing loads until the user taps the preview.
 */
object PugYouTube {
    private val idPattern = Regex("^[A-Za-z0-9_-]{11}$")

    /** The video id of a YouTube link, or null. */
    fun videoId(url: String?): String? {
        val uri = try { Uri.parse(url ?: return null) } catch (e: Exception) { return null }
        val host = uri.host?.lowercase()?.removePrefix("www.")?.removePrefix("m.")?.removePrefix("music.") ?: return null
        val id = when (host) {
            "youtu.be" -> uri.pathSegments.firstOrNull()
            "youtube.com", "youtube-nocookie.com" -> when (uri.pathSegments.firstOrNull()) {
                "watch" -> uri.getQueryParameter("v")
                "shorts", "embed", "live", "v" -> uri.pathSegments.getOrNull(1)
                else -> null
            }
            else -> null
        }
        return id?.takeIf { idPattern.matches(it) }
    }

    fun thumbnail(id: String) = "https://i.ytimg.com/vi/$id/hqdefault.jpg"

    private fun startSeconds(url: String): Int = try {
        val t = Uri.parse(url).getQueryParameter("t") ?: ""
        Regex("(?:(\\d+)h)?(?:(\\d+)m)?(?:(\\d+)s?)?").matchEntire(t)?.let { m ->
            (m.groupValues[1].toIntOrNull() ?: 0) * 3600 + (m.groupValues[2].toIntOrNull() ?: 0) * 60 + (m.groupValues[3].toIntOrNull() ?: 0)
        } ?: 0
    } catch (e: Exception) { 0 }

    @SuppressLint("SetJavaScriptEnabled")
    fun play(context: Context, url: String) {
        val id = videoId(url) ?: return
        val dialog = Dialog(context, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        val root = FrameLayout(context).apply { setBackgroundColor(Color.BLACK) }
        val web = WebView(context).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            setBackgroundColor(Color.BLACK)
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    // Links inside the player (the YouTube logo, titles) open in the YouTube app or browser.
                    if (request.isForMainFrame) {
                        try { context.startActivity(Intent(Intent.ACTION_VIEW, request.url)) } catch (_: Exception) {}
                        return true
                    }
                    return false
                }
            }
            webChromeClient = object : WebChromeClient() {
                private var custom: View? = null
                override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                    custom = view
                    root.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                }
                override fun onHideCustomView() {
                    custom?.let { root.removeView(it) }
                    custom = null
                }
            }
        }
        val start = startSeconds(url)
        val html = """<!DOCTYPE html><html><head>
            <meta name="viewport" content="width=device-width, initial-scale=1">
            <meta name="referrer" content="strict-origin-when-cross-origin">
            <style>html,body{margin:0;height:100%;background:#000;display:flex;align-items:center;justify-content:center}
            .v{position:relative;width:100%;padding-top:56.25%}iframe{position:absolute;inset:0;width:100%;height:100%;border:0}</style>
            </head><body><div class="v"><iframe
            src="https://www.youtube-nocookie.com/embed/$id?autoplay=1&playsinline=1&rel=0&start=$start"
            referrerpolicy="strict-origin-when-cross-origin"
            allow="autoplay; encrypted-media; picture-in-picture; fullscreen" allowfullscreen></iframe></div></body></html>"""
        web.loadDataWithBaseURL("https://saltyworks.github.io/pug/", html, "text/html", "utf-8", null)
        root.addView(web, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root.setOnClickListener { dialog.dismiss() }
        dialog.setContentView(root)
        dialog.setOnDismissListener { web.loadUrl("about:blank"); web.destroy() }
        dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        dialog.show()
    }
}
