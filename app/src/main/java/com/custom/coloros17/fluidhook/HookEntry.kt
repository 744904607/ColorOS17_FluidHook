package com.custom.coloros17.fluidhook

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.telephony.CellIdentityLte
import android.telephony.CellIdentityNr
import android.telephony.CellInfo
import android.telephony.CellInfoLte
import android.telephony.CellInfoNr
import android.telephony.ServiceState
import android.telephony.TelephonyManager
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.highcapable.yukihookapi.annotation.xposed.InjectYukiHookWithXposed
import com.highcapable.yukihookapi.hook.factory.configs
import com.highcapable.yukihookapi.hook.factory.encase
import com.highcapable.yukihookapi.hook.log.YLog
import com.highcapable.yukihookapi.hook.param.PackageParam
import com.highcapable.yukihookapi.hook.type.java.IntType
import com.highcapable.yukihookapi.hook.xposed.proxy.IYukiHookXposedInit
import org.lsposed.hiddenapibypass.HiddenApiBypass
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

private data class BandInfo(
    val bandName: String,
    val centerMhz: Int
)

private data class CarrierDetail(
    val bandName: String,
    val centerMhz: Int,
    val bandwidthMhz: Int?
)

@InjectYukiHookWithXposed
class HookEntry : IYukiHookXposedInit {

    override fun onInit() = configs {
        debugTag = "COS17_FluidHook"
        isDebug = true
    }

    override fun onHook() = encase {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            HiddenApiBypass.addHiddenApiExemptions("")
        }

