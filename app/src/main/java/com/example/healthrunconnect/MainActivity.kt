package com.example.healthrunconnect

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.compose.collectAsStateWithLifecycle

class MainActivity : ComponentActivity() {

    private val vm: HealthViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // ไอคอนแถบระบบสีสว่าง ให้เข้ากับธีมมืด
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        setContent {
            val state by vm.state.collectAsStateWithLifecycle()
            val detail by vm.detail.collectAsStateWithLifecycle()

            val permissionLauncher = rememberLauncherForActivityResult(
                PermissionController.createRequestPermissionResultContract()
            ) { vm.refresh() }

            AppTheme {
                MainScreen(
                    state = state,
                    detail = detail,
                    onOpenActivity = vm::openActivity,
                    onCloseActivity = vm::closeActivity,
                    onConnect = {
                        when (vm.sdkStatus()) {
                            HealthConnectClient.SDK_AVAILABLE -> permissionLauncher.launch(HealthPerms.all)
                            HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED -> {
                                openHealthConnectInStore()
                                vm.refresh()
                            }
                            else -> vm.refresh()
                        }
                    },
                    onRefresh = vm::refresh,
                    onAsk = { data, request -> shareToChatGpt(buildChatGptPrompt(data, request)) },
                    onExport = { saveHistoryToDropbox(it) }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // ผู้ใช้อาจเพิ่ม/เพิกถอนสิทธิ์ใน Health Connect แล้วกลับมาที่แอป
        vm.refresh()
    }

    private fun openHealthConnectInStore() {
        val uri = Uri.parse(
            "market://details?id=${HealthRepository.HEALTH_CONNECT_PACKAGE}&url=healthconnect%3A%2F%2Fonboarding"
        )
        try {
            startActivity(
                Intent(Intent.ACTION_VIEW).apply {
                    setPackage("com.android.vending")
                    data = uri
                    putExtra("overridePackage", "com.google.android.googlequicksearchbox")
                }
            )
        } catch (_: ActivityNotFoundException) {
            // ไม่มี Play Store บนอุปกรณ์นี้
        }
    }
}
