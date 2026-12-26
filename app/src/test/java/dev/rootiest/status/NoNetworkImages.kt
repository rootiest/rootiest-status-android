package dev.rootiest.status

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.annotation.DelicateCoilApi
import coil3.serviceLoaderEnabled
import org.junit.rules.ExternalResource

// For a test of a screen with service icons: Coil's image loader without a network fetcher, so they never load from icons.rootiest.fyi and
// always show the plain logo that stands in for them. Coil keeps one loader for the whole JVM: it is taken out again, so the next test does not
// get this one, made with a finished test's application.
@OptIn(DelicateCoilApi::class)
class NoNetworkImages : ExternalResource() {
    override fun before() = SingletonImageLoader.setUnsafe(
        ImageLoader.Builder(ApplicationProvider.getApplicationContext<Context>()).serviceLoaderEnabled(false).build(),
    )

    override fun after() = SingletonImageLoader.reset()
}
