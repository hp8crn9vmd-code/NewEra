package com.headswap.desk

import carlife.phone.protocol.*
import carlife.phone.security.HuAuth
import carlife.phone.session.Handshake
import carlife.phone.session.ProtocolHandshake
import carlife.phone.session.OutCmd

import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction

/** Packet logging has no raw-byte fallback, including malformed or unknown control messages. */
internal object ProtocolLogPolicy {
    fun mayExposePayload(channel: Int, type: Int): Boolean =
        (channel == Ch.CMD || channel == Ch.TOUCH) && type ushr 16 == channel && Schemas.byType.containsKey(type)

    /** One line: the header, and the decoded fields of a known control message. Never quotes bytes of the packet. */
    fun message(dir: String, channel: Int, type: Int, length: Int, inner: ByteArray): String {
        val header = "$dir ${Ch.name(channel)} ${Msg.hex(type)} ${Msg.name(type)} len=$length"
        if (!mayExposePayload(channel, type)) return header
        val packet = Wire.parseCmd(inner)?.takeIf { it.type == type && !it.truncated }
            ?: return header
        val metadata = protobuf(packet.body, Schemas.byType[type]) ?: return header
        return "$header $metadata"
    }

    /** Known, correctly typed protobuf fields only. Unknown/nested/binary failures never quote bytes. */
    fun protobuf(body: ByteArray, schema: Schema?, depth: Int = 0): String? {
        if (schema == null || depth > 4) return null
        val fields = PbReader.parse(body) ?: return null
        val cluster = schema === Schemas.mediaInfo || schema === Schemas.naviNextTurnInfo
        return fields.mapNotNull { field ->
            val definition = schema.fields[field.number] ?: return@mapNotNull null
            // Numeric layout diagnostics only; never log private street text. In UTF-8, 0x20
            // cannot be part of another character, so counting it needs no text decoding.
            if (schema === Schemas.naviNextTurnInfo && field.number == 3 && field.wire == 2) {
                val bytes = field.data!!
                return@mapNotNull "roadNameBytes=${bytes.size} roadNameSpaces=${bytes.count { it == 0x20.toByte() }}"
            }
            // HUD packets carry personal track, artist and road names. Log only their numeric state.
            if (cluster && definition.kind != Kind.INT) return@mapNotNull null
            if (schema === Schemas.btPairInfo && field.wire == 2 && definition.name !in setOf("address", "uuid")) return@mapNotNull null
            val value = when {
                field.wire == 0 && definition.kind == Kind.INT -> field.num.toInt().toString()
                field.wire == 0 && definition.kind == Kind.BOOL -> (field.num != 0L).toString()
                field.wire == 2 && definition.kind == Kind.MSG ->
                    protobuf(field.data!!, definition.sub, depth + 1) ?: "<omitted>"
                field.wire == 2 && definition.kind == Kind.BYTES -> "<${field.data!!.size} bytes>"
                field.wire == 2 && definition.kind == Kind.STR -> safeString(field.data!!)
                else -> "<omitted>"
            }
            "${definition.name}=$value"
        }.joinToString(" ", "{", "}")
    }

    private val MAC = Regex("([0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}")

    private fun safeString(bytes: ByteArray): String {
        val text = runCatching {
            Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
        }.getOrNull()
        // The address of a Bluetooth device is cut, as everywhere in the log.
        if (text != null && MAC.matches(text)) return com.headswap.desk.link.diag.WLog.maskMac(text)
        if (text == null || text.any { it.isISOControl() }) return "<${bytes.size} bytes>"
        return "\"" + text.take(256).replace("\\", "\\\\").replace("\"", "\\\"") +
            (if (text.length > 256) "…" else "") + "\""
    }
}
