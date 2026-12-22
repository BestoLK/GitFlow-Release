package com.example.data.update

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.example.core.common.AppResult
import com.example.core.common.GitFlowError
import java.io.File

object UpdateInstaller {

  fun canRequestPackageInstalls(context: Context): Boolean =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      context.packageManager.canRequestPackageInstalls()
    } else {
      true
    }

  fun unknownSourcesSettingsIntent(context: Context): Intent =
    Intent(
      Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
      Uri.parse("package:${context.packageName}"),
    )

  @SuppressLint("QueryPermissionsNeeded")
  fun startInstaller(context: Context, apkFile: File): AppResult<Unit> =
    try {
      val uri =
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
      val intent =
        Intent(Intent.ACTION_VIEW).apply {
          setDataAndType(uri, "application/vnd.android.package-archive")
          addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
          clipData = ClipData.newRawUri("GitFlow update", uri)
        }
      context.startActivity(intent)
      AppResult.Success(Unit)
    } catch (e: Exception) {
      AppResult.Failure(
        GitFlowError(
          title = "Unable to Open Installer",
          message = "Android's package installer could not be opened for this update.",
          recoveryHint = "Make sure this device allows package installation from GitFlow and try again.",
          technicalDetail = e.message,
        )
      )
    }
}
