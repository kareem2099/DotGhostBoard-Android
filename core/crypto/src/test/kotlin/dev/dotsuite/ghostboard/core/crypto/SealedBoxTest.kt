package dev.dotsuite.ghostboard.core.crypto

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test

class SealedBoxTest {
    private val privateKey = KeyHierarchy.derive(KeyHierarchy.newRootKey(), KeyPurpose.CAPTURE)
    private val publicKey = SealedBox.publicKey(privateKey)
    private val message = "سر 👻".toByteArray()

    @Test
    fun `public key matches RFC 7748`() {
        val alicePrivate = "77076d0a7318a57d3c16c17251b26645df4c2f87ebc0992ab177fba51db92c2a".fromHex()
        val alicePublic = "8520f0098930a754748b7ddcb43ef75a0dbf3a0d26381af4eba4a98eaa9b4e6a".fromHex()
        assertArrayEquals(alicePublic, SealedBox.publicKey(alicePrivate))
    }

    @Test
    fun `sealed data opens with the private key`() {
        assertArrayEquals(message, SealedBox.open(privateKey, SealedBox.seal(publicKey, message)))
    }

    @Test
    fun `each seal is different`() {
        assertFalse(SealedBox.seal(publicKey, message).contentEquals(SealedBox.seal(publicKey, message)))
    }

    @Test
    fun `another private key cannot open it`() {
        val other = KeyHierarchy.derive(KeyHierarchy.newRootKey(), KeyPurpose.CAPTURE)
        val sealed = SealedBox.seal(publicKey, message)
        assertThrows(AuthenticationFailedException::class.java) { SealedBox.open(other, sealed) }
    }

    @Test
    fun `every changed byte is rejected`() {
        val sealed = SealedBox.seal(publicKey, message)
        for (index in sealed.indices) {
            val changed = sealed.copyOf().also { it[index] = (it[index] + 1).toByte() }
            assertThrows("byte $index", AuthenticationFailedException::class.java) { SealedBox.open(privateKey, changed) }
        }
    }

    @Test
    fun `low order public keys are rejected`() {
        val sealed = ByteArray(32) + ByteArray(12) + ByteArray(16)
        assertThrows(AuthenticationFailedException::class.java) { SealedBox.open(privateKey, sealed) }
    }

    @Test
    fun `truncated data is rejected`() {
        assertThrows(AuthenticationFailedException::class.java) { SealedBox.open(privateKey, ByteArray(10)) }
    }

    @Test
    fun `capture key is separate from the other keys`() {
        val root = KeyHierarchy.newRootKey()
        assertEquals(32, KeyHierarchy.derive(root, KeyPurpose.CAPTURE).size)
        assertFalse(KeyHierarchy.derive(root, KeyPurpose.CAPTURE).contentEquals(KeyHierarchy.derive(root, KeyPurpose.VAULT)))
    }

    @Test
    fun `slots keep the capture public key`() {
        val slots = KeySlots(
            salt = KeyHierarchy.newSalt(),
            password = KeyHierarchy.wrap(KeyHierarchy.newRootKey(), ByteArray(32), KeySlot.PASSWORD),
            recovery = null,
            capturePublicKey = publicKey,
        )
        assertArrayEquals(publicKey, KeySlotsCodec.decode(KeySlotsCodec.encode(slots)).capturePublicKey)
    }

    private fun String.fromHex() = chunked(2).map { it.toInt(16).toByte() }.toByteArray()
}
