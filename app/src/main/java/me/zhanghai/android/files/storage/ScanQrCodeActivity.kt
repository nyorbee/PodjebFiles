/*
 * Copyright (c) 2026 nyorbee
 *
 * Part of Podjebfiles, a fork of Material Files. Licensed under GPL-3.0, see LICENSE.
 */

package me.zhanghai.android.files.storage

import android.os.Bundle
import com.journeyapps.barcodescanner.CaptureManager
import com.journeyapps.barcodescanner.DecoratedBarcodeView
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.AppActivity

/**
 * Replaces CaptureActivity of the scanner library, because all activities in this app must extend
 * [AppActivity], see CustomThemeHelper and NightModeHelper.
 */
class ScanQrCodeActivity : AppActivity() {
    private lateinit var captureManager: CaptureManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContentView(R.layout.scan_qr_code_activity)
        val barcodeView = findViewById<DecoratedBarcodeView>(R.id.barcodeView)
        captureManager = CaptureManager(this, barcodeView)
        captureManager.initializeFromIntent(intent, savedInstanceState)
        // We show our own message, see EditWebDavServerFragment.
        captureManager.setShowMissingCameraPermissionDialog(false)
        captureManager.decode()
    }

    override fun onResume() {
        super.onResume()

        captureManager.onResume()
    }

    override fun onPause() {
        super.onPause()

        captureManager.onPause()
    }

    override fun onDestroy() {
        super.onDestroy()

        captureManager.onDestroy()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)

        captureManager.onSaveInstanceState(outState)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)

        captureManager.onRequestPermissionsResult(requestCode, permissions, grantResults)
    }
}
