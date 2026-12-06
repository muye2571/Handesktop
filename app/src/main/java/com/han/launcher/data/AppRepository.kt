package com.han.launcher.data

import android.content.Context
import android.content.Intent
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class AppEntry(
    val packageName: String,
    val label: String,
    val icon: ImageBitmap?
)

class AppRepository(private val context: Context) {

    suspend fun loadLaunchableApps(): List<AppEntry> = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)

        pm.queryIntentActivities(intent, 0)
            .mapNotNull { it.activityInfo?.packageName }
            .distinct()
            .filter { it != context.packageName }
            .mapNotNull { pkg ->
                val launchIntent = pm.getLaunchIntentForPackage(pkg) ?: return@mapNotNull null
                val info = runCatching { pm.getApplicationInfo(pkg, 0) }.getOrNull()
                    ?: return@mapNotNull null
                val label = pm.getApplicationLabel(info).toString()
                val icon = runCatching {
                    pm.getApplicationIcon(pkg).toBitmap(96, 96).asImageBitmap()
                }.getOrNull()
                AppEntry(
                    packageName = pkg,
                    label = label,
                    icon = icon
                )
            }
            .sortedWith(compareBy({ it.label }, { it.packageName }))
    }
}
