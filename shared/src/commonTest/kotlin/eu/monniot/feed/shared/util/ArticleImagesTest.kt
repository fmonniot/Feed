package eu.monniot.feed.shared.util

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Pure image helpers shared by both readers (spec/ARTICLE_RENDERING_CASES.md, AR-13 and AR-15). */
class ArticleImagesTest {

    // ---- AR-13: tracking pixels and icons ----

    @Test
    fun ar13_parseImageDimensionAcceptsPlainAndPxValuesOnly() {
        assertEquals(1, parseImageDimension("1"))
        assertEquals(32, parseImageDimension(" 32 "))
        assertEquals(32, parseImageDimension("32px"))
        assertEquals(32, parseImageDimension("32PX"))
        assertNull(parseImageDimension("50%"))
        assertNull(parseImageDimension("auto"))
        assertNull(parseImageDimension(""))
        assertNull(parseImageDimension(null))
        assertNull(parseImageDimension("-1"))
        assertNull(parseImageDimension("1.5"))
        assertNull(parseImageDimension("9999999999"))
    }

    @Test
    fun ar13_oneByOneImageIsATrackingPixel() {
        assertTrue(isTrackingImage("https://example.com/p.gif", "1", "1"))
        assertTrue(isTrackingImage("https://example.com/p.gif", "2", "2"))
        assertTrue(isTrackingImage("https://example.com/p.gif", "0", "0"))
        // Either side is enough: a 1px-tall spacer, a 1px-wide spacer.
        assertTrue(isTrackingImage("https://example.com/p.gif", "800", "1"))
        assertTrue(isTrackingImage("https://example.com/p.gif", null, "1px"))
        assertFalse(isTrackingImage("https://example.com/p.gif", "3", "3"))
        assertFalse(isTrackingImage("https://example.com/p.gif", null, null))
        assertFalse(isTrackingImage("https://example.com/p.gif", "100%", "auto"))
    }

    @Test
    fun ar13_knownStatEndpointsAreTrackersWhateverTheirDeclaredSize() {
        // Netflix / Medium shape.
        assertTrue(isTrackingImage("https://medium.com/_/stat?event=post.clientViewed&referrerSource=full_rss&postId=abc", null, null))
        assertTrue(isKnownTrackerUrl("https://pixel.wp.com/b.gif?v=wpcom"))
        assertTrue(isKnownTrackerUrl("//stats.wp.com/g.gif?blog=1"))
        assertTrue(isKnownTrackerUrl("http://feeds.feedburner.com/~r/Blog/~4/AbCdEf"))
        assertTrue(isKnownTrackerUrl("https://www.google-analytics.com/collect?v=1"))
        assertTrue(isKnownTrackerUrl("https://www.facebook.com/tr?id=1&ev=PageView"))
    }

    @Test
    fun ar13_ordinaryImagesAreNotTrackers() {
        assertFalse(isKnownTrackerUrl("https://medium.com/max/1200/photo.png"))
        assertFalse(isKnownTrackerUrl("https://cdn-images-1.medium.com/max/1200/photo.png"))
        assertFalse(isKnownTrackerUrl("https://example.com/medium.com/_/stat"))
        assertFalse(isKnownTrackerUrl("https://notmedium.com/_/stat"))
        assertFalse(isKnownTrackerUrl("https://feeds.feedburner.com/~ff/Blog?d=yIl2AUoC8zA"))
        assertFalse(isKnownTrackerUrl("/relative/stat.gif"))
    }

    @Test
    fun ar13_declaredIconSizeKeepsSmallDeclaredSizesOnly() {
        // AddToAny share icon shape.
        assertEquals(DeclaredSize(32, 32), declaredIconSize("32", "32"))
        assertEquals(DeclaredSize(16, null), declaredIconSize("16px", null))
        assertEquals(DeclaredSize(null, 24), declaredIconSize(null, "24"))
        assertEquals(DeclaredSize(64, 64), declaredIconSize("64", "64"))
        assertNull(declaredIconSize("65", "65"))
        assertNull(declaredIconSize("32", "400"))
        assertNull(declaredIconSize("800", null))
        assertNull(declaredIconSize(null, null))
        assertNull(declaredIconSize("100%", null))
    }

    @Test
    fun ar13_inlineImageSizePrefersTheDeclaredSizeThenTheNaturalSizeOfSmallImages() {
        assertEquals(DeclaredSize(32, 32), inlineImageSize(DeclaredSize(32, 32), 512, 512))
        assertEquals(DeclaredSize(48, 20), inlineImageSize(null, 48, 20))
        // A normal image, or one whose size is not known yet, fills the column.
        assertNull(inlineImageSize(null, 800, 600))
        assertNull(inlineImageSize(null, 64, 600))
        assertNull(inlineImageSize(null, null, null))
        assertNull(inlineImageSize(DeclaredSize(null, null), null, 20))
    }

