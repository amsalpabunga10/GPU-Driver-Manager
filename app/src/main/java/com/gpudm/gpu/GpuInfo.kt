package com.gpudm.gpu

import com.gpudm.root.RootStatus

data class GlInfo(
    val renderer: String,
    val vendor: String,
    val version: String,
    val eglVendor: String,
    val eglVersion: String
)

data class GpuReport(
    val root: RootStatus,
    val gl: GlInfo?,
    val glEsDeclared: String,
    val vulkanHw: String,
    val sections: Map<String, String>
) {
    fun toText(): String = buildString {
        appendLine("== ROOT ==")
        appendLine("granted=${root.granted} provider=${root.provider.label} version=${root.version}")
        appendLine(root.detail)
        appendLine()
        appendLine("== GL/EGL (runtime) ==")
        appendLine(gl?.let {
            "renderer=${it.renderer}\nvendor=${it.vendor}\nversion=${it.version}\n" +
                "egl_vendor=${it.eglVendor}\negl_version=${it.eglVersion}"
        } ?: "gagal membuat konteks EGL")
        appendLine("gles_declared=$glEsDeclared")
        appendLine("vulkan_hw=$vulkanHw")
        sections.forEach { (k, v) ->
            appendLine()
            appendLine("== $k ==")
            appendLine(v.ifBlank { "(kosong)" })
        }
    }
}
