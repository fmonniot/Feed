package eu.monniot.feed.ui.login

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import eu.monniot.feed.ui.components.FeedWordmark
import eu.monniot.feed.ui.shell.LocalWindowLayout
import eu.monniot.feed.ui.shell.WindowLayout
import eu.monniot.feed.ui.theme.ButtonSize
import eu.monniot.feed.ui.theme.FeedTheme
import eu.monniot.feed.ui.theme.IbmPlexSans
import eu.monniot.feed.ui.theme.LocalFeedColors
import eu.monniot.feed.ui.theme.SourceSerif4
import eu.monniot.feed.ui.theme.tokens

/** Width of the login form on the Fold 8 inner screen (Medium / Expanded), padding included. */
val LoginColumnMaxWidth: Dp = 440.dp

/** Test tag on the login form column (the 440dp-capped, optionally centred, scrolling column). */
const val LOGIN_COLUMN_TAG = "login_column"

/** Test tag on the primary Sign in button. */
const val LOGIN_SIGN_IN_TAG = "login_sign_in"

/**
 * Login form. Off Compact (Fold 8 inner screen) the form is held to a [LoginColumnMaxWidth]
 * column centred horizontally and vertically on the panel. While the keyboard is up (any
 * layout) it stops centring, top-aligns, pads for the IME and scrolls so the focused field and
 * Sign in sit just above the keyboard (VISUAL_SPEC §Mobile (Android) · Login). Compact without
 * the keyboard is the original top-aligned full-width form.
 */