        loadApp(name = "com.android.systemui") {
            YLog.info("成功注入 ColorOS 17 SystemUI")
            hookStatusBarClock()
            hookFluidCloudCapsule()
        }
    }

    private fun PackageParam.hookStatusBarClock() {
        val clockClasses = listOf(
            "com.oplus.systemui.statusbar.policy.OplusClock",
            "com.android.systemui.statusbar.policy.Clock"
        )

        for (className in clockClasses) {
            className.toClassOrNull()?.hook {
                injectMember {
                    method {
                        name = "updateClock"
                        emptyParam()
                    }.hook {
                        after {
                            val textView = instance as? TextView ?: return@after
                            val timeStr = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
                            val compactNet = getStatusBarCompactNetwork(textView.context)
                            textView.text = "$timeStr · $compactNet"
                        }
                    }
                }
                YLog.info("已挂载状态栏时钟 Hook: $className")
            }
        }
    }

    private fun PackageParam.hookFluidCloudCapsule() {
        val fluidClasses = listOf(
            "com.oplus.systemui.statusbar.seeding.OplusSeedingCardView",
            "com.oplus.systemui.livealert.view.LiveAlertCapsuleView",
            "com.oplus.systemui.statusbar.phone.livealert.OplusLiveAlertView"
        )

        for (className in fluidClasses) {
            className.toClassOrNull()?.hook {
                injectMember {
                    method {
                        name = "onFinishInflate"
                        emptyParam()
                    }.hook {
                        after {
                            val capsuleView = instance as? View ?: return@after
                            applyCustomCapsuleStyle(capsuleView)
                            appendDetailedCarriersToCapsule(capsuleView)
                        }
                    }

                    method {
                        name = "setVisibility"
                        param(IntType)
                    }.hook {
                        after {
                            val capsuleView = instance as? View ?: return@after
                            if (capsuleView.visibility == View.VISIBLE) {
                                applyCustomCapsuleStyle(capsuleView)
                                appendDetailedCarriersToCapsule(capsuleView)
                            }
                        }
                    }
                }
                YLog.info("已挂载流体云 Hook: $className")
            }
        }
    }

    private fun applyCustomCapsuleStyle(view: View) {
        val customBg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 999f
            setColor(Color.parseColor("#E6141416"))
            setStroke(3, Color.parseColor("#FF00E5FF"))
        }
        view.background = customBg
        view.setPadding(28, view.paddingTop, 28, view.paddingBottom)
    }

    private fun appendDetailedCarriersToCapsule(root: View) {
        val targetTextView = findFirstTextView(root) ?: return
        val currentText = targetTextView.text?.toString().orEmpty()
        if (currentText.isBlank()) return

        val detailSummary = getFluidDetailedNetwork(root.context)
        val suffixTag = " · $detailSummary"

        val cleanedText = currentText.replace(
            Regex("""\s·\s(NR SA|5G NSA|4G LTE|NR|LTE/NR|NR/LTE|UNKNOWN).*$"""),
            ""
        )
        val nextText = "$cleanedText$suffixTag"
        if (targetTextView.text.toString() != nextText) {
            targetTextView.text = nextText
        }
    }

    private fun findFirstTextView(view: View): TextView? {
        if (view is TextView && view.visibility == View.VISIBLE) {
            return view
        }
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                val found = findFirstTextView(view.getChildAt(i))
                if (found != null) return found
            }
        }
        return null
    }

    private fun getStatusBarCompactNetwork(context: Context): String {
        val mode = getCurrentNetworkMode(context)
        val totalBwMhz = getTotalBandwidthMhz(context)
        return if (totalBwMhz != null && totalBwMhz > 0) {
            "$mode ${totalBwMhz}M"
        } else {
            mode
        }
    }

    private fun getFluidDetailedNetwork(context: Context): String {
        val mode = getCurrentNetworkMode(context)
        val carriers = getCarrierDetails(context)
        if (carriers.isEmpty()) return mode

        val parts = carriers.map { item ->
            val base = "${item.bandName} ${item.centerMhz}MHz"
            if (item.bandwidthMhz != null && item.bandwidthMhz > 0) {
                "$base(${item.bandwidthMhz}M)"
            } else {
                base
            }
        }
        return "$mode · ${parts.joinToString(" + ")}"
    }

    private fun getTotalBandwidthMhz(context: Context): Int? {
        val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
            ?: return null

        val ssBandwidths = try {
            tm.serviceState?.cellBandwidths
                ?.filter { it > 0 }
                ?.map { (it / 1000.0).roundToInt() }
                .orEmpty()
        } catch (_: Throwable) {
            emptyList()
        }

        if (ssBandwidths.isNotEmpty()) {
            return ssBandwidths.sum()
        }

        val cellSum = getCarrierDetails(context)
            .mapNotNull { it.bandwidthMhz }
            .filter { it > 0 }
            .sum()

        return if (cellSum > 0) cellSum else null
    }

    private fun getCurrentNetworkMode(context: Context): String {
        val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
            ?: return "UNKNOWN"

        return try {
            val serviceState: ServiceState? = tm.serviceState
            val stateString = serviceState?.toString() ?: ""

            val isNrConnected = stateString.contains("nrState=CONNECTED", ignoreCase = true) ||
                stateString.contains("NR_CONNECTED", ignoreCase = true)

            val dataType = tm.dataNetworkType
            when {
                dataType == TelephonyManager.NETWORK_TYPE_NR && !isNrConnected -> "NR SA"
                dataType == TelephonyManager.NETWORK_TYPE_NR && isNrConnected -> "NR"
                isNrConnected -> "5G NSA"
                dataType == TelephonyManager.NETWORK_TYPE_LTE -> "4G LTE"
                else -> "LTE/NR"
            }
        } catch (_: SecurityException) {
            "NR/LTE"
        }
    }

    private fun getCarrierDetails(context: Context): List<CarrierDetail> {
        val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
            ?: return emptyList()

        val ssBandwidthsMhz: List<Int> = try {
            tm.serviceState?.cellBandwidths
                ?.filter { it > 0 }
                ?.map { (it / 1000.0).roundToInt() }
                .orEmpty()
        } catch (_: Throwable) {
            emptyList()
        }

        val cells: List<CellInfo> = try {
            tm.allCellInfo.orEmpty()
        } catch (_: SecurityException) {
            emptyList()
        }

        val list = mutableListOf<CarrierDetail>()
        for (cell in cells) {
            if (!cell.isRegistered) continue

            when {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && cell is CellInfoNr -> {
                    val nrId = cell.cellIdentity as? CellIdentityNr ?: continue
                    val nrarfcn = nrId.nrarfcn
                    if (nrarfcn != CellInfo.UNAVAILABLE) {
                        val info = nrarfcnToBandInfo(nrarfcn)
                        if (info != null) {
                            list.add(
                                CarrierDetail(
                                    bandName = info.bandName,
                                    centerMhz = info.centerMhz,
                                    bandwidthMhz = null
                                )
                            )
                        }
                    }
                }
                cell is CellInfoLte -> {
                    val lteId: CellIdentityLte = cell.cellIdentity
                    val earfcn = lteId.earfcn
                    if (earfcn != CellInfo.UNAVAILABLE) {
                        val info = earfcnToBandInfo(earfcn)
                        if (info != null) {
                            val bw = if (lteId.bandwidth != CellInfo.UNAVAILABLE && lteId.bandwidth > 0) {
                                (lteId.bandwidth / 1000.0).roundToInt()
                            } else {
                                null
                            }
                            list.add(
                                CarrierDetail(
                                    bandName = info.bandName,
                                    centerMhz = info.centerMhz,
                                    bandwidthMhz = bw
                                )
                            )
                        }
                    }
                }
            }
        }

        return list.distinctBy { "${it.bandName}_${it.centerMhz}" }.take(4).mapIndexed { index, item ->
            val bw = ssBandwidthsMhz.getOrNull(index) ?: item.bandwidthMhz
            item.copy(bandwidthMhz = bw)
        }
    }

    private fun earfcnToBandInfo(earfcn: Int): BandInfo? {
        return when (earfcn) {
            in 0..599 -> BandInfo("B1", (2110.0 + 0.1 * (earfcn - 0)).roundToInt())
            in 600..1199 -> BandInfo("B2", (1930.0 + 0.1 * (earfcn - 600)).roundToInt())
            in 1200..1949 -> BandInfo("B3", (1805.0 + 0.1 * (earfcn - 1200)).roundToInt())
            in 1950..2399 -> BandInfo("B4", (2110.0 + 0.1 * (earfcn - 1950)).roundToInt())
            in 2400..2649 -> BandInfo("B5", (869.0 + 0.1 * (earfcn - 2400)).roundToInt())
            in 2750..3449 -> BandInfo("B7", (2620.0 + 0.1 * (earfcn - 2750)).roundToInt())
            in 3450..3799 -> BandInfo("B8", (925.0 + 0.1 * (earfcn - 3450)).roundToInt())
            in 3800..4158 -> BandInfo("B32", (1452.0 + 0.1 * (earfcn - 3800)).roundToInt())
            in 6150..6449 -> BandInfo("B20", (791.0 + 0.1 * (earfcn - 6150)).roundToInt())
            in 9210..9659 -> BandInfo("B28", (758.0 + 0.1 * (earfcn - 9210)).roundToInt())
            in 37750..38249 -> BandInfo("B38", (2570.0 + 0.1 * (earfcn - 37750)).roundToInt())
            in 38250..38649 -> BandInfo("B39", (1880.0 + 0.1 * (earfcn - 38250)).roundToInt())
            in 38650..39649 -> BandInfo("B40", (2300.0 + 0.1 * (earfcn - 38650)).roundToInt())
            in 39650..41589 -> BandInfo("B41", (2496.0 + 0.1 * (earfcn - 39650)).roundToInt())
            in 66436..67335 -> BandInfo("B66", (2110.0 + 0.1 * (earfcn - 66436)).roundToInt())
            else -> null
        }
    }

    private fun nrarfcnToBandInfo(nrarfcn: Int): BandInfo? {
        return when (nrarfcn) {
            in 422000..434000 -> BandInfo("n1", ((2110000.0 + 15.0 * (nrarfcn - 422000)) / 1000.0).roundToInt())
            in 361000..376000 -> BandInfo("n3", ((1805000.0 + 15.0 * (nrarfcn - 361000)) / 1000.0).roundToInt())
            in 173800..178800 -> BandInfo("n5", ((869000.0 + 5.0 * (nrarfcn - 173800)) / 1000.0).roundToInt())
            in 524000..538000 -> BandInfo("n7", ((2620000.0 + 15.0 * (nrarfcn - 524000)) / 1000.0).roundToInt())
            in 185000..192000 -> BandInfo("n8", ((925000.0 + 5.0 * (nrarfcn - 185000)) / 1000.0).roundToInt())
            in 158200..164200 -> BandInfo("n20", ((791000.0 + 5.0 * (nrarfcn - 158200)) / 1000.0).roundToInt())
            in 151600..160600 -> BandInfo("n28", ((758000.0 + 5.0 * (nrarfcn - 151600)) / 1000.0).roundToInt())
            in 514000..524000 -> BandInfo("n38", ((2570000.0 + 15.0 * (nrarfcn - 514000)) / 1000.0).roundToInt())
            in 499200..537999 -> BandInfo("n41", ((2496000.0 + 15.0 * (nrarfcn - 499200)) / 1000.0).roundToInt())
            in 422000..440000 -> BandInfo("n66", ((2110000.0 + 15.0 * (nrarfcn - 422000)) / 1000.0).roundToInt())
            in 620000..653333 -> BandInfo("n78", ((3300000.0 + 15.0 * (nrarfcn - 620000)) / 1000.0).roundToInt())
            in 620000..680000 -> BandInfo("n77", ((3300000.0 + 15.0 * (nrarfcn - 620000)) / 1000.0).roundToInt())
            in 693334..733333 -> BandInfo("n79", ((4400000.0 + 15.0 * (nrarfcn - 693334)) / 1000.0).roundToInt())
            else -> null
        }
    }
}
