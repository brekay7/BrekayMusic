package id.brekay.music

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebChromeClient
import org.json.JSONArray

internal val youtubeId = Regex("[A-Za-z0-9_-]{11}")

// Send only the validated id and playback offset to the official player.
// The app package identifies the embedding Android client as required by YouTube.
internal fun embedPage(packageName: String, videoId: String, offsetMs: Long): String {
    require(youtubeId.matches(videoId))
    require(packageName.matches(Regex("[A-Za-z0-9._]+")))
    val start = offsetMs.coerceAtLeast(0L) / 1000
    return """
        <!doctype html><html lang="id">
        <meta name="viewport" content="width=device-width,initial-scale=1">
        <meta name="referrer" content="strict-origin-when-cross-origin">
        <style>body,html,#video{margin:0;width:100%;height:100%;border:0;background:black}</style>
        <div id="video"></div>
        <script>
        var player, ready=false, errorCode=0, started=false, quality='';
        function onYouTubeIframeAPIReady() {
          player=new YT.Player('video',{
            host:'https://www.youtube.com',
            videoId:'$videoId',
            playerVars:{controls:1,autoplay:1,playsinline:1,fs:0,start:$start,hl:'id',origin:'https://$packageName'},
            events:{
              onReady:function(e){ready=true;e.target.playVideo();},
              onStateChange:function(e){if(e.data===1)started=true;},
              onPlaybackQualityChange:function(e){quality=e.data;},
              onError:function(e){errorCode=e.data||1;}
            }});
        }
        function snapshot(){
          if(errorCode)return [errorCode];
          if(!ready)return null;
          return [0,player.getPlayerState(),player.getCurrentTime(),player.getPlaybackRate(),
            player.getAvailablePlaybackRates()||[1],started,quality];
        }
        function jump(seconds) {
          if(!ready)return;
          var target=Math.max(0,player.getCurrentTime()+seconds);
          player.seekTo(Math.min(target,player.getDuration()||target),true);
        }
        function rate(step) {
          if(!ready)return;
          var list=player.getAvailablePlaybackRates(), index=list.indexOf(player.getPlaybackRate());
          if(index>=0 && list[index+step])player.setPlaybackRate(list[index+step]);
        }
        function toggle(){
          if(!ready)return;
          var state=player.getPlayerState();
          if(state===1||state===3)player.pauseVideo();else player.playVideo();
        }
        </script>
        <script src="https://www.youtube.com/iframe_api"></script></html>
    """.trimIndent()
}

internal data class VideoState(
    val error: Int = 0, val playing: Boolean = false, val seconds: Double = 0.0,
    val rate: Double = 1.0, val rates: List<Double> = listOf(1.0), val started: Boolean = false,
    val quality: String? = null
) {
    fun allows(step: Int): Boolean {
        val index = rates.indexOf(rate)
        return index >= 0 && index + step in rates.indices
    }
    val speed get() = rate.toString().removeSuffix(".0") + "×"

    companion object {
        fun parse(value: String?): VideoState? = runCatching {
            val data = JSONArray(value ?: return null)
            val code = data.getInt(0)
            if (code != 0) return VideoState(error = code)
            val rates = data.getJSONArray(4)
            VideoState(playing = data.getInt(1) in listOf(1, 3),
                seconds = data.optDouble(2, 0.0).coerceAtLeast(0.0),
                rate = data.optDouble(3, 1.0),
                rates = List(rates.length()) { rates.getDouble(it) },
                started = data.optBoolean(5),
                quality = when (data.optString(6)) {
                    "tiny" -> "144p"
                    "small" -> "240p"
                    "medium" -> "360p"
                    "large" -> "480p"
                    "hd720" -> "720p"
                    "hd1080" -> "1080p"
                    "hd1440" -> "1440p"
                    "hd2160" -> "2160p"
                    else -> null
                })
        }.getOrNull()
    }
}

@SuppressLint("SetJavaScriptEnabled")
internal fun youtubeView(context: Context, id: String, startMs: Long, failed: () -> Unit): WebView {
    val content = embedPage(context.packageName, id, startMs)
    return WebView(context).apply {
        setBackgroundColor(android.graphics.Color.BLACK)
        settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            // The video screen is only opened by an explicit user action.
            mediaPlaybackRequiresUserGesture = false
        }
        webChromeClient = WebChromeClient()
        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                if (request.url.toString() == "about:blank") return false
                if (request.url.scheme != "https") return true
                if (!request.isForMainFrame) return false
                val domain = request.url.host.orEmpty()
                if (request.hasGesture() && (domain == "youtube.com" || domain.endsWith(".youtube.com"))) {
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, request.url)) }
                }
                return true
            }
            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                failed()
                return true
            }
        }
        loadDataWithBaseURL("https://${context.packageName}/", content, "text/html", "UTF-8", null)
    }
}
