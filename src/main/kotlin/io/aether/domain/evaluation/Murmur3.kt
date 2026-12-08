package io.aether.domain.evaluation

/** MurmurHash3 x86 32-bit, the hash Unleash SDKs use to bucket users into rollouts and variants. */
object Murmur3 {

    private const val C1 = 0xcc9e2d51.toInt()
    private const val C2 = 0x1b873593

    fun hash32(data: ByteArray, seed: Int): Int {
        var h1 = seed
        val blocks = data.size / 4

        for (i in 0 until blocks) {
            val offset = i * 4
            val k1 = (data[offset].toInt() and 0xff) or
                ((data[offset + 1].toInt() and 0xff) shl 8) or
                ((data[offset + 2].toInt() and 0xff) shl 16) or
                ((data[offset + 3].toInt() and 0xff) shl 24)
            h1 = h1 xor mixK1(k1)
            h1 = Integer.rotateLeft(h1, 13)
            h1 = h1 * 5 + 0xe6546b64.toInt()
        }

        val tail = blocks * 4
        val remaining = data.size and 3
        var k1 = 0
        if (remaining >= 3) {
            k1 = k1 xor ((data[tail + 2].toInt() and 0xff) shl 16)
        }
        if (remaining >= 2) {
            k1 = k1 xor ((data[tail + 1].toInt() and 0xff) shl 8)
        }
        if (remaining >= 1) {
            k1 = k1 xor (data[tail].toInt() and 0xff)
            h1 = h1 xor mixK1(k1)
        }

        h1 = h1 xor data.size
        return finalMix(h1)
    }

    private fun mixK1(k1: Int): Int {
        var k = k1 * C1
        k = Integer.rotateLeft(k, 15)
        return k * C2
    }

    private fun finalMix(h: Int): Int {
        var result = h
        result = result xor (result ushr 16)
        result *= 0x85ebca6b.toInt()
        result = result xor (result ushr 13)
        result *= 0xc2b2ae35.toInt()
        return result xor (result ushr 16)
    }
}
