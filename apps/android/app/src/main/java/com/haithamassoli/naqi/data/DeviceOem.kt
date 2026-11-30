package com.haithamassoli.naqi.data

// Adapted from PennyWise (github.com/sarim2000/pennywiseai-tracker), used with its author's permission.

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.annotation.StringRes
import com.haithamassoli.naqi.R
import java.util.Locale

/**
 * Manufacturer battery managers that sit on top of Android's own restrictions. A filter job runs for
 * hours, and these managers close a background app on their own schedule even after the user granted
 * the battery-optimization exemption ([Battery]), so the job stops partway through.
 *
 * Only Samsung documents its link; the rest are community-sourced, change between OS versions, and
 * cannot be probed without declaring `<queries>`. So the how-to always stays on screen and [open]
 * falls through to App info, where current MIUI, ColorOS and OxygenOS keep the same toggle anyway.
 *
 * Order matters: [detect] takes the first match, and a Honor phone can report Huawei as its
 * manufacturer, so [HONOR] comes before [HUAWEI].
 */
enum class DeviceOem(
    internal val aliases: List<String>,
    @param:StringRes val titleRes: Int,
    @param:StringRes val howToRes: Int,
    internal val components: List<String> = emptyList(),
) {
    SAMSUNG(
        listOf("samsung"),
        R.string.oem_title_samsung,
        R.string.oem_howto_samsung,
    ),
    XIAOMI(
        listOf("xiaomi", "redmi", "poco"),
        R.string.oem_title_autostart,
        R.string.oem_howto_xiaomi,
        listOf("com.miui.securitycenter/com.miui.permcenter.autostart.AutoStartManagementActivity"),
    ),
    HONOR(
        listOf("honor"),
        R.string.oem_title_autostart,
        R.string.oem_howto_huawei,
        listOf(
            "com.hihonor.systemmanager/com.hihonor.systemmanager.startupmgr.ui.StartupNormalAppListActivity",
            "com.huawei.systemmanager/com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity",
            "com.huawei.systemmanager/com.huawei.systemmanager.optimize.process.ProtectActivity",
        ),
    ),
    HUAWEI(
        listOf("huawei"),
        R.string.oem_title_autostart,
        R.string.oem_howto_huawei,
        listOf(
            "com.huawei.systemmanager/com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity",
            "com.huawei.systemmanager/com.huawei.systemmanager.optimize.process.ProtectActivity",
        ),
    ),
    ONEPLUS(
        listOf("oneplus"),
        R.string.oem_title_autostart,
        R.string.oem_howto_coloros,
        listOf("com.oneplus.security/com.oneplus.security.chainlaunch.view.ChainLaunchAppListActivity"),
    ),
    OPPO(
        listOf("oppo", "realme"),
        R.string.oem_title_autostart,
        R.string.oem_howto_coloros,
        listOf(
            "com.coloros.safecenter/com.coloros.safecenter.permission.startup.StartupAppListActivity",
            "com.coloros.safecenter/com.coloros.safecenter.startupapp.StartupAppListActivity",
            "com.oppo.safe/com.oppo.safe.permission.startup.StartupAppListActivity",
        ),
    ),
    VIVO(
        listOf("vivo", "iqoo"),
        R.string.oem_title_autostart,
        R.string.oem_howto_vivo,
        listOf(
            "com.vivo.permissionmanager/com.vivo.permissionmanager.activity.BgStartUpManagerActivity",
            "com.iqoo.secure/com.iqoo.secure.ui.phoneoptimize.BgStartUpManager",
            "com.iqoo.secure/com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity",
        ),
    ),
    TRANSSION(
        listOf("tecno", "infinix", "itel"),
        R.string.oem_title_autostart,
        R.string.oem_howto_transsion,
        listOf(
            "com.transsion.phonemaster/com.cyin.himgr.autostart.AutoStartActivity",
            "com.transsion.phonemanager/com.itel.autobootmanager.activity.AutoBootMgrActivity",
        ),
    ),
    ASUS(
        listOf("asus"),
        R.string.oem_title_autostart,
        R.string.oem_howto_asus,
        listOf(
            "com.asus.mobilemanager/com.asus.mobilemanager.autostart.AutoStartActivity",
            "com.asus.mobilemanager/com.asus.mobilemanager.powersaver.PowerSaverSettings",
        ),
    ),

    /** Motorola, Lenovo, Meizu, custom ROMs: no reliable link, so App info plus a hint. */
    OTHER(
        emptyList(),
        R.string.oem_title_autostart,
        R.string.oem_howto_other,
    );

    /**
     * Samsung drops an exempted app from Never sleeping apps and from its picker (seen on One UI), so
     * there the exemption already does this step's job and the step only matters while it is off.
     */
    val coveredByBatteryExemption: Boolean get() = this == SAMSUNG

    /** Whether this device still needs its extra step, given the system exemption's current state. */
    fun needsStep(batteryUnrestricted: Boolean): Boolean = !(coveredByBatteryExemption && batteryUnrestricted)

    private fun intents(): List<Intent> = when (this) {
        // developer.samsung.com/mobile/app-management.html; 2 = Never sleeping apps.
        SAMSUNG -> listOf(
            Intent("com.samsung.android.sm.ACTION_OPEN_CHECKABLE_LISTACTIVITY")
                .setPackage("com.samsung.android.lool")
                .putExtra("activity_type", 2),
        )
        else -> components.mapNotNull { ComponentName.unflattenFromString(it) }.map { Intent().setComponent(it) }
    }

    /**
     * Opens the manufacturer's screen, or App info when none of the known ones starts. Trying is the
     * only check available: a component can be missing, not exported or permission-guarded, and
     * package visibility hides all of that from queries.
     */
    fun open(context: Context) {
        for (intent in intents()) {
            try {
                context.startActivity(intent)
                return
            } catch (_: ActivityNotFoundException) {
            } catch (_: SecurityException) {
            }
        }
        Battery.openSettings(context)
    }

    companion object {
        /** These follow stock Android, where the battery exemption is the whole story. */
        private val STOCK_LIKE = listOf("google", "sony", "nothing", "hmd", "nokia")

        /**
         * The manufacturer behind [manufacturer] and [brand] (`Build.MANUFACTURER`, `Build.BRAND`), or
         * null on a stock-like phone. An unknown name gets [OTHER]: when unsure, show the hint.
         *
         * Names match as whole words: "itel" is in OUKITEL and Bitel, which are not Transsion phones.
         */
        fun detect(manufacturer: String, brand: String): DeviceOem? {
            val words = "$manufacturer $brand".lowercase(Locale.ROOT).split(NON_WORD).toSet()
            return entries.firstOrNull { oem -> oem.aliases.any(words::contains) }
                ?: OTHER.takeUnless { STOCK_LIKE.any(words::contains) }
        }

        private val NON_WORD = Regex("[^a-z0-9]+")

        val current: DeviceOem? by lazy { detect(Build.MANUFACTURER.orEmpty(), Build.BRAND.orEmpty()) }

        /**
         * The Activity screen's card: only once the battery card is out of the way (one ask at a time),
         * and not after the user said they did it on [device]. The confirmation is keyed to the device
         * because preferences are backed up, and a restore onto a new phone has not had the step done.
         */
        fun showCard(
            oem: DeviceOem?,
            batteryUnrestricted: Boolean,
            batteryCardShowing: Boolean,
            doneOnDevice: String?,
            device: String,
        ): Boolean = oem != null &&
            oem.needsStep(batteryUnrestricted) &&
            !batteryCardShowing &&
            doneOnDevice != device
    }
}
