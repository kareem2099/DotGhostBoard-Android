package dev.dotsuite.ghostboard.core.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/** Lightweight, dependency-free vector icon set tailored to the Ghost Dark UI. */
object GhostIcons {
    private val strokeColor = SolidColor(Color.White)

    private fun strokeIcon(name: String, block: ImageVector.Builder.() -> Unit): ImageVector =
        ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply(block).build()

    private fun ImageVector.Builder.strokePath(
        strokeLineWidth: Float = 1.9f,
        body: androidx.compose.ui.graphics.vector.PathBuilder.() -> Unit,
    ) {
        path(
            fill = null,
            stroke = strokeColor,
            strokeLineWidth = strokeLineWidth,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
            pathBuilder = body,
        )
    }

    /** The DotGhostBoard ghost mark with cutout eyes. */
    val Ghost: ImageVector by lazy {
        ImageVector.Builder("Ghost", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = strokeColor, pathFillType = PathFillType.EvenOdd) {
                moveTo(12f, 2.5f)
                curveTo(7.8f, 2.5f, 4.5f, 5.8f, 4.5f, 10f)
                lineTo(4.5f, 21.2f)
                lineTo(7.2f, 19.0f)
                lineTo(9.6f, 21.2f)
                lineTo(12f, 19.0f)
                lineTo(14.4f, 21.2f)
                lineTo(16.8f, 19.0f)
                lineTo(19.5f, 21.2f)
                lineTo(19.5f, 10f)
                curveTo(19.5f, 5.8f, 16.2f, 2.5f, 12f, 2.5f)
                close()
                // Left eye cutout
                moveTo(9.2f, 8.2f)
                arcTo(1.35f, 1.8f, 0f, true, false, 9.21f, 8.2f)
                close()
                // Right eye cutout
                moveTo(14.8f, 8.2f)
                arcTo(1.35f, 1.8f, 0f, true, false, 14.81f, 8.2f)
                close()
            }
        }.build()
    }

    val Clipboard: ImageVector by lazy {
        strokeIcon("Clipboard") {
            strokePath {
                moveTo(9f, 5f)
                horizontalLineTo(7f)
                arcToRelative(2f, 2f, 0f, false, false, -2f, 2f)
                verticalLineTo(19f)
                arcToRelative(2f, 2f, 0f, false, false, 2f, 2f)
                horizontalLineTo(17f)
                arcToRelative(2f, 2f, 0f, false, false, 2f, -2f)
                verticalLineTo(7f)
                arcToRelative(2f, 2f, 0f, false, false, -2f, -2f)
                horizontalLineTo(15f)
            }
            strokePath {
                moveTo(9f, 3f)
                horizontalLineTo(15f)
                verticalLineTo(7f)
                horizontalLineTo(9f)
                close()
            }
            strokePath {
                moveTo(9f, 12f)
                horizontalLineTo(15f)
                moveTo(9f, 16f)
                horizontalLineTo(13f)
            }
        }
    }

    val Vault: ImageVector by lazy {
        strokeIcon("Vault") {
            strokePath {
                moveTo(12f, 2.8f)
                lineTo(19.5f, 5.8f)
                verticalLineTo(11.5f)
                curveTo(19.5f, 16.3f, 16.3f, 19.9f, 12f, 21.4f)
                curveTo(7.7f, 19.9f, 4.5f, 16.3f, 4.5f, 11.5f)
                verticalLineTo(5.8f)
                close()
            }
            strokePath {
                moveTo(12f, 9f)
                arcToRelative(1.6f, 1.6f, 0f, true, false, 0.01f, 0f)
                close()
                moveTo(12f, 12.2f)
                verticalLineTo(15.2f)
            }
        }
    }

    val Shield: ImageVector by lazy {
        strokeIcon("Shield") {
            strokePath {
                moveTo(12f, 3f)
                lineTo(19f, 6f)
                verticalLineTo(11.5f)
                curveTo(19f, 16f, 16f, 19.4f, 12f, 21f)
                curveTo(8f, 19.4f, 5f, 16f, 5f, 11.5f)
                verticalLineTo(6f)
                close()
            }
        }
    }

    val Key: ImageVector by lazy {
        strokeIcon("Key") {
            strokePath {
                moveTo(8.5f, 15.5f)
                arcToRelative(4.2f, 4.2f, 0f, true, false, -0.01f, 0f)
                close()
                moveTo(11.6f, 12.4f)
                lineTo(20f, 4f)
                moveTo(17f, 7f)
                lineTo(19.2f, 9.2f)
                moveTo(14.5f, 9.5f)
                lineTo(16.5f, 11.5f)
            }
        }
    }

    val Token: ImageVector by lazy {
        strokeIcon("Token") {
            strokePath {
                moveTo(12f, 3f)
                lineTo(19.8f, 7.5f)
                verticalLineTo(16.5f)
                lineTo(12f, 21f)
                lineTo(4.2f, 16.5f)
                verticalLineTo(7.5f)
                close()
            }
            strokePath {
                moveTo(12f, 8.5f)
                lineTo(15.2f, 10.3f)
                verticalLineTo(13.7f)
                lineTo(12f, 15.5f)
                lineTo(8.8f, 13.7f)
                verticalLineTo(10.3f)
                close()
            }
        }
    }

    val PrivateKey: ImageVector by lazy {
        strokeIcon("PrivateKey") {
            strokePath {
                moveTo(5f, 11f)
                horizontalLineTo(19f)
                verticalLineTo(20f)
                horizontalLineTo(5f)
                close()
                moveTo(8f, 11f)
                verticalLineTo(7.5f)
                arcToRelative(4f, 4f, 0f, false, true, 8f, 0f)
                verticalLineTo(11f)
            }
            strokePath {
                moveTo(12f, 14.5f)
                verticalLineTo(16.8f)
            }
        }
    }

    val Note: ImageVector by lazy {
        strokeIcon("Note") {
            strokePath {
                moveTo(6f, 3.5f)
                horizontalLineTo(14.5f)
                lineTo(18.5f, 7.5f)
                verticalLineTo(20.5f)
                horizontalLineTo(6f)
                close()
                moveTo(14f, 3.5f)
                verticalLineTo(8f)
                horizontalLineTo(18.5f)
                moveTo(9f, 12f)
                horizontalLineTo(15f)
                moveTo(9f, 15.5f)
                horizontalLineTo(13.5f)
            }
        }
    }

    val Pin: ImageVector by lazy {
        strokeIcon("Pin") {
            strokePath {
                moveTo(9f, 4f)
                horizontalLineTo(15f)
                lineTo(14f, 9.5f)
                lineTo(17f, 12.5f)
                verticalLineTo(14f)
                horizontalLineTo(7f)
                verticalLineTo(12.5f)
                lineTo(10f, 9.5f)
                close()
                moveTo(12f, 14f)
                verticalLineTo(20.5f)
            }
        }
    }

    val PinFilled: ImageVector by lazy {
        ImageVector.Builder("PinFilled", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = strokeColor) {
                moveTo(8.5f, 3.5f)
                horizontalLineTo(15.5f)
                lineTo(14.5f, 9.5f)
                lineTo(17.5f, 12.5f)
                verticalLineTo(14.5f)
                horizontalLineTo(13f)
                verticalLineTo(20.5f)
                horizontalLineTo(11f)
                verticalLineTo(14.5f)
                horizontalLineTo(6.5f)
                verticalLineTo(12.5f)
                lineTo(9.5f, 9.5f)
                close()
            }
        }.build()
    }

    val Copy: ImageVector by lazy {
        strokeIcon("Copy") {
            strokePath {
                moveTo(9f, 9f)
                horizontalLineTo(19f)
                verticalLineTo(19f)
                horizontalLineTo(9f)
                close()
                moveTo(5f, 15f)
                horizontalLineTo(4f)
                verticalLineTo(5f)
                horizontalLineTo(14f)
                verticalLineTo(6f)
            }
        }
    }

    val Check: ImageVector by lazy {
        strokeIcon("Check") {
            strokePath(strokeLineWidth = 2.2f) {
                moveTo(5f, 12.5f)
                lineTo(9.5f, 17f)
                lineTo(19f, 7.5f)
            }
        }
    }

    val Close: ImageVector by lazy {
        strokeIcon("Close") {
            strokePath {
                moveTo(6.5f, 6.5f)
                lineTo(17.5f, 17.5f)
                moveTo(17.5f, 6.5f)
                lineTo(6.5f, 17.5f)
            }
        }
    }

    val Search: ImageVector by lazy {
        strokeIcon("Search") {
            strokePath {
                moveTo(10.8f, 17.6f)
                arcToRelative(6.8f, 6.8f, 0f, true, false, -0.01f, 0f)
                close()
                moveTo(16f, 16f)
                lineTo(20.2f, 20.2f)
            }
        }
    }

    val Eye: ImageVector by lazy {
        strokeIcon("Eye") {
            strokePath {
                moveTo(2.5f, 12f)
                curveTo(4.8f, 7.6f, 8.2f, 5.8f, 12f, 5.8f)
                curveTo(15.8f, 5.8f, 19.2f, 7.6f, 21.5f, 12f)
                curveTo(19.2f, 16.4f, 15.8f, 18.2f, 12f, 18.2f)
                curveTo(8.2f, 18.2f, 4.8f, 16.4f, 2.5f, 12f)
                close()
            }
            strokePath {
                moveTo(12f, 14.6f)
                arcToRelative(2.6f, 2.6f, 0f, true, false, -0.01f, 0f)
                close()
            }
        }
    }

    val EyeOff: ImageVector by lazy {
        strokeIcon("EyeOff") {
            strokePath {
                moveTo(3f, 3f)
                lineTo(21f, 21f)
                moveTo(10.4f, 6f)
                curveTo(11f, 5.85f, 11.5f, 5.8f, 12f, 5.8f)
                curveTo(15.8f, 5.8f, 19.2f, 7.6f, 21.5f, 12f)
                curveTo(20.6f, 13.7f, 19.4f, 15.1f, 18f, 16.1f)
                moveTo(6.3f, 8.2f)
                curveTo(4.8f, 9.2f, 3.5f, 10.5f, 2.5f, 12f)
                curveTo(4.8f, 16.4f, 8.2f, 18.2f, 12f, 18.2f)
                curveTo(13.1f, 18.2f, 14.1f, 18f, 15.1f, 17.6f)
            }
        }
    }

    val Trash: ImageVector by lazy {
        strokeIcon("Trash") {
            strokePath {
                moveTo(4.5f, 7f)
                horizontalLineTo(19.5f)
                moveTo(9f, 7f)
                verticalLineTo(4.5f)
                horizontalLineTo(15f)
                verticalLineTo(7f)
                moveTo(6.5f, 7f)
                lineTo(7.4f, 19.5f)
                horizontalLineTo(16.6f)
                lineTo(17.5f, 7f)
                moveTo(10f, 11f)
                verticalLineTo(16f)
                moveTo(14f, 11f)
                verticalLineTo(16f)
            }
        }
    }

    val Edit: ImageVector by lazy {
        strokeIcon("Edit") {
            strokePath {
                moveTo(14.5f, 5.5f)
                lineTo(18.5f, 9.5f)
                lineTo(8.5f, 19.5f)
                horizontalLineTo(4.5f)
                verticalLineTo(15.5f)
                close()
                moveTo(12.5f, 7.5f)
                lineTo(16.5f, 11.5f)
            }
        }
    }

    val Warning: ImageVector by lazy {
        strokeIcon("Warning") {
            strokePath {
                moveTo(12f, 3.5f)
                lineTo(21f, 19.5f)
                horizontalLineTo(3f)
                close()
                moveTo(12f, 9.5f)
                verticalLineTo(13.8f)
                moveTo(12f, 16.8f)
                verticalLineTo(17f)
            }
        }
    }

    val Sparkles: ImageVector by lazy {
        strokeIcon("Sparkles") {
            strokePath {
                moveTo(12f, 3f)
                lineTo(14f, 9f)
                lineTo(20f, 11f)
                lineTo(14f, 13f)
                lineTo(12f, 19f)
                lineTo(10f, 13f)
                lineTo(4f, 11f)
                lineTo(10f, 9f)
                close()
            }
        }
    }

    val Keyboard: ImageVector by lazy {
        strokeIcon("Keyboard") {
            strokePath {
                moveTo(3f, 6.5f)
                horizontalLineTo(21f)
                verticalLineTo(17.5f)
                horizontalLineTo(3f)
                close()
                moveTo(6.5f, 10f)
                horizontalLineTo(7.5f)
                moveTo(10.5f, 10f)
                horizontalLineTo(11.5f)
                moveTo(14.5f, 10f)
                horizontalLineTo(15.5f)
                moveTo(17.5f, 10f)
                horizontalLineTo(18.5f)
                moveTo(8f, 14f)
                horizontalLineTo(16f)
            }
        }
    }

    val Backup: ImageVector by lazy {
        strokeIcon("Backup") {
            strokePath {
                moveTo(4.5f, 15.5f)
                verticalLineTo(19f)
                horizontalLineTo(19.5f)
                verticalLineTo(15.5f)
                moveTo(12f, 4.5f)
                verticalLineTo(14.5f)
                moveTo(8f, 8.5f)
                lineTo(12f, 4.5f)
                lineTo(16f, 8.5f)
            }
        }
    }

    val Fingerprint: ImageVector by lazy {
        strokeIcon("Fingerprint") {
            strokePath {
                moveTo(12f, 11f)
                verticalLineTo(15f)
                moveTo(8.5f, 11f)
                arcToRelative(3.5f, 3.5f, 0f, false, true, 7f, 0f)
                verticalLineTo(14f)
                curveTo(15.5f, 16.5f, 14.2f, 18.5f, 12f, 19.5f)
                moveTo(5.5f, 12f)
                arcToRelative(6.5f, 6.5f, 0f, false, true, 13f, 0f)
                verticalLineTo(13.5f)
                moveTo(7.5f, 16.5f)
                curveTo(8.3f, 18f, 9.5f, 19.2f, 11f, 20f)
            }
        }
    }

    val QrCode: ImageVector by lazy {
        strokeIcon("QrCode") {
            strokePath {
                moveTo(4f, 4f)
                horizontalLineTo(10f)
                verticalLineTo(10f)
                horizontalLineTo(4f)
                close()
                moveTo(14f, 4f)
                horizontalLineTo(20f)
                verticalLineTo(10f)
                horizontalLineTo(14f)
                close()
                moveTo(4f, 14f)
                horizontalLineTo(10f)
                verticalLineTo(20f)
                horizontalLineTo(4f)
                close()
                moveTo(14f, 14f)
                horizontalLineTo(17f)
                verticalLineTo(17f)
                moveTo(20f, 14f)
                verticalLineTo(20f)
                horizontalLineTo(14f)
            }
        }
    }

    val Calendar: ImageVector by lazy {
        strokeIcon("Calendar") {
            strokePath {
                moveTo(4f, 6f)
                horizontalLineTo(20f)
                verticalLineTo(20f)
                horizontalLineTo(4f)
                close()
                moveTo(4f, 10.5f)
                horizontalLineTo(20f)
                moveTo(8f, 3.5f)
                verticalLineTo(7f)
                moveTo(16f, 3.5f)
                verticalLineTo(7f)
            }
        }
    }

    val Bell: ImageVector by lazy {
        strokeIcon("Bell") {
            strokePath {
                moveTo(6.5f, 15.5f)
                verticalLineTo(10.5f)
                arcToRelative(5.5f, 5.5f, 0f, false, true, 11f, 0f)
                verticalLineTo(15.5f)
                lineTo(19.5f, 17.5f)
                horizontalLineTo(4.5f)
                close()
                moveTo(10f, 19.8f)
                arcToRelative(2.2f, 2.2f, 0f, false, false, 4f, 0f)
            }
        }
    }

    val Info: ImageVector by lazy {
        strokeIcon("Info") {
            strokePath {
                moveTo(12f, 20.5f)
                arcToRelative(8.5f, 8.5f, 0f, true, false, -0.01f, 0f)
                close()
                moveTo(12f, 11f)
                verticalLineTo(16f)
                moveTo(12f, 8f)
                verticalLineTo(8.2f)
            }
        }
    }

    val Settings: ImageVector by lazy {
        strokeIcon("Settings") {
            strokePath {
                moveTo(12f, 15f)
                arcToRelative(3f, 3f, 0f, true, false, -0.01f, 0f)
                close()
            }
            strokePath {
                moveTo(19.4f, 15f)
                arcToRelative(1.65f, 1.65f, 0f, false, false, 0.33f, 1.82f)
                lineToRelative(0.06f, 0.06f)
                arcToRelative(2f, 2f, 0f, false, true, -2.83f, 2.83f)
                lineToRelative(-0.06f, -0.06f)
                arcToRelative(1.65f, 1.65f, 0f, false, false, -1.82f, -0.33f)
                arcToRelative(1.65f, 1.65f, 0f, false, false, -1f, 1.51f)
                verticalLineTo(21f)
                arcToRelative(2f, 2f, 0f, false, true, -4f, 0f)
                verticalLineToRelative(-0.09f)
                arcToRelative(1.65f, 1.65f, 0f, false, false, -1f, -1.51f)
                arcToRelative(1.65f, 1.65f, 0f, false, false, -1.82f, 0.33f)
                lineToRelative(-0.06f, 0.06f)
                arcToRelative(2f, 2f, 0f, false, true, -2.83f, -2.83f)
                lineToRelative(0.06f, -0.06f)
                arcToRelative(1.65f, 1.65f, 0f, false, false, 0.33f, -1.82f)
                arcToRelative(1.65f, 1.65f, 0f, false, false, -1.51f, -1f)
                horizontalLineTo(3f)
                arcToRelative(2f, 2f, 0f, false, true, 0f, -4f)
                horizontalLineToRelative(0.09f)
                arcToRelative(1.65f, 1.65f, 0f, false, false, 1.51f, -1f)
                arcToRelative(1.65f, 1.65f, 0f, false, false, -0.33f, -1.82f)
                lineToRelative(-0.06f, -0.06f)
                arcToRelative(2f, 2f, 0f, false, true, 2.83f, -2.83f)
                lineToRelative(0.06f, 0.06f)
                arcToRelative(1.65f, 1.65f, 0f, false, false, 1.82f, 0.33f)
                horizontalLineToRelative(0.08f)
                arcToRelative(1.65f, 1.65f, 0f, false, false, 1f, -1.51f)
                verticalLineTo(3f)
                arcToRelative(2f, 2f, 0f, false, true, 4f, 0f)
                verticalLineToRelative(0.09f)
                arcToRelative(1.65f, 1.65f, 0f, false, false, 1f, 1.51f)
                arcToRelative(1.65f, 1.65f, 0f, false, false, 1.82f, -0.33f)
                lineToRelative(0.06f, -0.06f)
                arcToRelative(2f, 2f, 0f, false, true, 2.83f, 2.83f)
                lineToRelative(-0.06f, 0.06f)
                arcToRelative(1.65f, 1.65f, 0f, false, false, -0.33f, 1.82f)
                verticalLineToRelative(0.08f)
                arcToRelative(1.65f, 1.65f, 0f, false, false, 1.51f, 1f)
                horizontalLineTo(21f)
                arcToRelative(2f, 2f, 0f, false, true, 0f, 4f)
                horizontalLineToRelative(-0.09f)
                arcToRelative(1.65f, 1.65f, 0f, false, false, -1.51f, 1f)
                close()
            }
        }
    }

    val ArrowBack: ImageVector by lazy {
        ImageVector.Builder(
            name = "ArrowBack",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
            autoMirror = true,
        ).apply {
            strokePath {
                moveTo(19f, 12f)
                horizontalLineTo(5.5f)
                moveTo(11.5f, 6f)
                lineTo(5.5f, 12f)
                lineTo(11.5f, 18f)
            }
        }.build()
    }

    val ChevronEnd: ImageVector by lazy {
        ImageVector.Builder(
            name = "ChevronEnd",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
            autoMirror = true,
        ).apply {
            strokePath {
                moveTo(9.5f, 6.5f)
                lineTo(15f, 12f)
                lineTo(9.5f, 17.5f)
            }
        }.build()
    }
}
