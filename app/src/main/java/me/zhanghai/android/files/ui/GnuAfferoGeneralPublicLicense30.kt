/*
 * Copyright (c) 2026 nyorbee
 *
 * Part of Podjebfiles, a fork of Material Files. Licensed under GPL-3.0, see LICENSE.
 */

package me.zhanghai.android.files.ui

import android.content.Context
import de.psdev.licensesdialog.licenses.License
import me.zhanghai.android.files.R

/** LicensesDialog doesn't have this one. */
class GnuAfferoGeneralPublicLicense30 : License() {
    override fun getName(): String = "GNU Affero General Public License 3.0"

    override fun readSummaryTextFromResources(context: Context): String =
        getContent(context, R.raw.agpl_30_summary)

    override fun readFullTextFromResources(context: Context): String =
        getContent(context, R.raw.agpl_30_full)

    override fun getVersion(): String = "3.0"

    override fun getUrl(): String = "https://www.gnu.org/licenses/agpl-3.0.html"
}
