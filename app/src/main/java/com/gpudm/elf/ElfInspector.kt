package com.gpudm.elf

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

class ElfFormatException(message: String) : Exception(message)

data class ElfInfo(
    val size: Long,
    val bits: Int,
    val machine: Int,
    val type: Int,
    val soname: String?,
    val needed: List<String>,
    val exports: Set<String>,
    val importedCount: Int,
    val maliVersion: String?,
    val mesaVersion: String?,
    val hasSectionHeaders: Boolean
)

/** Parser ELF read-only (little-endian, ELF32/ELF64). Tidak mengubah file apa pun. */
object ElfInspector {
    const val EM_ARM = 40
    const val EM_AARCH64 = 183

    private const val SHT_DYNAMIC = 6
    private const val SHT_DYNSYM = 11
    private const val MASK32 = 0xffffffffL
    private const val MAX_SECTION_BYTES = 64L * 1024 * 1024
    private val MALI_RE = Regex("r(\\d{1,3})p(\\d{1,2})-[0-9a-f]{5,8}")
    private val MESA_RE = Regex("Mesa (\\d+\\.\\d+\\.\\d+[-A-Za-z0-9.]*)")

    private class Sec(val type: Int, val offset: Long, val size: Long, val link: Int)

    fun inspect(file: File): ElfInfo {
        RandomAccessFile(file, "r").use { raf ->
            val total = raf.length()
            if (total < 52) throw ElfFormatException("file terlalu kecil untuk ELF")
            val h = readAt(raf, 0, minOf(64L, total).toInt())
            if (h.get(0).toInt() != 0x7f || h.get(1).toInt() != 'E'.code ||
                h.get(2).toInt() != 'L'.code || h.get(3).toInt() != 'F'.code
            ) throw ElfFormatException("bukan file ELF (magic tidak cocok)")

            val is64 = when (h.get(4).toInt()) {
                1 -> false
                2 -> true
                else -> throw ElfFormatException("ELF class tidak dikenal")
            }
            if (h.get(5).toInt() != 1) throw ElfFormatException("bukan little-endian")
            if (is64 && total < 64) throw ElfFormatException("header ELF64 terpotong")

            val type = h.getShort(16).toInt() and 0xffff
            val machine = h.getShort(18).toInt() and 0xffff
            val shoff: Long
            val shentsize: Int
            val shnum: Int
            if (is64) {
                shoff = h.getLong(40)
                shentsize = h.getShort(58).toInt() and 0xffff
                shnum = h.getShort(60).toInt() and 0xffff
            } else {
                shoff = h.getInt(32).toLong() and MASK32
                shentsize = h.getShort(46).toInt() and 0xffff
                shnum = h.getShort(48).toInt() and 0xffff
            }

            val secs = mutableListOf<Sec>()
            if (shoff > 0 && shnum > 0) {
                if (shentsize < (if (is64) 64 else 40)) throw ElfFormatException("ukuran section header tidak valid")
                val tbl = readAt(raf, shoff, shentsize * shnum)
                for (i in 0 until shnum) {
                    val b = i * shentsize
                    secs += if (is64) {
                        Sec(tbl.getInt(b + 4), tbl.getLong(b + 24), tbl.getLong(b + 32), tbl.getInt(b + 40))
                    } else {
                        Sec(
                            tbl.getInt(b + 4),
                            tbl.getInt(b + 16).toLong() and MASK32,
                            tbl.getInt(b + 20).toLong() and MASK32,
                            tbl.getInt(b + 24)
                        )
                    }
                }
            }

            var soname: String? = null
            val needed = mutableListOf<String>()
            val exports = HashSet<String>()
            var imported = 0

            val dyn = secs.firstOrNull { it.type == SHT_DYNAMIC }
            if (dyn != null) {
                val strSec = secs.getOrNull(dyn.link) ?: throw ElfFormatException("strtab dinamis hilang")
                val d = readAt(raf, dyn.offset, boundedSize(dyn.size))
                val strs = readAt(raf, strSec.offset, boundedSize(strSec.size)).array()
                val ent = if (is64) 16 else 8
                var i = 0
                while (i < dyn.size / ent) {
                    val b = i * ent
                    val tag = if (is64) d.getLong(b) else d.getInt(b).toLong()
                    val v = if (is64) d.getLong(b + 8) else d.getInt(b + 4).toLong() and MASK32
                    if (tag == 0L) break
                    if (tag == 1L) needed += cstr(strs, v.toInt())
                    if (tag == 14L) soname = cstr(strs, v.toInt())
                    i++
                }
            }

            val dynsym = secs.firstOrNull { it.type == SHT_DYNSYM }
            if (dynsym != null) {
                val strSec = secs.getOrNull(dynsym.link) ?: throw ElfFormatException("dynstr hilang")
                val syms = readAt(raf, dynsym.offset, boundedSize(dynsym.size))
                val strs = readAt(raf, strSec.offset, boundedSize(strSec.size)).array()
                val ent = if (is64) 24 else 16
                for (i in 1 until (dynsym.size / ent).toInt()) {
                    val b = i * ent
                    val nameOff = syms.getInt(b)
                    val shndx = (if (is64) syms.getShort(b + 6) else syms.getShort(b + 14)).toInt() and 0xffff
                    val name = cstr(strs, nameOff)
                    if (name.isEmpty()) continue
                    if (shndx == 0) imported++ else exports.add(name)
                }
            }

            val vers = scanVersions(raf)
            return ElfInfo(
                size = total, bits = if (is64) 64 else 32, machine = machine, type = type,
                soname = soname, needed = needed, exports = exports, importedCount = imported,
                maliVersion = vers.first, mesaVersion = vers.second, hasSectionHeaders = secs.isNotEmpty()
            )
        }
    }

    private fun boundedSize(size: Long): Int {
        if (size < 0 || size > MAX_SECTION_BYTES) throw ElfFormatException("ukuran section tidak wajar: $size")
        return size.toInt()
    }

    private fun readAt(raf: RandomAccessFile, off: Long, len: Int): ByteBuffer {
        if (off < 0 || len < 0 || off + len > raf.length()) throw ElfFormatException("offset di luar file")
        val b = ByteArray(len)
        raf.seek(off)
        raf.readFully(b)
        return ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)
    }

    private fun cstr(a: ByteArray, off: Int): String {
        if (off < 0 || off >= a.size) return ""
        var e = off
        while (e < a.size && a[e] != 0.toByte()) e++
        return String(a, off, e - off, Charsets.ISO_8859_1)
    }

    /** Cari string versi Mali (r54p1-12eac0) dan Mesa (Mesa 27.0.0-devel) di seluruh file, per potongan 8 MB. */
    private fun scanVersions(raf: RandomAccessFile): Pair<String?, String?> {
        val len = raf.length()
        val chunk = 8L * 1024 * 1024
        val overlap = 64
        val buf = ByteArray((chunk + overlap).toInt())
        var mali: String? = null
        var mesa: String? = null
        var pos = 0L
        while (pos < len && (mali == null || mesa == null)) {
            val n = minOf(chunk + overlap, len - pos).toInt()
            raf.seek(pos)
            raf.readFully(buf, 0, n)
            val text = String(buf, 0, n, Charsets.ISO_8859_1)
            if (mali == null) mali = MALI_RE.find(text)?.value
            if (mesa == null) mesa = MESA_RE.find(text)?.groupValues?.get(1)
            pos += chunk
        }
        return mali to mesa
    }
}
