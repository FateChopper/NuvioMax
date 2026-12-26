package com.nuvio.app.features.media

/**
 * Keeps ads off the pages of [VideoSite]s, for as long as those are built this way. A step that no longer fits a site
 * does nothing, and the page goes on as without it.
 */
internal object SiteAds {
    private val AdHosts = listOf(
        "doubleclick.net", "googleadservices.com", "googlesyndication.com", "adservice.google.com", "imasdk.googleapis.com",
        "amazon-adsystem.com",
    )
    private val AdPaths = listOf("/pagead/", "/api/stats/ads", "/ptracking", "/get_midroll_info")

    fun isAd(host: String?, path: String?): Boolean {
        val name = host?.lowercase() ?: return false
        if (AdHosts.any { name == it || name.endsWith(".$it") }) return true
        return (name == "youtube.com" || name.endsWith(".youtube.com")) && AdPaths.any { path?.startsWith(it) == true }
    }

    /** Runs in each page of [site], before the page's own code where the phone's WebView allows that. */
    fun script(site: VideoSite): String? = when (site) {
        VideoSite.YouTube -> YouTubeScript
        VideoSite.Twitch -> TwitchScript
        VideoSite.Kick -> null
    }

    /**
     * Ads are taken out of what the page is told about a video, places for ads on the page are hidden, and an ad that
     * still plays is skipped.
     */
    private const val YouTubeScript = """
(function () {
  'use strict';
  if (window.__nuvioAds) return;
  window.__nuvioAds = true;
  var fields = ['adPlacements', 'playerAds', 'adSlots', 'adBreakHeartbeatParams'];
  function clean(data) {
    try {
      if (!data || typeof data !== 'object') return data;
      if (Array.isArray(data)) { data.forEach(function (part) { if (part && part.playerResponse) clean(part); }); return data; }
      fields.forEach(function (field) { if (field in data) delete data[field]; });
      if (data.playerResponse) clean(data.playerResponse);
    } catch (e) {}
    return data;
  }
  var parse = JSON.parse;
  JSON.parse = function () { return clean(parse.apply(this, arguments)); };
  var json = Response.prototype.json;
  Response.prototype.json = function () { return json.apply(this, arguments).then(clean); };
  try {
    var first = clean(window.ytInitialPlayerResponse);
    Object.defineProperty(window, 'ytInitialPlayerResponse', {
      configurable: true,
      get: function () { return first; },
      set: function (value) { first = clean(value); }
    });
  } catch (e) {}
  var hidden = [
    'ad-slot-renderer', 'ytm-promoted-sparkles-web-renderer', 'ytm-promoted-sparkles-text-search-renderer',
    'ytm-promoted-video-renderer', 'ytm-companion-ad-renderer', 'ytm-companion-slot', 'ytm-paid-content-overlay-renderer',
    'ytd-ad-slot-renderer', 'ytd-promoted-sparkles-web-renderer', 'ytd-display-ad-renderer', 'ytd-companion-slot-renderer',
    '#masthead-ad', '#player-ads', '.ytp-ad-overlay-container', '.ytp-ad-image-overlay'
  ].join(',') + '{display:none!important}';
  function hide() {
    if (!document.documentElement || document.getElementById('nuvio-ads')) return;
    var style = document.createElement('style');
    style.id = 'nuvio-ads';
    style.textContent = hidden;
    document.documentElement.appendChild(style);
  }
  var muted = null;
  function skip() {
    hide();
    var player = document.querySelector('.html5-video-player.ad-showing, .html5-video-player.ad-interrupting');
    var video = (player || document).querySelector('video');
    if (!player) {
      if (muted !== null && video) { video.muted = muted; muted = null; }
      return;
    }
    var button = player.querySelector('.ytp-ad-skip-button, .ytp-ad-skip-button-modern, .ytp-skip-ad-button');
    if (button) button.click();
    if (!video) return;
    if (muted === null) { muted = video.muted; video.muted = true; }
    if (isFinite(video.duration) && video.duration > 0) video.currentTime = video.duration;
  }
  hide();
  setInterval(skip, 400);
})();
"""

    /** Twitch puts its ads into the stream itself, where nothing can take them out. They are silenced, and the banners hidden. */
    private const val TwitchScript = """
(function () {
  'use strict';
  if (window.__nuvioAds) return;
  window.__nuvioAds = true;
  var hidden = [
    '[data-test-selector="sad-overlay"]', '[data-a-target="outstream-ax-overlay"]', '[aria-label="Advertisement"]',
    '.stream-display-ad__wrapper', '.stream-display-ad__container', '#stream-lowerthird'
  ].join(',') + '{display:none!important}';
  var label = '[data-a-target="video-ad-label"], [data-a-target="video-ad-countdown"], [data-test-selector="ad-banner-default-text"]';
  var muted = null;
  function quiet() {
    if (document.documentElement && !document.getElementById('nuvio-ads')) {
      var style = document.createElement('style');
      style.id = 'nuvio-ads';
      style.textContent = hidden;
      document.documentElement.appendChild(style);
    }
    var video = document.querySelector('video');
    if (!video) return;
    if (document.querySelector(label)) {
      if (muted === null) muted = video.muted;
      video.muted = true;
    } else if (muted !== null) {
      video.muted = muted;
      muted = null;
    }
  }
  quiet();
  setInterval(quiet, 500);
})();
"""
}
