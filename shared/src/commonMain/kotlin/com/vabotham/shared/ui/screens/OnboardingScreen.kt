package com.vabotham.shared.ui.screens

import com.vabotham.shared.resources.*
import org.jetbrains.compose.resources.stringResource

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import com.vabotham.shared.ui.theme.KntIcons
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.DrawableResource
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vabotham.shared.state.UiMessage
import com.vabotham.shared.ui.components.KntBrandMark
import com.vabotham.shared.ui.components.kntVerticalScrollbar
import com.vabotham.shared.ui.components.localizedUiMessage
import com.vabotham.shared.ui.theme.KntTheme
import com.vabotham.shared.ui.theme.KntRadii

private val HeroBreakpoint = 840.dp
private val HeroIndigoTop = Color(0xFF1A1840)
private val HeroNavyMid = Color(0xFF11152B)
private val HeroObsidianBottom = Color(0xFF0B0D14)
private val HeroAccentGlow = Color(0x2B6366F1)
private val HeroEmeraldGlow = Color(0x1610B981)
private val HeroDotColor = Color(0x14C7D2FE)
private val HeroPillBg = Color(0x1AFFFFFF)
private val HeroPillBorder = Color(0x2EFFFFFF)
private val HeroTextSoft = Color(0xFFC7D2FE)
private val HeroTextMuted = Color(0xFF94A3B8)
private val HeroPreviewBg = Color(0xCC121629)
private val HeroPreviewBorder = Color(0xFF28304D)
private val HeroLaneBg = Color(0xFF181D33)
private val HeroCardBg = Color(0xFF212742)
private val HeroCardBar = Color(0x38E2E8F0)
private val HeroCardBarSubtle = Color(0x2294A3B8)
private val BrandIndigo = Color(0xFF6366F1)
private val BrandAmber = Color(0xFFF59E0B)
private val BrandEmerald = Color(0xFF10B981)

@Composable
fun OnboardingScreen(
    onSignInClick: () -> Unit,
    onToggleTheme: () -> Unit,
    errorMessage: UiMessage? = null,
    signingIn: Boolean = false,
    showThemeToggle: Boolean = true,
) {
    val errorText = errorMessage?.let { localizedUiMessage(it) }
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        if (maxWidth >= HeroBreakpoint) {
            DesktopOnboardingSplit(
                viewportHeight = maxHeight,
                onSignInClick = onSignInClick,
                onToggleTheme = onToggleTheme,
                errorText = errorText,
                signingIn = signingIn,
                showThemeToggle = showThemeToggle,
            )
        } else {
            MobileOnboardingLayout(
                viewportHeight = maxHeight,
                onSignInClick = onSignInClick,
                onToggleTheme = onToggleTheme,
                errorText = errorText,
                signingIn = signingIn,
                showThemeToggle = showThemeToggle,
            )
        }
    }
}

