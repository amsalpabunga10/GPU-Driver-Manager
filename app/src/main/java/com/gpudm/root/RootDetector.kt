package com.gpudm.root

import android.content.Context

enum class RootProvider(val label: String) {
    NONE("Tidak ada root"),
    KERNELSU("KernelSU / KernelSU Next"),
    APATCH("APatch"),
    MAGISK("Magisk"),
    UNKNOWN("Root aktif, penyedia tidak dikenali")
}

data class RootStatus(
    val granted: Boolean,
    val provider: RootProvider,
    val version: String,
    val detail: String
)

object RootDetector {
    fun detect(context: Context): RootStatus {
        val script = context.assets.open("scripts/detect_root.sh").bufferedReader().readText()
        val res = RootShell.exec(script, root = true, timeoutSec = 30)
        val kv = res.out.lines()
            .mapNotNull { l -> l.indexOf('=').takeIf { it > 0 }?.let { l.substring(0, it) to l.substring(it + 1) } }
            .toMap()

        if (kv["uid"] != "0") {
            return RootStatus(false, RootProvider.NONE, "", res.err.ifBlank { "su tidak tersedia atau izin ditolak" })
        }
        val suV = kv["su_v"].orEmpty()
        return when {
            kv.containsKey("ksud") ->
                RootStatus(true, RootProvider.KERNELSU, kv["ksud_v"].orEmpty(), "ksud: ${kv["ksud"]} | su: $suV")
            kv.containsKey("apd") ->
                RootStatus(true, RootProvider.APATCH, "", "apd: ${kv["apd"]} | su: $suV")
            kv.containsKey("magisk_v") ->
                RootStatus(true, RootProvider.MAGISK, kv["magisk_v"].orEmpty(), "su: $suV")
            else ->
                RootStatus(true, RootProvider.UNKNOWN, "", "su: $suV")
        }
    }
}
