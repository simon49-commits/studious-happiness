package ca.nfcvault.app.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import ca.nfcvault.app.data.CategoryEntity
import ca.nfcvault.app.data.SavedTag

/**
 * The antenna coil of an NFC tag, drawn as a square spiral around its chip. The number of turns and the side the
 * coil starts on come from [seed], so each saved tag has a recognisable mark.
 */
@Composable
fun Coil(seed: Int, color: Color, modifier: Modifier = Modifier, pulsing: Boolean = false) {
    val phase = if (pulsing) {
        val transition = rememberInfiniteTransition(label = "coil")
        transition.animateFloat(0f, 1f, infiniteRepeatable(tween(1600, easing = LinearEasing), RepeatMode.Restart), label = "phase").value
    } else 0f
    val turns = 2 + Math.floorMod(seed, 3)
    val quarter = Math.floorMod(seed / 3, 4)
    Canvas(modifier) {
        val s = size.minDimension
        val chip = s * 0.18f
        val stroke = s * (0.075f - 0.01f * turns)
        val gap = (s * 0.5f - stroke - chip * 0.95f) / turns
        val c = Offset(size.width / 2, size.height / 2)
        val path = Path()
        var r = s * 0.5f - stroke
        path.moveTo(c.x - r, c.y - r)
        repeat(turns) {
            path.lineTo(c.x + r, c.y - r)
            path.lineTo(c.x + r, c.y + r)
            path.lineTo(c.x - r, c.y + r)
            path.lineTo(c.x - r, c.y - r + gap)
            r -= gap
        }
        path.lineTo(c.x, c.y - r)
        rotate(90f * quarter, c) {
            drawPath(path, color, style = Stroke(stroke, cap = StrokeCap.Round, pathEffect = PathEffect.cornerPathEffect(gap)))
        }
        drawRoundRect(color, Offset(c.x - chip / 2, c.y - chip / 2), Size(chip, chip), CornerRadius(chip * 0.2f))
        if (pulsing) {
            val spread = s * (0.5f + 0.35f * phase)
            drawRoundRect(
                color.copy(alpha = 0.55f * (1f - phase)), Offset(c.x - spread, c.y - spread), Size(spread * 2, spread * 2),
                CornerRadius(spread * 0.35f), style = Stroke(stroke)
            )
        }
    }
}

val SavedTag.coilSeed get() = (uid + createdAt).hashCode()

/** White (or dark) panel that groups related rows. */
@Composable
fun Panel(modifier: Modifier = Modifier, padding: Dp = 16.dp, content: @Composable ColumnScope.() -> Unit) = Surface(
    modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerLow
) { Column(Modifier.padding(padding), content = content) }

@Composable
fun Heading(text: String, modifier: Modifier = Modifier, action: @Composable () -> Unit = {}) = Row(
    modifier.fillMaxWidth().padding(top = 12.dp).heightIn(min = 40.dp),
    Arrangement.SpaceBetween, Alignment.CenterVertically
) {
    Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
    action()
}

enum class NoteTone { INFO, WARNING, ERROR }

@Composable
fun Note(title: String, body: String, tone: NoteTone, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    val c = MaterialTheme.colorScheme
    val (bg, fg) = when (tone) {
        NoteTone.INFO -> c.primaryContainer to c.onPrimaryContainer
        NoteTone.WARNING -> c.tertiaryContainer to c.onTertiaryContainer
        NoteTone.ERROR -> c.errorContainer to c.onErrorContainer
    }
    Surface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = bg, contentColor = fg) {
        Column(Modifier.padding(16.dp), Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            if (body.isNotEmpty()) Text(body, style = MaterialTheme.typography.bodyMedium)
            action?.invoke()
        }
    }
}

@Composable
fun TagListRow(tag: SavedTag, onClick: () -> Unit, modifier: Modifier = Modifier, trailing: @Composable () -> Unit = {}) {
    Surface(onClick, modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Row(Modifier.padding(start = 12.dp, top = 12.dp, bottom = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            CoilBadge(tag)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
                Text(tag.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(tag.summary, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(tag.kind.label, tag.category).joinToString(", "),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
            Box(Modifier.padding(horizontal = 4.dp)) { trailing() }
        }
    }
}

@Composable
fun CoilBadge(tag: SavedTag, size: Dp = 48.dp) = Box(
    Modifier.size(size).background(if (tag.compatibility.canShare) Board else MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(size * 0.22f)),
    Alignment.Center
) { Coil(tag.coilSeed, if (tag.compatibility.canShare) Copper else MaterialTheme.colorScheme.onSurfaceVariant, Modifier.size(size * 0.7f)) }

@Composable
fun LabelledValue(label: String, value: String, mono: Boolean = false) = Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
    Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(value, style = MaterialTheme.typography.bodyLarge, fontFamily = if (mono) FontFamily.Monospace else null)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PageBar(title: String, onBack: () -> Unit, actions: @Composable () -> Unit = {}) = TopAppBar(
    title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
    navigationIcon = { IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
    actions = { actions() }
)

@Composable
fun NameDialog(title: String, initial: String, confirm: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(text, { text = it.take(80) }, singleLine = true, label = { Text("Name") }, modifier = Modifier.fillMaxWidth()) },
        confirmButton = { TextButton({ onConfirm(text.trim()); onDismiss() }, enabled = text.isNotBlank()) { Text(confirm) } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun ConfirmDialog(title: String, body: String, confirm: String, onDismiss: () -> Unit, onConfirm: () -> Unit) = AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(title) },
    text = { Text(body) },
    confirmButton = { TextButton({ onDismiss(); onConfirm() }) { Text(confirm, color = MaterialTheme.colorScheme.error) } },
    dismissButton = { TextButton(onDismiss) { Text("Cancel") } }
)

/** Category choices with a field to add a new one. */
@Composable
fun CategoryPicker(categories: List<CategoryEntity>, selected: Long?, onSelect: (Long?) -> Unit, onCreate: (String) -> Unit) {
    var adding by remember { mutableStateOf(false) }
    Column {
        CategoryOption("No category", selected == null) { onSelect(null) }
        categories.forEach { c -> CategoryOption(c.name, selected == c.id) { onSelect(c.id) } }
        TextButton({ adding = true }) { Text("New category") }
    }
    if (adding) NameDialog("New category", "", "Create", { adding = false }, onCreate)
}

@Composable
private fun CategoryOption(label: String, selected: Boolean, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically
) {
    RadioButton(selected, onClick)
    Text(label, style = MaterialTheme.typography.bodyLarge)
}
