package org.osm.voicenotes.core.network

import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.random.Random

/**
 * Pure Kotlin Multiplatform RFC 7636 PKCE (`S256`) generator.
 * Computes a cryptographically formatted `code_verifier` and its SHA-256 Base64URL-encoded
 * `code_challenge` without platform leaks in `commonMain`.
 */
object PkceGenerator {
    private const val UNRESERVED_CHARS =
        "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~"

    fun generateCodeVerifier(length: Int = 64): String {
        require(length in 43..128) { "PKCE code_verifier length must be between 43 and 128 characters" }
        return buildString(length) {
            repeat(length) {
                append(UNRESERVED_CHARS[Random.nextInt(UNRESERVED_CHARS.length)])
            }
        }
    }

    fun generateStateToken(length: Int = 24): String {
        return buildString(length) {
            repeat(length) {
                append(UNRESERVED_CHARS[Random.nextInt(52)])
            }
        }
    }

    /**
     * Computes `BASE64URL-ENCODE(SHA256(ASCII(code_verifier)))` without padding (`=`),
     * matching RFC 7636 Section 4.2 (`code_challenge_method=S256`).
     */
    @OptIn(ExperimentalEncodingApi::class)
    fun computeS256CodeChallenge(codeVerifier: String): String {
        val digestBytes = sha256(codeVerifier.encodeToByteArray())
        return Base64.UrlSafe.encode(digestBytes).trimEnd('=')
    }

    // Pure Kotlin SHA-256 implementation (FIPS 180-4) for deterministic multiplatform PKCE S256
    private val K = longArrayOf(
        0x428a2f98L, 0x71374491L, 0xb5c0fbcfL, 0xe9b5dba5L, 0x3956c25bL, 0x59f111f1L, 0x923f82a4L, 0xab1c5ed5L,
        0xd807aa98L, 0x12835b01L, 0x243185beL, 0x550c7dc3L, 0x72be5d74L, 0x80deb1feL, 0x9bdc06a7L, 0xc19bf174L,
        0xe49b69c1L, 0xefbe4786L, 0x0fc19dc6L, 0x240ca1ccL, 0x2de92c6fL, 0x4a7484aaL, 0x5cb0a9dcL, 0x76f988daL,
        0x983e5152L, 0xa831c66dL, 0xb00327c8L, 0xbf597fc7L, 0xc6e00bf3L, 0xd5a79147L, 0x06ca6351L, 0x14292967L,
        0x27b70a85L, 0x2e1b2138L, 0x4d2c6dfcL, 0x53380d13L, 0x650a7354L, 0x766a0abbL, 0x81c2c92eL, 0x92722c85L,
        0xa2bfe8a1L, 0xa81a664bL, 0xc24b8b70L, 0xc76c51a3L, 0xd192e819L, 0xd6990624L, 0xf40e3585L, 0x106aa070L,
        0x19a4c116L, 0x1e376c08L, 0x2748774cL, 0x34b0bcb5L, 0x391c0cb3L, 0x4ed8aa4aL, 0x5b9cca4fL, 0x682e6ff3L,
        0x748f82eeL, 0x78a5636fL, 0x84c87814L, 0x8cc70208L, 0x90befffaL, 0xa4506cebL, 0xbef9a3f7L, 0xc67178f2L
    ).map { it.toInt() }.toIntArray()

    internal fun sha256(input: ByteArray): ByteArray {
        val bitLength = input.size.toLong() * 8L
        val paddedLength = ((input.size + 9 + 63) / 64) * 64
        val padded = ByteArray(paddedLength)
        input.copyInto(padded, 0, 0, input.size)
        padded[input.size] = 0x80.toByte()
        for (i in 0 until 8) {
            padded[paddedLength - 8 + i] = (bitLength ushr ((7 - i) * 8)).toByte()
        }

        var h0 = 0x6a09e667L.toInt()
        var h1 = 0xbb67ae85L.toInt()
        var h2 = 0x3c6ef372L.toInt()
        var h3 = 0xa54ff53aL.toInt()
        var h4 = 0x510e527fL.toInt()
        var h5 = 0x9b05688cL.toInt()
        var h6 = 0x1f83d9abL.toInt()
        var h7 = 0x5be0cd19L.toInt()

        val w = IntArray(64)
        var offset = 0
        while (offset < paddedLength) {
            for (i in 0 until 16) {
                val idx = offset + i * 4
                w[i] = ((padded[idx].toInt() and 0xff) shl 24) or
                    ((padded[idx + 1].toInt() and 0xff) shl 16) or
                    ((padded[idx + 2].toInt() and 0xff) shl 8) or
                    (padded[idx + 3].toInt() and 0xff)
            }
            for (i in 16 until 64) {
                val s0 = w[i - 15].rotateRight(7) xor w[i - 15].rotateRight(18) xor (w[i - 15] ushr 3)
                val s1 = w[i - 2].rotateRight(17) xor w[i - 2].rotateRight(19) xor (w[i - 2] ushr 10)
                w[i] = w[i - 16] + s0 + w[i - 7] + s1
            }

            var a = h0
            var b = h1
            var c = h2
            var d = h3
            var e = h4
            var f = h5
            var g = h6
            var h = h7

            for (i in 0 until 64) {
                val s1 = e.rotateRight(6) xor e.rotateRight(11) xor e.rotateRight(25)
                val ch = (e and f) xor (e.inv() and g)
                val temp1 = h + s1 + ch + K[i] + w[i]
                val s0 = a.rotateRight(2) xor a.rotateRight(13) xor a.rotateRight(22)
                val maj = (a and b) xor (a and c) xor (b and c)
                val temp2 = s0 + maj

                h = g
                g = f
                f = e
                e = d + temp1
                d = c
                c = b
                b = a
                a = temp1 + temp2
            }

            h0 += a
            h1 += b
            h2 += c
            h3 += d
            h4 += e
            h5 += f
            h6 += g
            h7 += h
            offset += 64
        }

        val out = ByteArray(32)
        val hashes = intArrayOf(h0, h1, h2, h3, h4, h5, h6, h7)
        for (i in hashes.indices) {
            val v = hashes[i]
            out[i * 4] = (v ushr 24).toByte()
            out[i * 4 + 1] = (v ushr 16).toByte()
            out[i * 4 + 2] = (v ushr 8).toByte()
            out[i * 4 + 3] = v.toByte()
        }
        return out
    }
}
