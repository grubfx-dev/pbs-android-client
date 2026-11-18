package at.pbs.androidclient

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import at.pbs.androidclient.engine.PbsProcessRunner

class MainActivity : ComponentActivity() {

    private val hasAllFilesAccessState = mutableStateOf(value = false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            MaterialTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    MainScreen(
                        hasAllFilesAccess = hasAllFilesAccessState.value,
                        checkPermissions = { requestStoragePermission() },
                        runVersionCheck = { PbsProcessRunner(this@MainActivity).checkVersion() },
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        updatePermissionState()
    }

    private fun updatePermissionState() {
        hasAllFilesAccessState.value = (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) || Environment.isExternalStorageManager()
    }

    private fun requestStoragePermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (!Environment.isExternalStorageManager()) {
                val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                    data = Uri.parse("package:$packageName")
                }
                startActivity(intent)
            }
        }
    }
}

@Composable
fun MainScreen(
    hasAllFilesAccess: Boolean,
    checkPermissions: () -> Unit,
    runVersionCheck: () -> String,
) {
    var versionInfo by remember { mutableStateOf("Not checked yet") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = "Proxmox Backup Client",
            style = MaterialTheme.typography.headlineMedium,
        )
        Spacer(modifier = Modifier.height(16.dp))

        if (hasAllFilesAccess) {
            Text(
                text = "✓ All Files Access Granted",
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.titleMedium,
            )
        } else {
            Button(onClick = checkPermissions) {
                Text("Grant All Files Access")
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Button(
            onClick = {
                versionInfo = runVersionCheck()
            },
        ) {
            Text("Check Native Binary Version")
        }

        Spacer(modifier = Modifier.height(16.dp))

        Text(
            text = versionInfo,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}
