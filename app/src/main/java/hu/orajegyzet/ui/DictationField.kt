package hu.orajegyzet.ui

import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.widget.EditText
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

/**
 * Az Android saját szövegmezője (1.5.4). A Compose mezőjébe a Gboard diktálása többször is beírta ugyanazt a mondatot;
 * itt a szöveget a rendszer kezeli, az app csak kiolvassa, gépelés közben nem írja vissza.
 */
@Composable
fun DictationField(value: String, onChange: (String) -> Unit, hint: String, version: Int, modifier: Modifier = Modifier) {
    val change by rememberUpdatedState(onChange)
    val ink = MaterialTheme.colorScheme.onSurface.toArgb()
    val faint = MaterialTheme.colorScheme.onSurfaceVariant.toArgb()
    Surface(modifier, shape = RoundedCornerShape(8.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline), color = MaterialTheme.colorScheme.surface) {
        AndroidView(modifier = Modifier.fillMaxWidth(), factory = { c ->
            EditText(c).apply {
                background = null
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_AUTO_CORRECT
                maxLines = 4
                // magyar nyelvet kér a billentyűzettől (1.5.6); hogy a diktálás is követi-e, a billentyűzeten múlik
                imeHintLocales = android.os.LocaleList(java.util.Locale.forLanguageTag("hu-HU"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                val p = (14 * resources.displayMetrics.density).toInt()
                setPadding(p, p, p, p)
                setText(value); tag = version
                addTextChangedListener(object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                    override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                    override fun afterTextChanged(s: Editable?) = change(s?.toString().orEmpty())
                })
            }
        }, update = { v ->
            v.hint = hint; v.setTextColor(ink); v.setHintTextColor(faint)
            // csak akkor írunk a mezőbe, ha az app változtatta meg a szöveget (küldés, saját diktálás)
            if (v.tag != version) { v.tag = version; v.setText(value); v.setSelection(v.text.length) }
        })
    }
}