@Composable
private fun DesktopOnboardingSplit(
    viewportHeight: Dp,
    onSignInClick: () -> Unit,
    onToggleTheme: () -> Unit,
    errorText: String?,
    signingIn: Boolean,
    showThemeToggle: Boolean,
) {
    val c = KntTheme.colors
    Row(modifier = Modifier.fillMaxSize().background(c.bg)) {
        // Left: calm branded hero canvas (scroll attached to full pane for seamless wheel scroll)
        val heroScrollState = rememberScrollState()
        Box(
            modifier = Modifier
                .weight(1.08f)
                .fillMaxHeight()
                .heroBackdrop()
                .kntVerticalScrollbar(heroScrollState)
                .verticalScroll(heroScrollState),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 520.dp)
                    .fillMaxWidth()
                    .heightIn(min = viewportHeight)
                    .padding(horizontal = 48.dp, vertical = 40.dp),
                verticalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterVertically),
            ) {
                BrandHeaderRow(textColor = Color.White, iconSize = 38.dp)

                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    BrandEyebrowPill()
                    Text(
                        text = stringResource(Res.string.onboarding_tagline),
                        color = Color.White,
                        fontSize = 44.sp,
                        lineHeight = 50.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.8).sp,
                    )
                    Text(
                        text = stringResource(Res.string.onboarding_body),
                        color = HeroTextSoft,
                        style = MaterialTheme.typography.bodyLarge,
                        lineHeight = 26.sp,
                    )
                }

                AbstractWorkspacePreview()

                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    HeroFeatureRow(
                        icon = KntIcons.ViewKanban,
                        label = stringResource(Res.string.onboarding_feature_boards),
                        tint = Color(0xFF818CF8),
                    )
                    HeroFeatureRow(
                        icon = KntIcons.NotificationsActive,
                        label = stringResource(Res.string.onboarding_feature_reminders),
                        tint = Color(0xFFFBBF24),
                    )
                    HeroFeatureRow(
                        icon = KntIcons.Timer,
                        label = stringResource(Res.string.onboarding_feature_focus),
                        tint = Color(0xFF34D399),
                    )
                }
            }
        }

        // Subtle vertical seam between hero canvas and sign-in surface
        Box(
            modifier = Modifier
                .width(1.dp)
                .fillMaxHeight()
                .background(c.borderSubtle),
        )

        // Right: focused sign-in panel (scroll attached to full pane for seamless wheel scroll)
        Box(
            modifier = Modifier
                .weight(0.92f)
                .fillMaxHeight()
                .background(if (c.dark) c.bg else c.surface),
        ) {
            val signInScrollState = rememberScrollState()
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .kntVerticalScrollbar(signInScrollState)
                    .verticalScroll(signInScrollState),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(max = 380.dp)
                        .fillMaxWidth()
                        .heightIn(min = viewportHeight)
                        .padding(horizontal = 32.dp, vertical = 72.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = stringResource(Res.string.ui_welcome_to_vabotham),
                            color = c.textPrimary,
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = stringResource(Res.string.onboarding_signin_subtitle),
                            color = c.textSecondary,
                            style = MaterialTheme.typography.bodyMedium,
                            lineHeight = 22.sp,
                        )
                    }

                    if (!errorText.isNullOrBlank()) {
                        OnboardingErrorBanner(errorText = errorText)
                    }

                    SignInPrimaryButton(
                        onSignInClick = onSignInClick,
                        signingIn = signingIn,
                    )

                    HorizontalDivider(color = c.borderSubtle)

                    Text(
                        text = stringResource(Res.string.onboarding_sign_in_note),
                        style = MaterialTheme.typography.labelMedium,
                        color = c.textSecondary,
                        textAlign = TextAlign.Center,
                        lineHeight = 18.sp,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            if (showThemeToggle) {
                ThemeToggleButton(
                    onToggleTheme = onToggleTheme,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(20.dp),
                )
            }
        }
    }
}

