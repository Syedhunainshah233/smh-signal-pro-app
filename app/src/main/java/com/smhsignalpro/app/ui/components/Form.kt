package com.smhsignalpro.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.smhsignalpro.app.ui.theme.Smh

/** One set of sizes for every screen, so fields, toggles and buttons line up. */
object Dimens {
    val screen = 16.dp
    val gap = 8.dp
    val control = 56.dp
    val radius = 12.dp
}

/** Text field with the app's fixed height and look. Uses a placeholder (no floating label) so its height never changes. */
@Composable
fun SmhField(
    value: String,
    onChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    number: Boolean = false,
    leading: (@Composable () -> Unit)? = null,
    prefix: String? = null,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        singleLine = true,
        placeholder = { Text(placeholder, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 14.sp) },
        leadingIcon = leading,
        prefix = prefix?.let { p -> { Text(p, color = Smh.mute) } },
        modifier = modifier.height(Dimens.control),
        shape = RoundedCornerShape(Dimens.radius),
        keyboardOptions = if (number) KeyboardOptions(keyboardType = KeyboardType.Decimal) else KeyboardOptions.Default,
        textStyle = androidx.compose.ui.text.TextStyle(fontSize = 15.sp, color = Smh.ink),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = Smh.blue2, unfocusedBorderColor = Smh.line,
            focusedContainerColor = Smh.panel, unfocusedContainerColor = Smh.panel,
            focusedTextColor = Smh.ink, unfocusedTextColor = Smh.ink,
        ),
    )
}

/** Small caption above a field. */
@Composable
fun FieldLabel(text: String, modifier: Modifier = Modifier) {
    Text(text, color = Smh.mute, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = modifier.padding(bottom = 4.dp))
}

/** Equal-width segmented choice that fills its width; same height as fields. */
@Composable
fun <T> Segmented(
    options: List<T>,
    selected: T,
    label: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    tagPrefix: String = "seg",
    height: androidx.compose.ui.unit.Dp = Dimens.control,
) {
    Row(
        modifier
            .height(height)
            .background(Smh.panel, RoundedCornerShape(Dimens.radius))
            .border(1.dp, Smh.line, RoundedCornerShape(Dimens.radius))
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        for (o in options) {
            val on = o == selected
            val bg by animateColorAsState(if (on) Smh.blue else Color.Transparent, tween(180), label = "seg")
            Box(
                Modifier.weight(1f).fillMaxHeight().background(bg, RoundedCornerShape(Dimens.radius - 4.dp)).clickable { onSelect(o) }.testTag("${tagPrefix}_$o"),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label(o), color = if (on) Color.White else Smh.mute, fontSize = 13.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 2.dp),
                )
            }
        }
    }
}

/** Filled action button with the shared height. */
@Composable
fun SmhButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, color: Color = Smh.blue, content: Color = Color.White, enabled: Boolean = true, icon: (@Composable RowScope.() -> Unit)? = null) {
    Button(
        onClick = onClick, enabled = enabled, modifier = modifier.height(Dimens.control),
        shape = RoundedCornerShape(Dimens.radius),
        colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = content, disabledContainerColor = Smh.panel2, disabledContentColor = Smh.dim),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp),
    ) {
        icon?.invoke(this)
        Text(text, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Outlined button with the shared height. */
@Composable
fun SmhOutlineButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, color: Color = Smh.blue2, enabled: Boolean = true) {
    OutlinedButton(
        onClick = onClick, enabled = enabled, modifier = modifier.height(Dimens.control), shape = RoundedCornerShape(Dimens.radius),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, Smh.line),
    ) {
        Text(text, color = color, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Screen title row with consistent padding. */
@Composable
fun ScreenTitle(text: String, modifier: Modifier = Modifier, actions: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().height(52.dp).padding(start = Dimens.screen, end = 4.dp).then(modifier), verticalAlignment = Alignment.CenterVertically) {
        Text(text, color = Smh.ink, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        actions()
    }
}
