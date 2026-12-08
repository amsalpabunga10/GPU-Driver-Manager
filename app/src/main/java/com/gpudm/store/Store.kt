package com.gpudm.store

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** kind: "egl" = blob Mali penuh (EGL/GLES + Vulkan HAL), "vulkan" = hanya Vulkan HAL (mis. PanVK). */
data class DriverFile(
    val bits: Int,
    val sha256: String,
    val version: String?,
    val verdict: String, // "PASS" atau "WARN"
    val origin: String,
    val kind: String
)

data class DriverPkg(val id: String, val name: String, val desc: String, val files: List<DriverFile>) {
    val hasWarn: Boolean get() = files.any { it.verdict == "WARN" }
    val kind: String get() = files.firstOrNull()?.kind ?: "egl"
    val kindLabel: String
        get() = if (kind == "vulkan") "Vulkan saja (HAL)" else "Mali penuh (EGL/GLES + Vulkan)"
    val summary: String
        get() = files.sortedByDescending { it.bits }
            .joinToString(" + ") { "${it.bits}-bit ${it.version ?: "?"}" }
}

data class Profile(
    val pkg: String,
    val label: String,
    val driverId: String?,
    val enabled: Boolean,
    val forceVulkan: Boolean = false
)

/** Penyimpanan JSON sederhana di filesDir aplikasi. */
object Store {
    fun driverFile(ctx: Context, id: String, bits: Int) = File(ctx.filesDir, "drivers/$id/$bits.so")
    fun driverDir(ctx: Context, id: String) = File(ctx.filesDir, "drivers/$id")

    private fun readText(ctx: Context, n: String): String {
        val f = File(ctx.filesDir, n)
        return try { if (f.exists()) f.readText().trim() else "" } catch (e: Exception) { "" }
    }

    /** Metode mount per-proses: "overlay" (default) atau "bind". */
    fun method(ctx: Context): String = readText(ctx, "vortex_method").let { if (it == "bind" || it == "overlay") it else "overlay" }
    fun setMethod(ctx: Context, m: String) {
        if (m == "bind" || m == "overlay") File(ctx.filesDir, "vortex_method").writeText(m)
    }

    /** Pasang modul root agar watcher jalan otomatis saat boot. Default MATI (tidak menyentuh /data/adb/modules). */
    fun bootModule(ctx: Context): Boolean = readText(ctx, "vortex_boot") == "1"
    fun setBootModule(ctx: Context, on: Boolean) = File(ctx.filesDir, "vortex_boot").writeText(if (on) "1" else "0")

    private fun readArr(f: File): JSONArray =
        try { if (f.exists()) JSONArray(f.readText()) else JSONArray() } catch (e: Exception) { JSONArray() }

    private fun writeArr(f: File, a: JSONArray) {
        val tmp = File(f.path + ".tmp")
        tmp.writeText(a.toString())
        tmp.renameTo(f)
    }

    @Synchronized
    fun drivers(ctx: Context): List<DriverPkg> {
        val a = readArr(File(ctx.filesDir, "vortex_drivers.json"))
        return (0 until a.length()).mapNotNull { i ->
            try {
                val o = a.getJSONObject(i)
                val fs = o.getJSONArray("files")
                DriverPkg(
                    o.getString("id"), o.getString("name"), o.optString("desc", ""),
                    (0 until fs.length()).map { j ->
                        val x = fs.getJSONObject(j)
                        DriverFile(
                            x.getInt("bits"), x.getString("sha256"),
                            x.optString("version", x.optString("mali", "")).ifEmpty { null },
                            x.optString("verdict", "WARN"), x.optString("origin", ""),
                            x.optString("kind", "egl")
                        )
                    }
                )
            } catch (e: Exception) { null }
        }
    }

    @Synchronized
    fun saveDrivers(ctx: Context, list: List<DriverPkg>) {
        val a = JSONArray()
        for (d in list) {
            val fs = JSONArray()
            for (f in d.files) {
                fs.put(JSONObject().put("bits", f.bits).put("sha256", f.sha256)
                    .put("version", f.version ?: "").put("verdict", f.verdict)
                    .put("origin", f.origin).put("kind", f.kind))
            }
            a.put(JSONObject().put("id", d.id).put("name", d.name).put("desc", d.desc).put("files", fs))
        }
        writeArr(File(ctx.filesDir, "vortex_drivers.json"), a)
    }

    @Synchronized
    fun profiles(ctx: Context): List<Profile> {
        val a = readArr(File(ctx.filesDir, "vortex_profiles.json"))
        return (0 until a.length()).mapNotNull { i ->
            try {
                val o = a.getJSONObject(i)
                Profile(
                    o.getString("pkg"), o.optString("label", o.getString("pkg")),
                    o.optString("driverId", "").ifEmpty { null }, o.optBoolean("enabled", true),
                    o.optBoolean("forceVulkan", false)
                )
            } catch (e: Exception) { null }
        }
    }

    @Synchronized
    fun saveProfiles(ctx: Context, list: List<Profile>) {
        val a = JSONArray()
        for (p in list) {
            a.put(JSONObject().put("pkg", p.pkg).put("label", p.label)
                .put("driverId", p.driverId ?: "").put("enabled", p.enabled)
                .put("forceVulkan", p.forceVulkan))
        }
        writeArr(File(ctx.filesDir, "vortex_profiles.json"), a)
    }
}
