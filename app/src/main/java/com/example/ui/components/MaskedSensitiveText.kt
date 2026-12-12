package com.example.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import com.example.ui.theme.OpsCyan
import com.example.ui.theme.OpsSteel
import com.example.ui.theme.OpsTabularFontFamily

object SensitiveMasking {
    fun maskValue(raw: String): String {
        val clean = raw.trim()
        if (clean.isEmpty() || clean == "-") return clean
        if (clean.length <= 4) return "•".repeat(clean.length)
        val suffix = clean.takeLast(4)
        return "${"•".repeat((clean.length - 4).coerceAtMost(8))}$suffix"
    }

    fun containsSensitiveDigits(raw: String): Boolean =
        Regex("""\d{4,}""").containsMatchIn(raw)
}

/**
 * Displays operational identity/contact details unmasked by default once the authorized operator
 * unlocks the app, with an optional tap toggle to temporarily mask when sharing a screen.
 */
@Composable
fun MaskedSensitiveText(
    labelPrefix: String,
    rawValue: String,
    onReveal: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = OpsSteel,
    style: TextStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = OpsTabularFontFamily),
    defaultRevealed: Boolean = true,
    testTag: String? = null
) {
    val clean = rawValue.trim()
    var revealed by remember(clean, defaultRevealed) { mutableStateOf(defaultRevealed) }

    if (clean.isEmpty() || clean == "-") {
        Text(
            text = "$labelPrefix-",
            style = style,
            color = color,
            modifier = modifier
        )
        return
    }

    val shown = if (revealed) clean else SensitiveMasking.maskValue(clean)
    val interaction = remember { MutableInteractionSource() }
    val desc = if (revealed) "Tap to temporarily hide value" else "Tap to show full value"

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .minimumInteractiveComponentSize()
            .clickable(
                interactionSource = interaction,
                indication = androidx.compose.material3.ripple()
            ) {
                val next = !revealed
                revealed = next
                if (next) {
                    onReveal()
                }
            }
            .semantics { contentDescription = "$labelPrefix$desc" }
            .let { if (!testTag.isNullOrBlank()) it.testTag(testTag) else it }
    ) {
        Text(
            text = "$labelPrefix$shown",
            style = style,
            color = if (revealed) OpsCyan else color
        )
        Icon(
            imageVector = if (revealed) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
            contentDescription = desc,
            tint = if (revealed) OpsCyan.copy(alpha = 0.78f) else color.copy(alpha = 0.85f),
            modifier = Modifier.size(14.dp)
        )
    }
}
