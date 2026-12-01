package com.githubuniversal.app.device

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.StatFs
import java.util.Locale

data class DeviceSnapshot(
    val model: String,
    val manufacturer: String,
    val androidApi: Int,
    val androidRelease: String,
    val abis: List<String>,
    val processorCount: Int,
    val totalRamGb: Double?,
    val availableRamGb: Double?,
    val totalStorageGb: Double?,
    val availableStorageGb: Double?
)

object DeviceProbe {
    fun inspect(context: Context): DeviceSnapshot {
        val memoryInfo = ActivityManager.MemoryInfo()
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        activityManager?.getMemoryInfo(memoryInfo)

        val stat = runCatching { StatFs(context.filesDir.absolutePath) }.getOrNull()
        val blockSize = stat?.blockSizeLong ?: 0L
        val totalStorage = stat?.blockCountLong?.times(blockSize)
        val availableStorage = stat?.availableBlocksLong?.times(blockSize)

        return DeviceSnapshot(
            model = Build.MODEL.orEmpty(),
            manufacturer = Build.MANUFACTURER.orEmpty(),
            androidApi = Build.VERSION.SDK_INT,
            androidRelease = Build.VERSION.RELEASE.orEmpty(),
            abis = Build.SUPPORTED_ABIS.toList(),
            processorCount = Runtime.getRuntime().availableProcessors().coerceAtLeast(1),
            totalRamGb = memoryInfo.totalMem.takeIf { it > 0L }?.toGb(),
            availableRamGb = memoryInfo.availMem.takeIf { it > 0L }?.toGb(),
            totalStorageGb = totalStorage?.takeIf { it > 0L }?.toGb(),
            availableStorageGb = availableStorage?.takeIf { it > 0L }?.toGb()
        )
    }

    private fun Long.toGb(): Double = this / (1024.0 * 1024.0 * 1024.0)

    fun formatGb(value: Double?): String =
        value?.let { String.format(Locale.getDefault(), "%.1f GB", it) } ?: "No disponible"
}
