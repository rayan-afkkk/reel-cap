package com.reelcap.app.render

import android.content.Context
import androidx.media3.common.util.Clock
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.transformer.DefaultAssetLoaderFactory
import androidx.media3.transformer.DefaultDecoderFactory
import androidx.media3.transformer.Transformer

/**
 * A player for videos on the phone itself.
 *
 * It reads up to 8 seconds or [megabytes] ahead. The usual choice is 50 seconds, up to 140 MB: meant for the internet, and
 * enough to slow the whole app down with a long video open. And when the phone's first decoder won't take a video (too
 * big, a rare kind, or busy), the next one gets a try: without that, such a video didn't play at all.
 */
internal fun localPlayer(context: Context, megabytes: Int): ExoPlayer.Builder =
    ExoPlayer.Builder(context, DefaultRenderersFactory(context).setEnableDecoderFallback(true))
        .setLoadControl(
            DefaultLoadControl.Builder()
                .setBufferDurationsMs(8_000, 8_000, 200, 400)
                .setTargetBufferBytes(megabytes shl 20)
                .setPrioritizeTimeOverSizeThresholds(false)
                .build(),
        )

/** The same second try for everything that is written: exports, joined clips, the light copy. */
internal fun Transformer.Builder.withAnyDecoder(context: Context): Transformer.Builder = setAssetLoaderFactory(
    DefaultAssetLoaderFactory(context, DefaultDecoderFactory.Builder(context).setEnableDecoderFallback(true).build(), Clock.DEFAULT),
)
