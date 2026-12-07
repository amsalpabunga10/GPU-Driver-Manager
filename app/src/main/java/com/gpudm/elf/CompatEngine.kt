package com.gpudm.elf

enum class Level { PASS, WARN, FAIL, INFO }

data class Check(val level: Level, val title: String, val detail: String)

data class Analysis(
    val name: String,
    val info: ElfInfo?,
    val roles: List<String>,
    val checks: List<Check>,
    val verdictLevel: Level,
    val verdict: String,
    val error: String?
) {
    fun toText(): String = buildString {
        appendLine(name)
        if (error != null) {
            appendLine("[GAGAL] $error")
            return@buildString
        }
        info?.let {
            appendLine("ELF ${it.bits}-bit, machine=${it.machine}, type=${it.type}, ukuran=${it.size} B")
            appendLine("soname=${it.soname ?: "-"}")
            appendLine("versi Mali=${it.maliVersion ?: "tidak ditemukan"}  Mesa=${it.mesaVersion ?: "-"}")
            appendLine("simbol: ${it.exports.size} diekspor, ${it.importedCount} diimpor")
            appendLine("peran: ${if (roles.isEmpty()) "tidak dikenali" else roles.joinToString(", ")}")
            appendLine("NEEDED: ${it.needed.joinToString(", ").ifEmpty { "-" }}")
        }
        checks.forEach { appendLine("[${it.level}] ${it.title}: ${it.detail}") }
        appendLine(">> $verdict")
    }
}

/**
 * Pemeriksaan kompatibilitas STATIS. Lolos di sini belum berarti driver jalan di GPU;
 * gagal di sini berarti driver tidak boleh dipasang.
 */
object CompatEngine {
    val SAFE_NAME = Regex("[A-Za-z0-9._+-]+")

    fun detectRoles(e: Set<String>): List<String> {
        val r = mutableListOf<String>()
        if ("HMI" in e) r += "Vulkan HAL (HMI)"
        if ("vk_icdGetInstanceProcAddr" in e || "vk_icdNegotiateLoaderICDInterfaceVersion" in e) r += "Vulkan ICD"
        if ("vkGetInstanceProcAddr" in e) r += "Vulkan loader-style"
        if (e.any { it.startsWith("egl") } && e.any { it.startsWith("gl") }) r += "EGL/GLES"
        return r
    }

    fun evaluate(
        name: String,
        info: ElfInfo,
        kbaseVersion: String,
        supportedAbis: List<String>,
        depStatus: Map<String, Boolean>?
    ): Analysis {
        val checks = mutableListOf<Check>()
        val roles = detectRoles(info.exports)

        // 1. Format ELF vs arsitektur
        val expectedMachine = if (info.bits == 64) ElfInspector.EM_AARCH64 else ElfInspector.EM_ARM
        if (info.machine == expectedMachine && info.type == 3) {
            checks += Check(Level.PASS, "Format ELF", "${info.bits}-bit ${if (info.bits == 64) "AArch64" else "ARM"}, shared object")
        } else {
            checks += Check(Level.FAIL, "Format ELF", "machine=${info.machine} type=${info.type} tidak cocok untuk ARM ${info.bits}-bit (butuh machine=$expectedMachine, type=3)")
        }

        // 2. ABI perangkat
        val abi = if (info.bits == 64) "arm64-v8a" else "armeabi-v7a"
        if (abi in supportedAbis) {
            val dir = if (info.bits == 64) "lib64" else "lib"
            checks += Check(Level.PASS, "ABI perangkat", "$abi didukung; harus dipasang di direktori $dir")
        } else {
            checks += Check(Level.FAIL, "ABI perangkat", "$abi tidak ada di ${supportedAbis.joinToString()}")
        }

        // 3. Dependensi
        val bad = info.needed.filter { !CompatEngine.SAFE_NAME.matches(it) }
        if (bad.isNotEmpty()) {
            checks += Check(Level.FAIL, "Dependensi", "nama NEEDED tidak valid/mencurigakan: ${bad.joinToString()}")
        } else if (depStatus == null) {
            checks += Check(Level.INFO, "Dependensi", "tidak diperiksa")
        } else {
            val missing = info.needed.filter { depStatus[it] != true }
            if (missing.isEmpty()) {
                checks += Check(Level.PASS, "Dependensi", "${info.needed.size} library NEEDED ditemukan di path sistem (namespace linker tidak bisa dipastikan statis)")
            } else {
                checks += Check(Level.FAIL, "Dependensi", "tidak ditemukan: ${missing.joinToString()}")
            }
        }

        // 4. Simbol / peran
        if (!info.hasSectionHeaders) {
            checks += Check(Level.WARN, "Simbol", "section header tidak ada, simbol tidak bisa dianalisis")
        } else if (roles.isEmpty()) {
            checks += Check(Level.FAIL, "Peran driver", "tidak ada entry point EGL/GLES/Vulkan yang dikenali")
        } else {
            checks += Check(Level.PASS, "Peran driver", roles.joinToString(", "))
        }

        // 5. Versi Mali vs kernel kbase (heuristik)
        val kv = Regex("r(\\d+)p(\\d+)").find(kbaseVersion)
        val cv = info.maliVersion?.let { Regex("r(\\d+)p(\\d+)").find(it) }
        if (kv == null) {
            checks += Check(Level.WARN, "Versi vs kernel", "versi mali_kbase tidak terbaca")
        } else if (cv == null && info.mesaVersion != null) {
            checks += Check(
                Level.INFO, "Versi vs kernel",
                "driver Mesa ${info.mesaVersion} (bukan blob Arm): versi kernel ($kbaseVersion) dinegosiasikan driver saat runtime; hanya bisa dibuktikan lewat uji main"
            )
        } else if (cv == null) {
            checks += Check(Level.WARN, "Versi vs kernel", "bukan blob Arm (versi tidak ditemukan); kecocokan dengan kernel ($kbaseVersion) tidak bisa diverifikasi")
        } else {
            val (km, kp) = kv.destructured
            val (cm, cp) = cv.destructured
            checks += when {
                cm != km -> Check(Level.FAIL, "Versi vs kernel", "driver r$cm vs kernel r$km: ABI kernel kemungkinan tidak cocok")
                cp != kp -> Check(Level.WARN, "Versi vs kernel", "driver r${cm}p$cp vs kernel r${km}p$kp: satu seri, tapi tidak identik")
                info.maliVersion == kbaseVersion.substringBefore(' ') ->
                    Check(Level.PASS, "Versi vs kernel", "identik dengan kernel: ${info.maliVersion}")
                else -> Check(Level.PASS, "Versi vs kernel", "r${cm}p$cp sama dengan kernel (build ${info.maliVersion} vs ${kbaseVersion.substringBefore(' ')})")
            }
        }

        val level = when {
            checks.any { it.level == Level.FAIL } -> Level.FAIL
            checks.any { it.level == Level.WARN } -> Level.WARN
            else -> Level.PASS
        }
        val verdict = when (level) {
            Level.FAIL -> "DITOLAK: tidak boleh dipasang"
            Level.WARN -> "BERISIKO: butuh konfirmasi eksplisit, belum bisa diverifikasi statis"
            else -> "LOLOS pemeriksaan statis (belum diuji di GPU)"
        }
        return Analysis(name, info, roles, checks, level, verdict, null)
    }

    fun failed(name: String, error: String) =
        Analysis(name, null, emptyList(), emptyList(), Level.FAIL, "GAGAL dianalisis", error)
}
