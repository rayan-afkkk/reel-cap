package com.reelcap.app.di

import com.reelcap.app.caption.CaptionFonts
import com.reelcap.app.caption.CaptionRenderer
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import javax.inject.Qualifier
import javax.inject.Singleton

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class AppScope

@Module
@InstallIn(SingletonComponent::class)
object AppModule {
    @Provides
    @Singleton
    @AppScope
    fun appScope(): CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default + com.reelcap.app.analytics.Analytics.coroutineErrors)

    /** Main-thread renderer for Compose previews (each export creates its own). */
    @Provides
    @Singleton
    fun captionRenderer(fonts: CaptionFonts): CaptionRenderer = CaptionRenderer(fonts)
}
