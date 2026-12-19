package dev.dotsuite.ghostboard.core.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Shapes
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Refined Ghost Dark palette, evolved from the desktop `ui/ghost.qss` identity. */
object GhostColors {
    val Background = Color(0xFF0B0D0E)
    val TopBar = Color(0xFF0E1113)
    val Card = Color(0xFF14181B)
    val CardElevated = Color(0xFF1A2024)
    val CardBorder = Color(0xFF23292E)
    val PinnedCard = Color(0xFF1B1910)
    val PinnedBorder = Color(0xFF473C1B)
    val Field = Color(0xFF121619)
    val FieldBorder = Color(0xFF272E34)
    val Button = Color(0xFF181C20)
    val ButtonBorder = Color(0xFF2B3238)
    val Green = Color(0xFF00FF41)
    val GreenSoft = Color(0xFF5EE889)
    val GreenDark = Color(0xFF0F2B18)
    val GreenBorder = Color(0xFF1F5A33)
    val Text = Color(0xFFE4E8EB)
    val ItemText = Color(0xFFD5DADF)
    val Muted = Color(0xFF8C97A0)
    val Meta = Color(0xFF68737C)
    val Pin = Color(0xFFE5BC57)
    val Danger = Color(0xFFFF7B7B)
    val DangerDark = Color(0xFF2A1416)
    val DangerBorder = Color(0xFF6A3236)
    val Warning = Color(0xFFFFA938)
    val WarningDark = Color(0xFF261A09)
    val WarningBorder = Color(0xFF5F3E12)
}

/** Monospaced text styles for card content, metadata, and the DotGhostBoard wordmark. */
object GhostText {
    val Item = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontSize = 13.5.sp,
        lineHeight = 20.sp,
        color = GhostColors.ItemText,
        textDirection = TextDirection.Content,
    )
    val Meta = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontSize = 11.sp,
        color = GhostColors.Meta,
    )
    val Brand = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontSize = 17.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.3).sp,
        color = GhostColors.Green,
    )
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
            surfaceContainerHigh = GhostColors.CardElevated,
            surfaceContainerHighest = GhostColors.CardElevated,
            outline = GhostColors.FieldBorder,
            outlineVariant = GhostColors.CardBorder,
            error = GhostColors.Danger,
        ),
        shapes = Shapes(
            extraSmall = RoundedCornerShape(6.dp),
            small = RoundedCornerShape(8.dp),
            medium = RoundedCornerShape(10.dp),
            large = RoundedCornerShape(14.dp),
            extraLarge = RoundedCornerShape(18.dp),
        ),
        content = content,
    )
}

private val ButtonShape = RoundedCornerShape(10.dp)
private val ButtonPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)

/** Primary action button with dark neon-green fill and crisp border. */
@Composable
fun GhostButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    Button(
        onClick = onClick,
        modifier = modifier.heightIn(min = 48.dp),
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

/** Secondary or danger outlined button. */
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
        modifier = modifier.heightIn(min = 46.dp),
        enabled = enabled,
        shape = ButtonShape,
        contentPadding = ButtonPadding,
        border = BorderStroke(1.dp, if (danger) GhostColors.DangerBorder else GhostColors.ButtonBorder),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = if (danger) GhostColors.DangerDark else GhostColors.Button,
            contentColor = if (danger) GhostColors.Danger else GhostColors.Text,
            disabledContentColor = GhostColors.Meta,
        ),
        content = content,
    )
}

/** Elevated Ghost Dark card, softly amber-tinted when pinned. */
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

/** Compact pill badge with optional leading vector icon. */
@Composable
fun GhostBadge(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = GhostColors.GreenSoft,
    icon: ImageVector? = null,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(color.copy(alpha = 0.10f))
            .border(1.dp, color.copy(alpha = 0.35f), RoundedCornerShape(6.dp))
            .padding(horizontal = 7.dp, vertical = 3.dp),
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(12.dp))
        }
        Text(
            text = text,
            color = color,
            style = TextStyle(fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.2.sp),
        )
    }
}

