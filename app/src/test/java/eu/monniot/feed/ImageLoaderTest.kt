package eu.monniot.feed

import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.gif.AnimatedImageDecoder
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.size.Size
import coil3.svg.SvgDecoder
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The reader's image loader can decode SVG and animated GIF / WebP (spec/ARTICLE_RENDERING_CASES.md,
 * AR-16). Whether an animated GIF actually *moves* on screen is manual verification (Robolectric has
 * no real `ImageDecoder`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ImageLoaderTest {

    private val context: PlatformContext get() = ApplicationProvider.getApplicationContext()

    private fun decoderFactories(loader: ImageLoader) = loader.components.decoderFactories

    @Test
    fun ar16_theLoaderRegistersTheSvgAndAnimatedImageDecoders() {
        val factories = decoderFactories(buildImageLoader(context))
        assertTrue("SvgDecoder.Factory missing from $factories", factories.any { it is SvgDecoder.Factory })
        assertTrue("AnimatedImageDecoder.Factory missing from $factories", factories.any { it is AnimatedImageDecoder.Factory })
    }

    @Test
    fun ar16_anSvgFileDecodesToAnImage() = runBlocking {
        // A brandur / Let's Encrypt style standalone SVG. Smoke test only: Robolectric's fake
        // BitmapFactory also "decodes" anything, so the registration test above is the real pin.
        val svg = """<svg xmlns="http://www.w3.org/2000/svg" width="120" height="60" viewBox="0 0 120 60"><rect width="120" height="60" fill="#c00"/></svg>"""
        val request = ImageRequest.Builder(context)
            .data(svg.toByteArray())
            .size(Size(240, 120))
            .build()
        val result = buildImageLoader(context).execute(request)
        assertTrue("expected a decoded image, got $result", result is SuccessResult)
        val image = (result as SuccessResult).image
        assertEquals("the 2:1 shape of the SVG is kept", image.width, image.height * 2)
        assertTrue(image.width > 0)
    }
}
