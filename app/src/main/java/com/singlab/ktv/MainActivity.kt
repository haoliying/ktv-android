package com.singlab.ktv

import android.Manifest
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.singlab.ktv.ui.KtvApp
import com.singlab.ktv.ui.theme.KtvTheme
import com.singlab.ktv.util.Permissions
import com.singlab.ktv.viewmodel.MainViewModel

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    /** 录音/字幕所需权限，结果回馈给 ViewModel 以便继续被中断的操作。 */
    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        val micGranted = result[Manifest.permission.RECORD_AUDIO] == true
        viewModel.onPermissionResult(micGranted)
    }

    private val folderLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) viewModel.addLibrary(uri)
    }

    /** 让用户选择本地字幕文件（LRC/SRT/VTT），不依赖系统语音识别。 */
    private val subtitleLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) viewModel.importSubtitle(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (!Permissions.hasAll(this)) {
            permissionLauncher.launch(Permissions.required())
        }

        setContent {
            KtvTheme {
                val needPermission by viewModel.permissionRequest.collectAsState()
                LaunchedEffect(needPermission) {
                    if (needPermission) {
                        permissionLauncher.launch(Permissions.required())
                    }
                }
                KtvApp(
                    viewModel = viewModel,
                    onPickFolder = { folderLauncher.launch(null) },
                    onImportSubtitle = {
                        subtitleLauncher.launch(
                            arrayOf("*/*", "text/plain", "application/x-subrip", "text/vtt")
                        )
                    }
                )
            }
        }
    }
}
