package dev.maagent.automation

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import dev.maagent.R
import dev.maagent.ui.design.AgentPanel

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AutomationPanel(enabled: Boolean, onReview: (String) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val arabic = LocalConfiguration.current.locales[0].language == "ar"
    val prefs = remember(context.applicationContext) {
        context.applicationContext.getSharedPreferences("workflow_templates", Context.MODE_PRIVATE)
    }
    var saved by remember { mutableStateOf(WorkflowTemplate.decode(prefs.getString("focus_template", null))) }
    var template by remember { mutableStateOf(saved ?: WorkflowTemplate.default) }
    fun update(seconds: Int = template.seconds, repeats: Int = template.repeats, wifi: Boolean = template.opensWifiLast) {
        WorkflowTemplate.create(seconds, repeats, wifi)?.let { template = it }
    }
    AgentPanel(modifier) {
        Text(stringResource(R.string.template_title), Modifier.semantics { heading() },
            style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.template_description), style = MaterialTheme.typography.bodySmall)
        Text(stringResource(R.string.template_duration), style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            WorkflowTemplate.durationOptions.forEach { seconds ->
                FilterChip(template.seconds == seconds, { update(seconds = seconds) },
                    { Text(stringResource(R.string.template_seconds, seconds)) }, enabled = enabled)
            }
        }
        Text(stringResource(R.string.template_repeat), style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            WorkflowTemplate.repeatOptions.forEach { repeats ->
                FilterChip(template.repeats == repeats, { update(repeats = repeats) },
                    { Text(stringResource(R.string.template_repetitions, repeats)) }, enabled = enabled)
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.template_wifi_last), Modifier.weight(1f))
            Switch(template.opensWifiLast, { update(wifi = it) }, enabled = enabled)
        }
        Button({ onReview(template.commands(arabic)) }, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.template_review))
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({
                prefs.edit { putString("focus_template", template.encode()) }
                saved = template
            }, enabled = enabled && template != saved) { Text(stringResource(R.string.template_save)) }
            if (saved != null) TextButton({
                prefs.edit { remove("focus_template") }
                saved = null
                template = WorkflowTemplate.default
            }, enabled = enabled) { Text(stringResource(R.string.template_forget)) }
        }
        if (template == saved) {
            Text(stringResource(R.string.template_saved), Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodySmall)
        }
    }
}
