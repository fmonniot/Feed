package eu.monniot.feed.ui.login

import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import eu.monniot.feed.ui.shell.ProvideWindowLayout
import eu.monniot.feed.ui.theme.FeedTheme
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LoginScreenTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var hostView: View

    private fun setLoginScreen(onLoginClick: (String, String) -> Unit = { _, _ -> }) {
        composeTestRule.setContent {
            hostView = LocalView.current
            FeedTheme {
                // Derives LocalWindowLayout from the Robolectric window qualifier, like MainActivity.
                ProvideWindowLayout {
                    LoginScreen(
                        isLoading = false,
                        errorMessage = null,
                        serverUrl = "http://192.168.1.10:3000/",
                        onLoginClick = onLoginClick,
                        onErrorDismiss = {},
                    )
                }
            }
        }
    }

    private fun dispatchImeInset(px: Int) {
        val insets = WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, px))
            .setVisible(WindowInsetsCompat.Type.ime(), true)
            .build()
        composeTestRule.runOnUiThread { ViewCompat.dispatchApplyWindowInsets(hostView.rootView, insets) }
        composeTestRule.waitForIdle()
    }

    @Test
    fun usernameImeNextMovesFocusToPasswordField() {
        setLoginScreen()

        composeTestRule.onNodeWithTag("username").performImeAction()

        composeTestRule.onNodeWithTag("password").assertIsFocused()
    }

    @Test
    fun passwordImeGoSubmitsLoginWithTypedCredentials() {
        var capturedUser: String? = null
        var capturedPass: String? = null
        setLoginScreen { user, pass ->
            capturedUser = user
            capturedPass = pass
        }

        composeTestRule.onNodeWithTag("username").performTextInput("admin")
        composeTestRule.onNodeWithTag("password").performTextInput("secret")
        composeTestRule.onNodeWithTag("password").performImeAction()

        assertEquals("admin", capturedUser)
        assertEquals("secret", capturedPass)
    }

    @Test
    fun passwordImeGoDoesNotSubmitWhenFieldsBlank() {
        var loginCallCount = 0
        setLoginScreen { _, _ -> loginCallCount++ }

        composeTestRule.onNodeWithTag("password").performImeAction()

        assertEquals(0, loginCallCount)
    }

    @Test
    fun showHideToggleRevealsAndMasksPassword() {
        setLoginScreen()

        composeTestRule.onNodeWithTag("password").performTextInput("secret")

        // Initially masked: SHOW toggle is visible, HIDE is not
        composeTestRule.onNodeWithText("Show").assertExists()

        // Click SHOW to reveal
        composeTestRule.onNodeWithText("Show").performClick()

        // After reveal: toggle text changes to HIDE
        composeTestRule.onNodeWithText("Hide").assertExists()
        // The password field now shows the actual text
        composeTestRule.onNodeWithTag("password").assertTextEquals("secret")

        // Click HIDE to re-mask
        composeTestRule.onNodeWithText("Hide").performClick()

        // Toggle text returns to SHOW
        composeTestRule.onNodeWithText("Show").assertExists()
    }

    @Test
    fun showHideToggleIsDisabledWhileLoading() {
        composeTestRule.setContent {
            FeedTheme {
                LoginScreen(
                    isLoading = true,
                    errorMessage = null,
                    onLoginClick = { _, _ -> },
                    onErrorDismiss = {},
                )
            }
        }

        // The SHOW text exists but clicking should not toggle
        composeTestRule.onNodeWithText("Show").assertExists()
        composeTestRule.onNodeWithText("Show").performClick()

        // Should still show SHOW (not HIDE) because the toggle is disabled
        composeTestRule.onNodeWithText("Show").assertExists()
    }

    @Test
    fun loginFieldsHaveCorrectAutofillContentTypes() {
        setLoginScreen()

        composeTestRule.onNodeWithTag("username")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.ContentType, ContentType.Username))

        composeTestRule.onNodeWithTag("password")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.ContentType, ContentType.Password))
    }

    // ---------------------------------------------------------------------------
    // BUG-24: Server URL toggle exists on the login screen
    // ---------------------------------------------------------------------------

    @Test
    fun serverUrlToggleExistsOnLoginScreen() {
        setLoginScreen()

        composeTestRule.onNodeWithTag("server_url_toggle")
            .performScrollTo()
            .assertExists()
    }

    // ---------------------------------------------------------------------------
    // BUG-24: Expanding server URL toggle reveals URL input
    // ---------------------------------------------------------------------------

    @Test
    fun expandingServerUrlToggleRevealsUrlInput() {
        setLoginScreen()

        // Scroll to and tap the toggle to expand
        composeTestRule.onNodeWithTag("server_url_toggle")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()

        // The server URL input field should now be visible
        composeTestRule.onNodeWithTag("server_url")
            .performScrollTo()
            .assertExists()
        // The apply button should be visible
        composeTestRule.onNodeWithTag("server_url_apply")
            .performScrollTo()
            .assertExists()
    }

    // ---------------------------------------------------------------------------
    // BUG-24: Server URL input shows the current URL when expanded
    // ---------------------------------------------------------------------------

    @Test
    fun serverUrlInputShowsCurrentUrl() {
        composeTestRule.setContent {
            FeedTheme {
                LoginScreen(
                    isLoading = false,
                    errorMessage = null,
                    serverUrl = "http://192.168.1.10:3000/",
                    onLoginClick = { _, _ -> },
                    onErrorDismiss = {},
                )
            }
        }

        // Expand the server URL section
        composeTestRule.onNodeWithTag("server_url_toggle")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()

        // The input should be pre-filled with the current URL
        composeTestRule.onNodeWithTag("server_url")
            .performScrollTo()
            .assertTextEquals("http://192.168.1.10:3000/")
    }

    // ---------------------------------------------------------------------------
    // BUG-24: Apply button fires onServerUrlChange callback
    // ---------------------------------------------------------------------------

    @Test
    fun applyButtonFiresServerUrlChangeCallback() {
        var capturedUrl: String? = null

        composeTestRule.setContent {
            FeedTheme {
                LoginScreen(
                    isLoading = false,
                    errorMessage = null,
                    serverUrl = "http://192.168.1.10:3000/",
                    onLoginClick = { _, _ -> },
                    onErrorDismiss = {},
                    onServerUrlChange = { capturedUrl = it },
                )
            }
        }

        // Expand and click apply
        composeTestRule.onNodeWithTag("server_url_toggle")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("server_url_apply")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()

        assertEquals("http://192.168.1.10:3000/", capturedUrl)
    }

    // ---------------------------------------------------------------------------
    // BUG-24: Server URL error is displayed when provided
    // ---------------------------------------------------------------------------

    @Test
    fun serverUrlErrorIsDisplayedWhenProvided() {
        composeTestRule.setContent {
            FeedTheme {
                LoginScreen(
                    isLoading = false,
                    errorMessage = null,
                    serverUrl = "http://192.168.1.10:3000/",
                    serverUrlError = "Not a valid URL.",
                    onLoginClick = { _, _ -> },
                    onErrorDismiss = {},
                )
            }
        }

        // Expand the server URL section
        composeTestRule.onNodeWithTag("server_url_toggle")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("server_url_error")
            .performScrollTo()
            .assertExists()
        composeTestRule.onNodeWithText("Not a valid URL.")
            .performScrollTo()
            .assertExists()
    }

    // ---------------------------------------------------------------------------
    // BUG-27: Spec-aligned copy
    // ---------------------------------------------------------------------------

    @Test
    fun loginSubtitleIsOneSentence() {
        setLoginScreen()

        // Spec (§Mobile Android · Login): subtitle is one sentence
        composeTestRule.onNodeWithText("Your feeds, quietly waiting.").assertExists()
    }

    @Test
    fun passwordShowToggleUsesSentenceCase() {
        setLoginScreen()

        // Spec (§Web · Login, §Copy): "Show" not "SHOW"
        composeTestRule.onNodeWithText("Show").assertExists()
    }

    // ---------------------------------------------------------------------------
    // #143: inner-screen login (VISUAL_SPEC §Mobile (Android) · Login)
    // ---------------------------------------------------------------------------

    private fun column() = composeTestRule.onNodeWithTag(LOGIN_COLUMN_TAG).getUnclippedBoundsInRoot()

    @Test
    @Config(qualifiers = "w933dp-h704dp-land")
    fun expanded_formIsA440dpColumn_centredBothWays() {
        setLoginScreen()

        val c = column()
        assertEquals(440f, (c.right - c.left).value, 0.5f)
        assertEquals("centred horizontally", 933f / 2f, (c.left + c.right).value / 2f, 0.5f)
        assertEquals("centred vertically", 704f / 2f, (c.top + c.bottom).value / 2f, 1f)
        assertTrue("the whole form fits, so it is not scrolled/clipped", c.top.value >= 0f && c.bottom.value <= 704f)
    }

    @Test
    @Config(qualifiers = "w704dp-h933dp-port")
    fun medium_formIsA440dpColumn_centredBothWays() {
        setLoginScreen()

        val c = column()
        assertEquals(440f, (c.right - c.left).value, 0.5f)
        assertEquals(704f / 2f, (c.left + c.right).value / 2f, 0.5f)
        assertEquals(933f / 2f, (c.top + c.bottom).value / 2f, 1f)
    }

    @Test
    @Config(qualifiers = "w475dp-h751dp-port")
    fun compact_formStaysFullWidth_andTopAligned() {
        setLoginScreen()

        val c = column()
        assertEquals(0f, c.left.value, 0.5f)
        assertEquals(475f, c.right.value, 0.5f)
        assertEquals("top-aligned as before", 0f, c.top.value, 0.5f)
    }

    @Test
    @Config(qualifiers = "w933dp-h704dp-land")
    fun expanded_keyboardUp_topAligns_andSignInSitsAboveTheKeyboard() {
        setLoginScreen()
        composeTestRule.onNodeWithTag("password").performClick()

        dispatchImeInset(360)

        val c = column()
        assertEquals("stops centring: pinned to the top", 0f, c.top.value, 0.5f)
        assertTrue("the column no longer extends under the keyboard", c.bottom.value <= 704f - 360f + 0.5f)
        val signIn = composeTestRule.onNodeWithTag(LOGIN_SIGN_IN_TAG).getUnclippedBoundsInRoot()
        assertTrue("Sign in bottom ${signIn.bottom} is above the keyboard top (344dp)", signIn.bottom.value <= 704f - 360f + 0.5f)
        assertTrue("Sign in is scrolled into view, not above the screen", signIn.top.value >= 0f)
        composeTestRule.onNodeWithTag("password").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w475dp-h751dp-port")
    fun compact_keyboardUp_signInSitsAboveTheKeyboard() {
        setLoginScreen()
        composeTestRule.onNodeWithTag("password").performClick()

        dispatchImeInset(300)

        val signIn = composeTestRule.onNodeWithTag(LOGIN_SIGN_IN_TAG).getUnclippedBoundsInRoot()
        assertTrue("Sign in bottom ${signIn.bottom} is above the keyboard top (451dp)", signIn.bottom.value <= 751f - 300f + 0.5f)
    }
}
