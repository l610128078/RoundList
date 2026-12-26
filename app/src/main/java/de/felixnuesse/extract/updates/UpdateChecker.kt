package de.felixnuesse.extract.updates

import android.content.Context
import android.os.Build
import androidx.preference.PreferenceManager
import ca.pkay.rcloneexplorer.R
import de.felixnuesse.extract.updates.workmanager.UpdateManager


class UpdateChecker(private var mContext: Context) {


    private val preferenceManager = PreferenceManager.getDefaultSharedPreferences(mContext)

    private var checkForUpdates = false

    private var updateManager = UpdateManager(mContext)


    init {
        if(checkForUpdates) {
            checkForUpdates = !isManagedInstallation()
        }
    }

    fun schedule() {
        if(!checkForUpdates) {
            updateManager.cancelAll()
            return
        }
        updateManager.queueRepeating()
    }

    fun isManagedInstallation(): Boolean {
        // This unofficial fork must never offer original Round Sync APK updates.
        return true
    }

}