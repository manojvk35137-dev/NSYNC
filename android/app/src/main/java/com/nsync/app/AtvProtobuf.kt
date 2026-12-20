
package com.nsync.app

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.EOFException

/**
 * Minimal Protocol Buffer encoder/decoder
 * Used by Android TV Remote Protocol v2.
 */
internal class AtvProtoWriter {

    private val output = ByteArrayOutputStream()

    fun writeInt(field: Int, value: Long) {
        writeTag(field, 0)
        writeVarint(value)
    }

    fun writeBool(field: Int, value: Boolean) {
        writeInt(field, if (value) 1L else 0L)
    }

    fun writeString(field: Int, value: String) {
        writeBytes(field, value.toByteArray(Charsets.UTF_8))
    }

    fun writeMessage(field: Int, value: ByteArray) {
        writeBytes(field, value)
    }

    fun writeBytes(field: Int, value: ByteArray) {
        require(field > 0)
        writeTag(field, 2)
        writeVarint(value.size.toLong())
        output.write(value)
    }

    private fun writeTag(field: Int, wireType: Int) {
        writeVarint(((field shl 3) or wireType).toLong())
    }

    private fun writeVarint(input: Long) {
        var value = input
        while ((value and -128L) != 0L) {
            output.write(((value and 127L) or 128L).toInt())
            value = value ushr 7
        }
        output.write(value.toInt())
    }

    fun toByteArray(): ByteArray = output.toByteArray()
}

internal data class AtvProtoField(
    val number: Int,
    val wireType: Int
)

internal class AtvProtoReader(
    private val data: ByteArray
) {
    private var position = 0

    fun hasNext(): Boolean = position < data.size

    fun nextField(): AtvProtoField? {
        if (!hasNext()) return null

        val tag = readVarint().toInt()
        val number = tag ushr 3
        val wireType = tag and 7

        require(number > 0) { "Invalid protobuf field" }

        return AtvProtoField(number, wireType)
    }

    fun readVarint(): Long {
        var result = 0L
        var shift = 0

        while (shift < 64) {
            if (position >= data.size) {
                throw EOFException("Incomplete protobuf value")
            }

            val b = data[position++].toInt() and 0xFF

            result = result or
                ((b and 0x7F).toLong() shl shift)

            if ((b and 0x80) == 0) {
                return result
            }

            shift += 7
        }

        throw IllegalArgumentException("Invalid protobuf varint")
    }

    fun readBytes(): ByteArray {
        val length = readVarint().toInt()

        require(length >= 0 && length <= data.size - position) {
            "Invalid protobuf length"
        }

        val result = data.copyOfRange(
            position,
            position + length
        )

        position += length
        return result
    }

    fun readString(): String {
        return readBytes().toString(Charsets.UTF_8)
    }

    fun skipField(wireType: Int) {
        when (wireType) {
            0 -> readVarint()

            1 -> skipBytes(8)

            2 -> {
                val length = readVarint().toInt()
                require(length >= 0)
                skipBytes(length)
            }

            5 -> skipBytes(4)

            else -> throw IllegalArgumentException(
                "Unsupported protobuf wire type: $wireType"
            )
        }
    }

    private fun skipBytes(count: Int) {
        require(count >= 0 && count <= data.size - position)
        position += count
    }
}

/**
 * Android TV Remote v2 uses a varint length prefix
 * before each protobuf message.
 */
internal object AtvProtoFrame {

    fun encode(message: ByteArray): ByteArray {
        val output = ByteArrayOutputStream()

        var size = message.size

        while ((size and 0x7F.inv()) != 0) {
            output.write((size and 0x7F) or 0x80)
            size = size ushr 7
        }

        output.write(size)
        output.write(message)

        return output.toByteArray()
    }

    fun read(input: InputStream): ByteArray {
        var length = 0
        var shift = 0

        while (shift < 35) {
            val value = input.read()

            if (value < 0) {
                throw EOFException("Connection closed")
            }

            length = length or
                ((value and 0x7F) shl shift)

            if ((value and 0x80) == 0) break

            shift += 7
        }

        require(length in 1..65536) {
            "Invalid TV message size"
        }

        val result = ByteArray(length)
        var offset = 0

        while (offset < length) {
            val count = input.read(
                result,
                offset,
                length - offset
            )

            if (count < 0) {
                throw EOFException("Incomplete TV message")
            }

            offset += count
        }

        return result
    }
}