/** Brand header with the vector Ghost badge, wordmark, and trailing actions. */
@Composable
fun GhostHeader(
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(GhostColors.GreenDark)
                    .border(1.dp, GhostColors.GreenBorder, RoundedCornerShape(10.dp)),
            ) {
                Icon(
                    imageVector = GhostIcons.Ghost,
                    contentDescription = null,
                    tint = GhostColors.Green,
                    modifier = Modifier.size(20.dp),
                )
            }
            Text("DotGhostBoard", style = GhostText.Brand)
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            content = actions,
        )
    }
}

/** Tinted warning callout with a vector warning icon. */
@Composable
fun GhostNotice(text: String, modifier: Modifier = Modifier) {
    Row(
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(GhostColors.WarningDark)
            .border(1.dp, GhostColors.WarningBorder, RoundedCornerShape(10.dp))
            .padding(12.dp),
    ) {
        Icon(
            imageVector = GhostIcons.Warning,
            contentDescription = null,
            tint = GhostColors.Warning,
            modifier = Modifier.padding(top = 1.dp).size(18.dp),
        )
        Text(
            text = text,
            color = GhostColors.Warning,
            style = MaterialTheme.typography.bodySmall.copy(lineHeight = 18.sp),
        )
    }
}

/** Styled rounded search field with leading search icon and trailing clear button. */
@Composable
fun GhostSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    clearDescription: String = "",
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        placeholder = { Text(placeholder, color = GhostColors.Meta) },
        leadingIcon = {
            Icon(
                imageVector = GhostIcons.Search,
                contentDescription = null,
                tint = GhostColors.Muted,
                modifier = Modifier.size(18.dp),
            )
        },
        trailingIcon = if (value.isNotEmpty()) {
            {
                IconButton(onClick = { onValueChange("") }) {
                    Icon(
                        imageVector = GhostIcons.Close,
                        contentDescription = clearDescription,
                        tint = GhostColors.Muted,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        } else {
            null
        },
        singleLine = true,
        shape = RoundedCornerShape(12.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = GhostColors.Field,
            unfocusedContainerColor = GhostColors.Field,
            focusedBorderColor = GhostColors.GreenBorder,
            unfocusedBorderColor = GhostColors.FieldBorder,
            cursorColor = GhostColors.Green,
            focusedTextColor = GhostColors.Text,
            unfocusedTextColor = GhostColors.Text,
        ),
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
        modifier = modifier.fillMaxWidth(),
    )
}

/** Centered empty state with a subtle Ghost icon medallion. */
@Composable
fun GhostEmptyState(
    icon: ImageVector,
    message: String,
    modifier: Modifier = Modifier,
    textModifier: Modifier = Modifier,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 40.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(56.dp)
                .clip(CircleShape)
                .background(GhostColors.Card)
                .border(1.dp, GhostColors.CardBorder, CircleShape),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = GhostColors.GreenSoft,
                modifier = Modifier.size(26.dp),
            )
        }
        Text(
            text = message,
            color = GhostColors.Muted,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            modifier = textModifier,
        )
    }
}

/** Segmented tab pill item with icon, label, and numeric count pill. */
@Composable
fun RowScope.GhostSegmentTab(
    selected: Boolean,
    icon: ImageVector,
    label: String,
    count: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bg = if (selected) GhostColors.GreenDark else Color.Transparent
    val border = if (selected) GhostColors.GreenBorder else Color.Transparent
    val content = if (selected) GhostColors.Green else GhostColors.Muted
    Surface(
        shape = RoundedCornerShape(9.dp),
        color = bg,
        border = BorderStroke(1.dp, border),
        modifier = modifier
            .weight(1f)
            .clip(RoundedCornerShape(9.dp))
            .clickable(onClick = onClick),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
        ) {
            Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(
                text = label,
                color = if (selected) GhostColors.Text else GhostColors.Muted,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                ),
                maxLines = 1,
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = count.toString(),
                color = content,
                style = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 11.sp, fontWeight = FontWeight.Bold),
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (selected) GhostColors.Green.copy(alpha = 0.14f) else GhostColors.CardElevated)
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
    }
}

/** Section header with leading vector icon for grouped settings cards. */
@Composable
fun GhostSectionHeader(
    icon: ImageVector,
    title: String,
    modifier: Modifier = Modifier,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier,
    ) {
        Icon(icon, contentDescription = null, tint = GhostColors.Green, modifier = Modifier.size(18.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            color = GhostColors.GreenSoft,
        )
    }
}
