package com.singlab.ktv

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import com.singlab.ktv.ui.KtvApp
import com.singlab.ktv.ui.theme.KtvTheme
import com.singlab.ktv.util.Permissions
import com.singlab.ktv.viewmodel.MainViewModel

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { /* 权限结果通过后续操作提示 */ }

    private val folderLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) viewModel.addLibrary(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (!Permissions.hasAll(this)) {
            permissionLauncher.launch(Permissions.required())
        }

        setContent {
            KtvTheme {
                KtvApp(
                    viewModel = viewModel,
                    onPickFolder = { folderLauncher.launch(null) }
                )
            }
        }
    }
}
