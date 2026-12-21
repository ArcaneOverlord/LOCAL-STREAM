package com.arcane.localstream

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import com.arcane.localstream.ui.LocalStreamApp
import com.arcane.localstream.ui.LocalStreamViewModel
import com.arcane.localstream.ui.theme.PrecisionObsidianTheme

class MainActivity : ComponentActivity() {

    private val viewModel: LocalStreamViewModel by viewModels()

    private val pickFolderLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            viewModel.registerSafTree(
                treeUri = uri,
                alias = uri.lastPathSegment?.substringAfterLast(':') ?: "Shared Folder",
                requestWrite = true
            )
        }
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* optional user grant */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        setContent {
            PrecisionObsidianTheme {
                LocalStreamApp(
                    viewModel = viewModel,
                    onRequestAddFolder = { pickFolderLauncher.launch(null) }
                )
            }
        }
    }
}
