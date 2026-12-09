package com.kidguard.app

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import com.kidguard.app.ui.navigation.VaultAppRoot
import com.kidguard.app.ui.navigation.VaultRootViewModel
import com.kidguard.app.ui.theme.VaultGuardTheme
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : AppCompatActivity() {

    private val rootViewModel: VaultRootViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Prevent screenshots & hide sensitive content (Recovery Key, Intruder Gallery) in Recents
        window.setFlags(
            WindowManager.LayoutParams.FLAG_SECURE,
            WindowManager.LayoutParams.FLAG_SECURE
        )
        enableEdgeToEdge()

        setContent {
            VaultGuardTheme {
                VaultAppRoot(rootViewModel = rootViewModel)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        rootViewModel.onAppResumed()
    }

    override fun onStop() {
        rootViewModel.onAppStopped(isChangingConfigurations = isChangingConfigurations)
        super.onStop()
    }
}