@Composable
private fun MobileOnboardingLayout(
    viewportHeight: Dp,
    onSignInClick: () -> Unit,
    onToggleTheme: () -> Unit,
    errorText: String?,
    signingIn: Boolean,
    showThemeToggle: Boolean,
) {
    val c = KntTheme.colors
    val mobileScrollState = rememberScrollState()
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(c.bg)
            .kntVerticalScrollbar(mobileScrollState)
            .verticalScroll(mobileScrollState),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 460.dp)
                .fillMaxWidth()
                .heightIn(min = viewportHeight)
                .padding(20.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                BrandHeaderRow(textColor = c.textPrimary, iconSize = 32.dp)
                if (showThemeToggle) {
                    ThemeToggleButton(onToggleTheme = onToggleTheme)
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(KntRadii.rXl))
                        .heroBackdrop()
                        .padding(24.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        BrandEyebrowPill()
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                text = stringResource(Res.string.onboarding_tagline),
                                color = Color.White,
                                fontSize = 34.sp,
                                lineHeight = 40.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = (-0.6).sp,
                            )
                            Text(
                                text = stringResource(Res.string.onboarding_body),
                                style = MaterialTheme.typography.bodyMedium,
                                color = HeroTextSoft,
                                lineHeight = 22.sp,
                            )
                        }
                        HorizontalDivider(color = Color(0x1FFFFFFF))
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            HeroFeatureRow(
                                icon = KntIcons.ViewKanban,
                                label = stringResource(Res.string.onboarding_feature_boards),
                                tint = Color(0xFF818CF8),
                            )
                            HeroFeatureRow(
                                icon = KntIcons.NotificationsActive,
                                label = stringResource(Res.string.onboarding_feature_reminders),
                                tint = Color(0xFFFBBF24),
                            )
                            HeroFeatureRow(
                                icon = KntIcons.Timer,
                                label = stringResource(Res.string.onboarding_feature_focus),
                                tint = Color(0xFF34D399),
                            )
                        }
                    }
                }

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    if (!errorText.isNullOrBlank()) {
                        OnboardingErrorBanner(errorText = errorText)
                    }

                    SignInPrimaryButton(
                        onSignInClick = onSignInClick,
                        signingIn = signingIn,
                    )

                    Text(
                        text = stringResource(Res.string.onboarding_sign_in_note),
                        style = MaterialTheme.typography.labelMedium,
                        color = c.textSecondary,
                        textAlign = TextAlign.Center,
                        lineHeight = 18.sp,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            Spacer(Modifier.height(4.dp))
        }
    }
}

private fun Modifier.heroBackdrop(): Modifier = this
    .background(
        brush = Brush.verticalGradient(
            colorStops = arrayOf(
                0.0f to HeroIndigoTop,
                0.55f to HeroNavyMid,
                1.0f to HeroObsidianBottom,
            ),
        ),
    )
    .drawBehind {
        // Subtle radial ambient washes matching VaboTham Indigo + Emerald tokens
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(HeroAccentGlow, Color.Transparent),
                center = Offset(size.width * 0.12f, size.height * 0.10f),
                radius = maxOf(size.width, size.height) * 0.65f,
            ),
            radius = maxOf(size.width, size.height) * 0.65f,
            center = Offset(size.width * 0.12f, size.height * 0.10f),
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(HeroEmeraldGlow, Color.Transparent),
                center = Offset(size.width * 0.88f, size.height * 0.88f),
                radius = maxOf(size.width, size.height) * 0.50f,
            ),
            radius = maxOf(size.width, size.height) * 0.50f,
            center = Offset(size.width * 0.88f, size.height * 0.88f),
        )
        // Calm low-opacity dot grid
        val step = 28.dp.toPx()
        var y = step / 2f
        while (y < size.height) {
            var x = step / 2f
            while (x < size.width) {
                drawCircle(color = HeroDotColor, radius = 1.2.dp.toPx(), center = Offset(x, y))
                x += step
            }
            y += step
        }
    }

@Composable
private fun BrandHeaderRow(textColor: Color, iconSize: androidx.compose.ui.unit.Dp) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        KntBrandMark(size = iconSize)
        Spacer(Modifier.width(12.dp))
        Text(
            text = stringResource(Res.string.app_name),
            color = textColor,
            fontSize = if (iconSize >= 36.dp) 22.sp else 18.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.2).sp,
        )
    }
}

@Composable
private fun BrandEyebrowPill() {
    Surface(
        color = HeroPillBg,
        shape = RoundedCornerShape(KntRadii.rPill),
        border = BorderStroke(1.dp, HeroPillBorder),
    ) {
        Text(
            text = stringResource(Res.string.ui_desktop_and_mobile_sync),
            color = Color(0xFFE0E7FF),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            letterSpacing = 0.2.sp,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
        )
    }
}

@Composable
private fun HeroFeatureRow(
    icon: DrawableResource,
    label: String,
    tint: Color,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(RoundedCornerShape(KntRadii.rMd))
                .background(tint.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(icon),
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(16.dp),
            )
        }
        Text(
            text = label,
            color = Color(0xFFE2E8F0),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
        )
    }
}