    @Test
    fun ar13_decodeHtmlEntitiesDecodesCommonReferencesAndLeavesTheRest() {
        assertEquals("a=1&b=2", decodeHtmlEntities("a=1&amp;b=2"))
        assertEquals("\"it's\" – ok…", decodeHtmlEntities("&quot;it&#39;s&quot; &ndash; ok&hellip;"))
        assertEquals("’", decodeHtmlEntities("&#8217;"))
        assertEquals("’", decodeHtmlEntities("&#x2019;"))
        assertEquals("😀", decodeHtmlEntities("&#x1F600;"))
        assertEquals("&bogus; &#0; & x", decodeHtmlEntities("&bogus; &#0; & x"))
        // One pass only: an encoded ampersand does not turn the following text into a reference.
        assertEquals("&lt;", decodeHtmlEntities("&amp;lt;"))
        assertEquals("javascript:x", decodeHtmlEntities("&#106;avascript:x"))
    }

    // ---- AR-15: image captions ----

    @Test
    fun ar15_theTitleIsTheCaption() {
        // xkcd 376 shape.
        assertEquals(
            "I'm not saying it's a rule, but the punchline is here.",
            imageCaption("I&#39;m not saying it&#39;s a rule, but the punchline is here.", "Some alt"),
        )
    }

    @Test
    fun ar15_emptyBlankAndAltDuplicatesAreSkipped() {
        assertNull(imageCaption(null, "alt"))
        assertNull(imageCaption("", "alt"))
        assertNull(imageCaption("   \n\t ", "alt"))
        assertNull(imageCaption("A photo", "A photo"))
        assertNull(imageCaption("  a   PHOTO ", "A photo"))
        assertEquals("A photo of a cat", imageCaption("A photo of a cat", "A photo"))
        assertEquals("only a title", imageCaption("only a title", null))
    }

    @Test
    fun ar15_controlCharactersAndWhitespaceRunsAreNormalised() {
        assertEquals("one two three", imageCaption("one\ntwo\u0000 \u0007three", null))
    }

    @Test
    fun ar15_longTitlesAreCapped() {
        val long = "word ".repeat(400)
        val caption = imageCaption(long, null)!!
        assertTrue(caption.length <= IMAGE_CAPTION_MAX_LENGTH + 1, "${caption.length}")
        assertTrue(caption.endsWith("…"))
        // A title of exactly the limit is untouched.
        val exact = "a".repeat(IMAGE_CAPTION_MAX_LENGTH)
        assertEquals(exact, imageCaption(exact, null))
    }

    @Test
    fun ar15_theCapDoesNotSplitASurrogatePair() {
        val title = "a".repeat(IMAGE_CAPTION_MAX_LENGTH - 1) + "\uD83D\uDE00\uD83D\uDE00"
        val caption = imageCaption(title, null)!!
        assertTrue(caption.endsWith("…"))
        assertFalse(caption.dropLast(1).last().isHighSurrogate())
    }

    @Test
    fun review_decodingCanBeSkippedForAnAlreadyDecodedTitle() {
        // Source text `&amp;lt;` is the characters "&lt;"; one decoding pass gives "&lt;", two give "<".
        assertEquals("Use &lt; for less-than", imageCaption("Use &amp;lt; for less-than", null))
        assertEquals("Use &lt; for less-than", imageCaption("Use &lt; for less-than", null, decodeEntities = false))
        // The alt comparison follows the same switch.
        assertNull(imageCaption("a &amp; b", "a & b", decodeEntities = true))
        assertNull(imageCaption("a &amp; b", "A &amp; B", decodeEntities = false))
    }

    @Test
    fun review_pixelsAreConvertedToDpWithTheScreenDensity() {
        assertEquals(40, pixelsToDp(40, 1f))
        assertEquals(16, pixelsToDp(42, 2.625f))
        assertEquals(1, pixelsToDp(1, 3f))
        assertEquals(0, pixelsToDp(0, 2f))
        assertEquals(0, pixelsToDp(10, 0f))
    }

    @Test
    fun review_aNaturalSizeIsClassifiedInDpNotPixels() {
        // 150 px on a 2.625x screen is 57 dp: an icon. The same 150 px on a 1x screen is 150 dp: not.
        assertEquals(DeclaredSize(57, 57), inlineImageSize(null, pixelsToDp(150, 2.625f), pixelsToDp(150, 2.625f)))
        assertNull(inlineImageSize(null, pixelsToDp(150, 1f), pixelsToDp(150, 1f)))
        // A big photo is never an icon, whatever the density.
        assertNull(inlineImageSize(null, pixelsToDp(1200, 3f), pixelsToDp(800, 3f)))
    }
}
