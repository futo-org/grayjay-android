package com.futo.platformplayer.upscaler

import android.content.Context
import android.os.Build
import android.util.DisplayMetrics
import android.view.WindowManager

internal object FsrScreenSize {
    @Suppress("DEPRECATION")
    fun read(context: Context): FsrOutputSize {
        val manager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = manager.maximumWindowMetrics.bounds
            return FsrOutputSize(bounds.width(), bounds.height())
        }
        val metrics = DisplayMetrics()
        manager.defaultDisplay.getRealMetrics(metrics)
        return FsrOutputSize(metrics.widthPixels, metrics.heightPixels)
    }
}
