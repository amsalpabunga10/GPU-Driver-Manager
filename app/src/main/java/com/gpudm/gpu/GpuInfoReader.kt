package com.gpudm.gpu

import android.app.ActivityManager
import android.content.Context
import android.content.pm.PackageManager
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.GLES20
import com.gpudm.root.RootDetector
import com.gpudm.root.RootShell

object GpuInfoReader {

    fun collect(context: Context): GpuReport {
        val root = RootDetector.detect(context)
        val script = context.assets.open("scripts/gpu_info.sh").bufferedReader().readText()
        val res = RootShell.exec(script, root = root.granted, timeoutSec = 30)

        val am = context.getSystemService(ActivityManager::class.java)
        val glEs = am.deviceConfigurationInfo.glEsVersion

        val vkFeature = context.packageManager.systemAvailableFeatures
            .firstOrNull { it.name == PackageManager.FEATURE_VULKAN_HARDWARE_VERSION }
        val vk = vkFeature?.version?.let {
            "${it shr 22}.${(it shr 12) and 0x3ff}.${it and 0xfff}"
        } ?: "tidak dideklarasikan"

        return GpuReport(root, queryGl(), glEs, vk, parseSections(res.out))
    }

    private fun parseSections(out: String): Map<String, String> {
        val map = linkedMapOf<String, StringBuilder>()
        var cur: StringBuilder? = null
        for (line in out.lines()) {
            if (line.startsWith("### ")) {
                cur = StringBuilder().also { map[line.removePrefix("### ").trim()] = it }
            } else cur?.appendLine(line)
        }
        return map.mapValues { it.value.toString().trim() }
    }

    /** Membuat konteks EGL pbuffer 1x1 untuk membaca GL_RENDERER dll. */
    private fun queryGl(): GlInfo? {
        val dpy = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val ver = IntArray(2)
        if (!EGL14.eglInitialize(dpy, ver, 0, ver, 1)) return null
        try {
            val cfgAttr = intArrayOf(
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
                EGL14.EGL_NONE
            )
            val cfgs = arrayOfNulls<EGLConfig>(1)
            val n = IntArray(1)
            if (!EGL14.eglChooseConfig(dpy, cfgAttr, 0, cfgs, 0, 1, n, 0) || n[0] == 0) return null
            val surf = EGL14.eglCreatePbufferSurface(
                dpy, cfgs[0], intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0
            )
            val ctx = EGL14.eglCreateContext(
                dpy, cfgs[0], EGL14.EGL_NO_CONTEXT,
                intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0
            )
            if (!EGL14.eglMakeCurrent(dpy, surf, surf, ctx)) return null
            val info = GlInfo(
                renderer = GLES20.glGetString(GLES20.GL_RENDERER) ?: "?",
                vendor = GLES20.glGetString(GLES20.GL_VENDOR) ?: "?",
                version = GLES20.glGetString(GLES20.GL_VERSION) ?: "?",
                eglVendor = EGL14.eglQueryString(dpy, EGL14.EGL_VENDOR) ?: "?",
                eglVersion = EGL14.eglQueryString(dpy, EGL14.EGL_VERSION) ?: "?"
            )
            EGL14.eglMakeCurrent(dpy, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            EGL14.eglDestroyContext(dpy, ctx)
            EGL14.eglDestroySurface(dpy, surf)
            return info
        } finally {
            EGL14.eglTerminate(dpy)
        }
    }
}
