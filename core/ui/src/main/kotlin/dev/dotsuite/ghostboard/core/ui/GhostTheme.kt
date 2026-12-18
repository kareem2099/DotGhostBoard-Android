package dev.dotsuite.ghostboard.core.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Shapes
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The desktop's Ghost Dark palette, from `ui/ghost.qss`. */
object GhostColors {
    val Background = Color(0xFF0F0F0F)
    val TopBar = Color(0xFF111111)
    val Card = Color(0xFF151718)
    val CardBorder = Color(0xFF25282B)
    val PinnedCard = Color(0xFF181811)
    val PinnedBorder = Color(0xFF34311F)
    val Field = Color(0xFF161819)
    val FieldBorder = Color(0xFF292D30)
    val Button = Color(0xFF1E1E1E)
    val ButtonBorder = Color(0xFF2A2A2A)
    val Green = Color(0xFF00FF41)
    val GreenSoft = Color(0xFF66DF8D)
    val GreenDark = Color(0xFF16301E)
    val GreenBorder = Color(0xFF244C30)
    val Text = Color(0xFFD6D9DB)
    val ItemText = Color(0xFFCDD1D3)
    val Muted = Color(0xFF8C969D)
    val Meta = Color(0xFF646B70)
    val Pin = Color(0xFFD2AE55)
    val Danger = Color(0xFFE27676)
    val DangerBorder = Color(0xFF623737)
    val Warning = Color(0xFFFF9900)
}

/** The desktop's monospaced text styles for card content and metadata. */
object GhostText {
    val Item = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp, lineHeight = 19.sp, color = GhostColors.ItemText, textDirection = TextDirection.Content)
    val Meta = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = GhostColors.Meta)
    val Brand = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = GhostColors.Green)
}

@Composable
fun GhostTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = GhostColors.Green,
            onPrimary = Color(0xFF00210A),
            primaryContainer = GhostColors.GreenDark,
            onPrimaryContainer = GhostColors.Green,
            secondaryContainer = GhostColors.GreenDark,
            onSecondaryContainer = GhostColors.GreenSoft,
            background = GhostColors.Background,
            surface = GhostColors.Background,
            onSurface = GhostColors.Text,
            onSurfaceVariant = GhostColors.Muted,
            surfaceContainer = GhostColors.Card,
            surfaceContainerHigh = GhostColors.Card,
            surfaceContainerHighest = GhostColors.Card,
            outline = GhostColors.FieldBorder,
            outlineVariant = GhostColors.CardBorder,
            error = GhostColors.Danger,
        ),
        shapes = Shapes(
            extraSmall = RoundedCornerShape(5.dp),
            small = RoundedCornerShape(6.dp),
            medium = RoundedCornerShape(8.dp),
            large = RoundedCornerShape(10.dp),
            extraLarge = RoundedCornerShape(12.dp),
        ),
        content = content,
    )
}

private val ButtonShape = RoundedCornerShape(6.dp)
private val ButtonPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)

/** The main action, in the desktop's dark green style rather than a solid neon fill. */
@Composable
fun GhostButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    Button(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        shape = ButtonShape,
        contentPadding = ButtonPadding,
        border = BorderStroke(1.dp, if (enabled) GhostColors.GreenBorder else GhostColors.ButtonBorder),
        colors = ButtonDefaults.buttonColors(
            containerColor = GhostColors.GreenDark,
            contentColor = GhostColors.Green,
            disabledContainerColor = GhostColors.Button,
            disabledContentColor = GhostColors.Meta,
        ),
        content = content,
    )
}

/** A secondary action, like the desktop's plain toolbar buttons. */
@Composable
fun GhostOutlinedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    danger: Boolean = false,
    content: @Composable RowScope.() -> Unit,
) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        shape = ButtonShape,
        contentPadding = ButtonPadding,
        border = BorderStroke(1.dp, if (danger) GhostColors.DangerBorder else GhostColors.ButtonBorder),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = GhostColors.Button,
            contentColor = if (danger) GhostColors.Danger else GhostColors.Text,
            disabledContentColor = GhostColors.Meta,
        ),
        content = content,
    )
}

/** The desktop's item card: dark, thinly bordered, and amber-tinted when pinned. */
@Composable
fun GhostCard(
    modifier: Modifier = Modifier,
    pinned: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier = modifier,
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, if (pinned) GhostColors.PinnedBorder else GhostColors.CardBorder),
        colors = CardDefaults.cardColors(containerColor = if (pinned) GhostColors.PinnedCard else GhostColors.Card),
        content = content,
    )
}

/** A small type badge, like the desktop's green `TEXT` label. */
@Composable
fun GhostBadge(text: String, modifier: Modifier = Modifier, color: Color = GhostColors.GreenSoft) {
    Text(
        text = text,
        color = color,
        style = TextStyle(fontSize = 10.sp, fontWeight = FontWeight.Bold),
        modifier = modifier
            .border(1.dp, color.copy(alpha = 0.4f), RoundedCornerShape(5.dp))
            .padding(horizontal = 7.dp, vertical = 2.dp),
    )
}

/** The desktop's header: the ghost, the green name, and actions on the far side. */
@Composable
fun GhostHeader(
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier = modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text("👻 DotGhostBoard", style = GhostText.Brand)
        Row(verticalAlignment = Alignment.CenterVertically, content = actions)
    }
}

/** A warning block, using the desktop's orange secret-badge color. */
@Composable
fun GhostNotice(text: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, GhostColors.Warning.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
            .padding(12.dp),
    ) {
        Text(text, color = GhostColors.Warning, style = MaterialTheme.typography.bodyMedium)
    }
}
