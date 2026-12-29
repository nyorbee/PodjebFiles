/*
 * Copyright (c) 2018 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.settings

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.DocumentsContract
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import androidx.preference.Preference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.app.contentResolver
import me.zhanghai.android.files.app.packageManager
import me.zhanghai.android.files.filejob.FileJobService
import me.zhanghai.android.files.theme.custom.CustomThemeHelper
import me.zhanghai.android.files.theme.custom.ThemeColor
import me.zhanghai.android.files.theme.night.NightMode
import me.zhanghai.android.files.theme.night.NightModeHelper
import me.zhanghai.android.files.ui.PreferenceFragmentCompat
import me.zhanghai.android.files.util.launchSafe
import me.zhanghai.android.files.util.showToast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class SettingsPreferenceFragment : PreferenceFragmentCompat(),
    BackupPasswordDialogFragment.Listener {
    private val createBackupLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri -> uri?.let { BackupPasswordDialogFragment.show(it, true, this) } }
    private val openBackupLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> uri?.let { BackupPasswordDialogFragment.show(it, false, this) } }

    private lateinit var localePreference: LocalePreference

    override fun onCreatePreferencesFix(savedInstanceState: Bundle?, rootKey: String?) {
        addPreferencesFromResource(R.xml.settings)

        localePreference = preferenceScreen.findPreference(getString(R.string.pref_key_locale))!!
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            localePreference.setApplicationLocalesPre33 = { locales ->
                val activity = requireActivity() as SettingsActivity
                activity.setApplicationLocalesPre33(locales)
            }
        }

        preferenceScreen.findPreference<Preference>(getString(R.string.pref_key_vault_lock))!!
            .setOnPreferenceClickListener {
                VaultLockDialogFragment.show(this)
                true
            }
        preferenceScreen.findPreference<Preference>(getString(R.string.pref_key_trash_retention))!!
            .setOnPreferenceClickListener {
                TrashDaysDialogFragment.show(this)
                true
            }
        preferenceScreen.findPreference<Preference>(getString(R.string.pref_key_backup_export))!!
            .setOnPreferenceClickListener {
                val date = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                createBackupLauncher.launchSafe("Podjebfiles-$date.podjebfiles", this)
                true
            }
        preferenceScreen.findPreference<Preference>(getString(R.string.pref_key_backup_import))!!
            .setOnPreferenceClickListener {
                if (FileJobService.runningJobCount > 0) {
                    // Importing restarts the app.
                    showToast(R.string.settings_backup_import_error_busy, Toast.LENGTH_LONG)
                } else {
                    openBackupLauncher.launchSafe(arrayOf("*/*"), this)
                }
                true
            }
    }

    override fun onActivityCreated(savedInstanceState: Bundle?) {
        super.onActivityCreated(savedInstanceState)

        val viewLifecycleOwner = viewLifecycleOwner
        // The following may end up passing the same lambda instance to the observer because it has
        // no capture, and result in an IllegalArgumentException "Cannot add the same observer with
        // different lifecycles" if activity is finished and instantly started again. To work around
        // this, always use an instance method reference.
        // https://stackoverflow.com/a/27524543
        //Settings.THEME_COLOR.observe(viewLifecycleOwner) { CustomThemeHelper.sync() }
        //Settings.MATERIAL_DESIGN_3.observe(viewLifecycleOwner) { CustomThemeHelper.sync() }
        //Settings.NIGHT_MODE.observe(viewLifecycleOwner) { NightModeHelper.sync() }
        //Settings.BLACK_NIGHT_MODE.observe(viewLifecycleOwner) { CustomThemeHelper.sync() }
        Settings.THEME_COLOR.observe(viewLifecycleOwner, this::onThemeColorChanged)
        Settings.TRASH_DAYS.observe(viewLifecycleOwner, this::onTrashDaysChanged)
        Settings.VAULT_LOCK_MINUTES.observe(viewLifecycleOwner, this::onVaultLockMinutesChanged)
        Settings.MATERIAL_DESIGN_3.observe(viewLifecycleOwner, this::onMaterialDesign3Changed)
        Settings.NIGHT_MODE.observe(viewLifecycleOwner, this::onNightModeChanged)
        Settings.BLACK_NIGHT_MODE.observe(viewLifecycleOwner, this::onBlackNightModeChanged)
    }

    override fun onBackupPasswordEntered(uri: Uri, isExport: Boolean, password: String) {
        if (!isExport && FileJobService.runningJobCount > 0) {
            showToast(R.string.settings_backup_import_error_busy, Toast.LENGTH_LONG)
            return
        }
        // Deriving the key takes a moment.
        application.showToast(
            if (isExport) {
                R.string.settings_backup_export_running
            } else {
                R.string.settings_backup_import_running
            }
        )
        // This must be finished even when the screen is closed or rotated.
        lifecycleScope.launch(NonCancellable) {
            val exception = withContext(Dispatchers.IO) {
                try {
                    if (isExport) {
                        SettingsBackup.export(uri, password)
                    } else {
                        SettingsBackup.import(uri, password)
                    }
                    null
                } catch (e: Exception) {
                    e.printStackTrace()
                    e
                }
            }
            when {
                exception == null ->
                    if (isExport) {
                        application.showToast(
                            R.string.settings_backup_export_done, Toast.LENGTH_LONG
                        )
                    } else {
                        restartApp()
                    }
                exception is SettingsBackupFile.WrongPasswordException -> {
                    application.showToast(
                        R.string.settings_backup_import_error_password, Toast.LENGTH_LONG
                    )
                    if (isAdded && !isStateSaved) {
                        BackupPasswordDialogFragment.show(uri, false, this@SettingsPreferenceFragment)
                    }
                }
                exception is SettingsBackupFile.NotBackupException ->
                    application.showToast(
                        R.string.settings_backup_import_error_file, Toast.LENGTH_LONG
                    )
                exception is SettingsBackup.NewerVersionException ->
                    application.showToast(
                        R.string.settings_backup_import_error_version, Toast.LENGTH_LONG
                    )
                else -> {
                    if (isExport) {
                        deleteBackup(uri)
                    }
                    application.showToast(
                        application.getString(
                            if (isExport) {
                                R.string.settings_backup_export_error_format
                            } else {
                                R.string.settings_backup_import_error_format
                            }, exception.localizedMessage ?: exception.toString()
                        ), Toast.LENGTH_LONG
                    )
                }
            }
        }
    }

    override fun onBackupPasswordCancelled(uri: Uri, isExport: Boolean) {
        if (isExport) {
            // The file has already been created, but it is empty.
            lifecycleScope.launch(NonCancellable) {
                withContext(Dispatchers.IO) { deleteBackup(uri) }
            }
        }
    }

    private fun deleteBackup(uri: Uri) {
        try {
            DocumentsContract.deleteDocument(contentResolver, uri)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun restartApp() {
        val component = packageManager.getLaunchIntentForPackage(application.packageName)!!
            .component!!
        application.startActivity(Intent.makeRestartActivityTask(component))
        Runtime.getRuntime().exit(0)
    }

    private fun onTrashDaysChanged(days: Int) {
        preferenceScreen.findPreference<Preference>(getString(R.string.pref_key_trash_retention))!!
            .summary =
            if (days > 0) {
                resources.getQuantityString(R.plurals.settings_trash_summary, days, days)
            } else {
                getString(R.string.settings_trash_never)
            }
    }

    private fun onVaultLockMinutesChanged(minutes: Int) {
        preferenceScreen.findPreference<Preference>(getString(R.string.pref_key_vault_lock))!!
            .summary =
            if (minutes > 0) {
                resources.getQuantityString(R.plurals.settings_vault_lock_summary, minutes, minutes)
            } else {
                getString(R.string.settings_vault_lock_never)
            }
    }

    private fun onThemeColorChanged(themeColor: ThemeColor) {
        CustomThemeHelper.sync()
    }

    private fun onMaterialDesign3Changed(isMaterialDesign3: Boolean) {
        CustomThemeHelper.sync()
    }

    private fun onNightModeChanged(nightMode: NightMode) {
        NightModeHelper.sync()
    }

    private fun onBlackNightModeChanged(blackNightMode: Boolean) {
        CustomThemeHelper.sync()
    }

    override fun onResume() {
        super.onResume()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            // Refresh locale preference summary because we aren't notified for an external change
            // between system default and the locale that's the current system default.
            localePreference.notifyChanged()
        }
    }
}
