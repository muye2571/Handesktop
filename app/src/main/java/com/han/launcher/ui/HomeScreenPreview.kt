package com.han.launcher.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.tooling.preview.Preview
import com.han.launcher.data.MockClimateDataSource
import com.han.launcher.data.MockVehicleDataSource
import com.han.launcher.data.SystemStatusRepository
import com.han.launcher.ui.theme.HanTheme

/**
 * 不接车机也能在 Android Studio 里看界面：
 * 打开本文件，右上角切到 Split / Design 即可。
 */
@Preview(
    name = "汉桌面 1920x1080",
    device = "spec:width=1920px,height=1080px,dpi=240",
    showBackground = true
)
@Composable
private fun HomeScreenPreview() {
    val context = LocalContext.current
    HanTheme {
        HomeScreen(
            vehicleSource = MockVehicleDataSource(),
            climateSource = MockClimateDataSource(),
            systemStatus = remember(context) { SystemStatusRepository(context) }
        )
    }
}