/** Purely visual 3-lane board motif — zero fake English copy so every locale stays spotless. */
@Composable
private fun AbstractWorkspacePreview() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(KntRadii.rLg))
            .background(HeroPreviewBg)
            .border(1.dp, HeroPreviewBorder, RoundedCornerShape(KntRadii.rLg))
            .padding(14.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        PreviewLane(
            dotColor = BrandIndigo,
            modifier = Modifier.weight(1f),
            cards = listOf(0.78f to false, 0.56f to false),
        )
        PreviewLane(
            dotColor = BrandAmber,
            modifier = Modifier.weight(1f),
            cards = listOf(0.66f to false, 0.82f to false),
        )
        PreviewLane(
            dotColor = BrandEmerald,
            modifier = Modifier.weight(1f),
            cards = listOf(0.72f to true),
        )
    }
}

@Composable
private fun PreviewLane(
    dotColor: Color,
    cards: List<Pair<Float, Boolean>>,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(KntRadii.rMd))
            .background(HeroLaneBg)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(Modifier.size(7.dp).clip(CircleShape).background(dotColor))
            Box(
                Modifier
                    .height(6.dp)
                    .fillMaxWidth(0.5f)
                    .clip(RoundedCornerShape(3.dp))
                    .background(HeroTextMuted.copy(alpha = 0.4f)),
            )
        }
        cards.forEach { (widthFraction, done) ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(KntRadii.rMd))
                    .background(if (done) Color(0xFF132620) else HeroCardBg)
                    .border(
                        width = 1.dp,
                        color = if (done) Color(0xFF1E4B3B) else Color(0x14FFFFFF),
                        shape = RoundedCornerShape(KntRadii.rMd),
                    )
                    .padding(horizontal = 9.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (done) {
                        Box(
                            modifier = Modifier
                                .size(12.dp)
                                .clip(CircleShape)
                                .background(BrandEmerald),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                painter = painterResource(KntIcons.Check),
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(8.dp),
                            )
                        }
                    }
                    Box(
                        Modifier
                            .height(6.dp)
                            .fillMaxWidth(widthFraction)
                            .clip(RoundedCornerShape(3.dp))
                            .background(HeroCardBar),
                    )
                }
                Box(
                    Modifier
                        .height(5.dp)
                        .fillMaxWidth(0.42f)
                        .clip(RoundedCornerShape(3.dp))
                        .background(HeroCardBarSubtle),
                )
            }
        }
    }
}

@Composable
private fun ThemeToggleButton(
    onToggleTheme: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = KntTheme.colors
    IconButton(onClick = onToggleTheme, modifier = modifier) {
        Icon(
            painter = painterResource(if (c.dark) KntIcons.LightMode else KntIcons.DarkMode),
            contentDescription = if (c.dark) {
                stringResource(Res.string.ui_switch_to_light_mode)
            } else {
                stringResource(Res.string.ui_switch_to_dark_mode)
            },
            tint = c.textSecondary,
        )
    }
}

@Composable
private fun OnboardingErrorBanner(errorText: String) {
    val c = KntTheme.colors
    Surface(
        color = c.dangerSoft,
        shape = RoundedCornerShape(KntRadii.rMd),
        modifier = Modifier
            .fillMaxWidth()
            .semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        Text(
            text = errorText,
            color = c.dangerText,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(12.dp),
        )
    }
}

@Composable
private fun SignInPrimaryButton(
    onSignInClick: () -> Unit,
    signingIn: Boolean,
) {
    val c = KntTheme.colors
    Button(
        onClick = onSignInClick,
        modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
        shape = RoundedCornerShape(KntRadii.rMd),
        colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = Color.White),
    ) {
        Text(
            text = if (signingIn) {
                stringResource(Res.string.ui_open_sign_in_browser_again)
            } else {
                stringResource(Res.string.ui_sign_in_or_create_account)
            },
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            modifier = Modifier.weight(1f, fill = false),
        )
        Spacer(Modifier.width(8.dp))
        Icon(painterResource(KntIcons.ArrowForward), contentDescription = null, modifier = Modifier.size(18.dp))
    }
}
