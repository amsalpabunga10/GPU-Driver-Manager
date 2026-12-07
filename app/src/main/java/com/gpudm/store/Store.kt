package com.gpudm.store

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class DriverFile(
    val bits: Int,
    val sha256: String,
    val mali: String?,
    val verdict: String, // "PASS" atau "WARN"
    val origin: String
)

data class DriverPkg(val id: String, val name: String, val files: List<DriverFile>) {
    val hasWarn: Boolean get() = files.any { it.verdict == "WARN" }
    val summary: String
        get() = files.sortedByDescending { it.bits }
            .joinToString(" + ") { "${it.bits}-bit ${it.mali ?: "?"}" }
}

data class Profile(val pkg: String, val label: String, val driverId: String?, val enabled: Boolean)

/** Penyimpanan JSON sederhana di filesDir aplikasi. */
object Store {
    fun driverFile(ctx: Context, id: String, bits: Int) = File(ctx.filesDir, "drivers/$id/$bits.so")
    fun driverDir(ctx: Context, id: String) = File(ctx.filesDir, "drivers/$id")

    /** Metode mount per-proses: "overlay" (default) atau "bind". */
    fun method(ctx: Context): String {
        val f = File(ctx.filesDir, "vortex_method")
        val v = try { if (f.exists()) f.readText().trim() else "" } catch (e: Exception) { "" }
        return if (v == "bind" || v == "overlay") v else "overlay"
    }

    fun setMethod(ctx: Context, m: String) {
        if (m == "bind" || m == "overlay") File(ctx.filesDir, "vortex_method").writeText(m)
    }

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
                    o.getString("id"), o.getString("name"),
                    (0 until fs.length()).map { j ->
                        val x = fs.getJSONObject(j)
                        DriverFile(
                            x.getInt("bits"), x.getString("sha256"),
                            x.optString("mali", "").ifEmpty { null },
                            x.optString("verdict", "WARN"), x.optString("origin", "")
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
                    .put("mali", f.mali ?: "").put("verdict", f.verdict).put("origin", f.origin))
            }
            a.put(JSONObject().put("id", d.id).put("name", d.name).put("files", fs))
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
                    o.optString("driverId", "").ifEmpty { null }, o.optBoolean("enabled", true)
                )
            } catch (e: Exception) { null }
        }
    }

    @Synchronized
    fun saveProfiles(ctx: Context, list: List<Profile>) {
        val a = JSONArray()
        for (p in list) {
            a.put(JSONObject().put("pkg", p.pkg).put("label", p.label)
                .put("driverId", p.driverId ?: "").put("enabled", p.enabled))
        }
        writeArr(File(ctx.filesDir, "vortex_profiles.json"), a)
    }
}
