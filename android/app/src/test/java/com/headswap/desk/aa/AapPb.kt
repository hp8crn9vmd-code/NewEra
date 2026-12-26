package com.headswap.desk.aa

import java.io.ByteArrayOutputStream

/** Writes the protobuf messages the tests feed to the code under test: varint, strings and nested messages; fields are written in call order. */
class AapPb {
    private val out = ByteArrayOutputStream()

    private fun raw(value: Long) {
        var v = value
        while (true) {
            if ((v and 0x7FL.inv()) == 0L) {
                out.write(v.toInt())
                return
            }
            out.write(((v and 0x7F) or 0x80).toInt())
            v = v ushr 7
        }
    }

    private fun tag(field: Int, wire: Int) = raw(((field shl 3) or wire).toLong())

    /** Any varint type (int32/enum/bool/uint). A negative Int is sign-extended: 10 bytes, as in protoc. */
    fun v(field: Int, value: Long): AapPb {
        tag(field, 0)
        raw(value)
        return this
    }

    fun v(field: Int, value: Int): AapPb = v(field, value.toLong())

    fun bool(field: Int, value: Boolean): AapPb = v(field, if (value) 1 else 0)

    fun bytes(field: Int, b: ByteArray): AapPb {
        tag(field, 2)
        raw(b.size.toLong())
        out.write(b)
        return this
    }

    fun str(field: Int, s: String): AapPb = bytes(field, s.toByteArray(Charsets.UTF_8))

    fun msg(field: Int, m: AapPb): AapPb = bytes(field, m.toByteArray())

    fun toByteArray(): ByteArray = out.toByteArray()
}
