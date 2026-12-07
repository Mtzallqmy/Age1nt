package dev.maagent.phone

import android.app.Activity
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import dev.maagent.R
import dev.maagent.ui.design.AgentPanel

@Composable
internal fun PhonePanel(enabled: Boolean, onReview: (String) -> Unit) {
    val context = LocalContext.current
    var target by remember { mutableStateOf(PhoneNavigation.approved) }
    var failure by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val component = result.data?.component
            target = component?.let { PhoneNavigation.allow(context, it) }
            failure = target == null
        }
    }
    AgentPanel {
        Text(stringResource(R.string.phone_title), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.phone_description))
        OutlinedButton(enabled = enabled, onClick = {
            failure = runCatching { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }.isFailure
        }) { Text(stringResource(R.string.phone_service)) }
        OutlinedButton(enabled = enabled, onClick = {
            val launchers = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            failure = runCatching { picker.launch(Intent(Intent.ACTION_PICK_ACTIVITY).putExtra(Intent.EXTRA_INTENT, launchers)) }.isFailure
        }) { Text(stringResource(R.string.phone_choose)) }
        target?.let { selected ->
            Text(selected.component)
            Button(enabled = enabled, onClick = {
                if (NavigationObserver.available && PhoneNavigation.approved == selected) {
                    failure = false
                    onReview("launch: ${selected.component} ${selected.signer}")
                } else failure = true
            }) { Text(stringResource(R.string.phone_review)) }
            TextButton({ PhoneNavigation.revoke(); target = null }) { Text(stringResource(R.string.phone_revoke)) }
        }
        if (failure) Text(stringResource(R.string.phone_failed))
    }
}
