package com.example.iptv

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
object LivePlayerHolder {
    var exoPlayer: ExoPlayer? = null
    var currentStreamId: String = ""
    var activeChannel: LiveChannel? = null

    // Stato per la gestione dell'errore di playback e tentativi di riconnessione (es: "Errore playback (1/5)")
    var playbackErrorState by mutableStateOf<String?>(null)

    private val handler = Handler(Looper.getMainLooper())
    private var stallCheckRunnable: Runnable? = null
    private var retryRunnable: Runnable? = null

    private var retryCount = 0
    private var currentStreamUrl: String = ""

    fun getPlayer(context: Context): ExoPlayer {
        if (exoPlayer == null) {
            val httpDataSourceFactory = DefaultHttpDataSource.Factory()
                .setUserAgent("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36")
                .setAllowCrossProtocolRedirects(true)

            val mediaSourceFactory = DefaultMediaSourceFactory(context.applicationContext)
                .setDataSourceFactory(httpDataSourceFactory)

            exoPlayer = ExoPlayer.Builder(context.applicationContext)
                .setMediaSourceFactory(mediaSourceFactory)
                .build().apply {
                    playWhenReady = true
                    addListener(object : Player.Listener {
                        override fun onPlaybackStateChanged(playbackState: Int) {
                            when (playbackState) {
                                Player.STATE_BUFFERING -> {
                                    if (playbackErrorState == null) {
                                        scheduleStallCheck(context)
                                    }
                                }
                                Player.STATE_READY -> {
                                    cancelStallCheck()
                                    cancelRetryRunnable()
                                    retryCount = 0
                                    playbackErrorState = null
                                }
                                Player.STATE_ENDED -> {
                                    cancelStallCheck()
                                }
                                else -> {}
                            }
                        }

                        override fun onPlayerError(error: PlaybackException) {
                            cancelStallCheck()
                            triggerRetryProcess(context)
                        }
                    })
                }
        }
        return exoPlayer!!
    }

    fun playStream(context: Context, channel: LiveChannel, streamUrl: String) {
        activeChannel = channel
        currentStreamId = channel.streamId
        currentStreamUrl = streamUrl

        // Reset dei tentativi e dell'errore per il nuovo canale
        cancelRetryProcess()
        retryCount = 0
        playbackErrorState = null

        val player = getPlayer(context)
        val currentUri = player.currentMediaItem?.localConfiguration?.uri?.toString()
        if (currentUri != streamUrl || !player.isPlaying) {
            player.setMediaItem(MediaItem.fromUri(streamUrl))
            player.prepare()
            player.play()
        }

        scheduleStallCheck(context)
    }

    private fun triggerRetryProcess(context: Context) {
        cancelStallCheck()
        cancelRetryRunnable()

        if (retryCount < 5) {
            retryCount++
            playbackErrorState = "Errore playback ($retryCount/5)"

            val runnable = Runnable {
                if (currentStreamUrl.isNotEmpty()) {
                    val player = getPlayer(context)
                    player.setMediaItem(MediaItem.fromUri(currentStreamUrl))
                    player.prepare()
                    player.play()
                    scheduleStallCheck(context)
                }
            }
            retryRunnable = runnable
            handler.postDelayed(runnable, 5000L)
        } else {
            playbackErrorState = "Errore playback (5/5)"
        }
    }

    private fun scheduleStallCheck(context: Context) {
        cancelStallCheck()
        val runnable = Runnable {
            triggerRetryProcess(context)
        }
        stallCheckRunnable = runnable
        handler.postDelayed(runnable, 6000L)
    }

    private fun cancelStallCheck() {
        stallCheckRunnable?.let { handler.removeCallbacks(it) }
        stallCheckRunnable = null
    }

    private fun cancelRetryRunnable() {
        retryRunnable?.let { handler.removeCallbacks(it) }
        retryRunnable = null
    }

    private fun cancelRetryProcess() {
        cancelStallCheck()
        cancelRetryRunnable()
    }

    fun stopStream() {
        cancelRetryProcess()
        playbackErrorState = null
        currentStreamId = ""
        currentStreamUrl = ""
        exoPlayer?.let { player ->
            player.stop()
            player.clearMediaItems()
        }
    }
}