@Composable
fun LoginScreen(
    initialUsername: String = "",
    isLoading: Boolean,
    errorMessage: String?,
    serverUrl: String = "",
    serverUrlError: String? = null,
    onLoginClick: (String, String) -> Unit,
    onErrorDismiss: () -> Unit,
    onServerUrlChange: (String) -> Unit = {},
    onServerUrlErrorDismiss: () -> Unit = {},
) {
    var username by remember { mutableStateOf(initialUsername) }
    var password by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var serverUrlExpanded by remember { mutableStateOf(false) }
    var serverUrlInput by remember(serverUrl) { mutableStateOf(serverUrl) }
    val passwordFocusRequester = remember { FocusRequester() }
    val colors = LocalFeedColors.current

    val capWidth = LocalWindowLayout.current != WindowLayout.Compact
    val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    // Centre only while there is room to spare: with the keyboard up the form top-aligns
    // (centring a form that no longer fits would put Sign in under the keyboard).
    val centred = capWidth && !imeVisible

    // Keyboard up: bring the focused field and Sign in into view (the wordmark scrolls off first).
    val usernameInView = remember { BringIntoViewRequester() }
    val passwordInView = remember { BringIntoViewRequester() }
    val serverUrlInView = remember { BringIntoViewRequester() }
    val signInInView = remember { BringIntoViewRequester() }
    var focusedFieldInView by remember { mutableStateOf<BringIntoViewRequester?>(null) }
    LaunchedEffect(imeVisible, focusedFieldInView) {
        if (!imeVisible) return@LaunchedEffect
        // Let imePadding shrink the scroll viewport before scrolling within it.
        withFrameNanos { }
        signInInView.bringIntoView()
        focusedFieldInView?.bringIntoView()
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = colors.panel,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .imePadding(),
            contentAlignment = if (centred) Alignment.Center else Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier
                    .then(if (capWidth) Modifier.widthIn(max = LoginColumnMaxWidth) else Modifier)
                    .fillMaxWidth()
                    .then(if (centred) Modifier else Modifier.fillMaxHeight())
                    .testTag(LOGIN_COLUMN_TAG)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 22.dp),
            ) {
                // ── Top bar: 14px vertical padding, wordmark at 18sp ──
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 14.dp),
                ) {
                    FeedWordmark(fontSize = 18.sp)
                }

                // ── Hero section: 24px padding-top, 8px padding-bottom ──
                Column(
                    modifier = Modifier.padding(top = 24.dp, bottom = 8.dp),
                ) {
                    // Eyebrow
                    Text(
                        text = "SIGN IN",
                        fontFamily = IbmPlexSans,
                        fontWeight = FontWeight.Medium,
                        fontSize = 10.sp,
                        letterSpacing = 0.18.em,
                        color = colors.ink3,
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    // H1
                    Text(
                        text = "Welcome back to your reading room.",
                        fontFamily = SourceSerif4,
                        fontWeight = FontWeight.Medium,
                        fontSize = 30.sp,
                        lineHeight = (30 * 1.1).sp,
                        letterSpacing = (-0.02).em,
                        color = colors.ink,
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    // Subtitle
                    Text(
                        text = "Your feeds, quietly waiting.",
                        fontFamily = SourceSerif4,
                        fontStyle = FontStyle.Italic,
                        fontSize = 14.sp,
                        lineHeight = (14 * 1.45).sp,
                        color = colors.ink2,
                    )
                }

                // ── Form fields: 20px padding-top, 20px gap ──
                Column(
                    modifier = Modifier.padding(top = 20.dp),
                ) {
                    // Username field
                    LoginField(
                        label = "USERNAME",
                        value = username,
                        onValueChange = {
                            username = it
                            if (errorMessage != null) onErrorDismiss()
                        },
                        enabled = !isLoading,
                        tag = "username",
                        viewRequester = usernameInView,
                        onFocusChange = { if (it) focusedFieldInView = usernameInView },
                        autofillContentType = ContentType.Username,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                        keyboardActions = KeyboardActions(onNext = { passwordFocusRequester.requestFocus() }),
                    )

                    Spacer(modifier = Modifier.height(20.dp))

                    // Password field
                    LoginField(
                        label = "PASSWORD",
                        value = password,
                        onValueChange = {
                            password = it
                            if (errorMessage != null) onErrorDismiss()
                        },
                        enabled = !isLoading,
                        tag = "password",
                        viewRequester = passwordInView,
                        onFocusChange = { if (it) focusedFieldInView = passwordInView },
                        isPassword = !passwordVisible,
                        autofillContentType = ContentType.Password,
                        fieldFocusRequester = passwordFocusRequester,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            imeAction = ImeAction.Go,
                        ),
                        keyboardActions = KeyboardActions(onGo = {
                            if (username.isNotBlank() && password.isNotBlank()) onLoginClick(username, password)
                        }),
                        trailingContent = {
                            Text(
                                text = if (passwordVisible) "Hide" else "Show",
                                fontFamily = IbmPlexSans,
                                fontSize = 12.sp,
                                letterSpacing = 0.06.em,
                                color = colors.ink3,
                                modifier = Modifier
                                    .padding(vertical = 12.dp, horizontal = 8.dp)
                                    .clickable(
                                        enabled = !isLoading,
                                        role = Role.Button,
                                    ) {
                                        passwordVisible = !passwordVisible
                                    },
                            )
                        },
                    )

                    // ── Auth error (AUTH-2) ──
                    if (errorMessage != null) {
                        Spacer(modifier = Modifier.height(20.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    color = colors.accentSoft,
                                    shape = RoundedCornerShape(4.dp),
                                )
                                .border(
                                    width = 1.dp,
                                    color = colors.danger,
                                    shape = RoundedCornerShape(4.dp),
                                )
                                .padding(vertical = 8.dp, horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "!",
                                fontFamily = SourceSerif4,
                                fontStyle = FontStyle.Italic,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.danger,
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = errorMessage,
                                fontFamily = IbmPlexSans,
                                fontSize = 12.sp,
                                color = colors.danger,
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(20.dp))

                    // ── Primary button (ButtonSize.Large) ──
                    val primaryButtonTokens = ButtonSize.Large.tokens()
                    Button(
                        onClick = { onLoginClick(username, password) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = primaryButtonTokens.minHeight)
                            .bringIntoViewRequester(signInInView)
                            .testTag(LOGIN_SIGN_IN_TAG),
                        enabled = !isLoading && username.isNotBlank() && password.isNotBlank(),
                        shape = RoundedCornerShape(4.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.ink,
                            contentColor = colors.onAccent,
                            disabledContainerColor = colors.ink.copy(alpha = 0.4f),
                            disabledContentColor = colors.onAccent.copy(alpha = 0.5f),
                        ),
                        contentPadding = primaryButtonTokens.contentPadding,
                    ) {
                        if (isLoading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = colors.onAccent,
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                        }
                        Text(
                            text = "Sign in",
                            fontFamily = IbmPlexSans,
                            fontWeight = FontWeight.Medium,
                            fontSize = primaryButtonTokens.fontSize,
                            letterSpacing = 0.02.em,
                        )
                        Spacer(modifier = Modifier.weight(1f))
                        Text(
                            text = "→",
                            fontFamily = SourceSerif4,
                            fontSize = 18.sp,
                            lineHeight = 18.sp,
                        )
                    }

                    // ── Server URL (collapsible) ──
                    Spacer(modifier = Modifier.height(24.dp))

                    // Tap to expand/collapse
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(
                                enabled = !isLoading,
                                role = Role.Button,
                            ) { serverUrlExpanded = !serverUrlExpanded }
                            .testTag("server_url_toggle"),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "SERVER",
                            fontFamily = IbmPlexSans,
                            fontWeight = FontWeight.Medium,
                            fontSize = 10.sp,
                            letterSpacing = 0.18.em,
                            color = colors.ink3,
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (serverUrlExpanded) "▾" else "›",
                            fontFamily = IbmPlexSans,
                            fontSize = 10.sp,
                            color = colors.ink3,
                        )
                        Spacer(modifier = Modifier.weight(1f))
                        if (!serverUrlExpanded && serverUrl.isNotEmpty()) {
                            Text(
                                text = serverUrl.take(30),
                                fontFamily = IbmPlexSans,
                                fontSize = 11.sp,
                                color = colors.ink3,
                                maxLines = 1,
                            )
                        }
                    }

                    if (serverUrlExpanded) {
                        Spacer(modifier = Modifier.height(10.dp))
                        LoginField(
                            label = "SERVER URL",
                            value = serverUrlInput,
                            onValueChange = {
                                serverUrlInput = it
                                if (serverUrlError != null) onServerUrlErrorDismiss()
                            },
                            enabled = !isLoading,
                            tag = "server_url",
                            viewRequester = serverUrlInView,
                            onFocusChange = { if (it) focusedFieldInView = serverUrlInView },
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Uri,
                                imeAction = ImeAction.Done,
                            ),
                            keyboardActions = KeyboardActions(onDone = {
                                onServerUrlChange(serverUrlInput)
                            }),
                        )
                        if (serverUrlError != null) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = serverUrlError,
                                fontFamily = IbmPlexSans,
                                fontSize = 12.sp,
                                color = colors.danger,
                                modifier = Modifier.testTag("server_url_error"),
                            )
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                        ) {
                            Text(
                                text = "Apply",
                                fontFamily = IbmPlexSans,
                                fontWeight = FontWeight.Medium,
                                fontSize = 12.sp,
                                letterSpacing = 0.02.em,
                                color = if (serverUrlInput.isNotBlank()) colors.accent else colors.muted,
                                modifier = Modifier
                                    .clickable(enabled = serverUrlInput.isNotBlank()) {
                                        onServerUrlChange(serverUrlInput)
                                    }
                                    .padding(vertical = 4.dp, horizontal = 8.dp)
                                    .testTag("server_url_apply"),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LoginField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    tag: String = "",
    isPassword: Boolean = false,
    autofillContentType: ContentType? = null,
    fieldFocusRequester: FocusRequester? = null,
    viewRequester: BringIntoViewRequester? = null,
    onFocusChange: (Boolean) -> Unit = {},
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    trailingContent: @Composable (() -> Unit)? = null,
) {
    val colors = LocalFeedColors.current

    Column(modifier = modifier) {
        // Uppercase label
        Text(
            text = label,
            fontFamily = IbmPlexSans,
            fontSize = 11.sp,
            letterSpacing = 0.14.em,
            color = colors.ink3,
        )
        Spacer(modifier = Modifier.height(6.dp))
        // Input row with bottom border only
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                enabled = enabled,
                singleLine = true,
                textStyle = TextStyle(
                    fontFamily = IbmPlexSans,
                    fontSize = 16.sp,
                    color = if (enabled) colors.ink else colors.muted,
                ),
                cursorBrush = SolidColor(colors.ink),
                keyboardOptions = keyboardOptions,
                keyboardActions = keyboardActions,
                visualTransformation = if (isPassword) PasswordVisualTransformation() else VisualTransformation.None,
                modifier = Modifier
                    .weight(1f)
                    .then(if (autofillContentType != null) Modifier.semantics { contentType = autofillContentType } else Modifier)
                    .then(if (fieldFocusRequester != null) Modifier.focusRequester(fieldFocusRequester) else Modifier)
                    .then(if (viewRequester != null) Modifier.bringIntoViewRequester(viewRequester) else Modifier)
                    .onFocusChanged { onFocusChange(it.isFocused) }
                    .then(if (tag.isNotEmpty()) Modifier.testTag(tag) else Modifier),
                decorationBox = { innerTextField ->
                    innerTextField()
                },
            )
            if (trailingContent != null) {
                Spacer(modifier = Modifier.width(12.dp))
                trailingContent()
            }
        }
        // Bottom border
        HorizontalDivider(
            color = if (enabled) colors.borderStrong else colors.border,
            thickness = 1.dp,
        )
    }
}

@Preview(showBackground = true)
@Composable
fun LoginScreenPreview() {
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
