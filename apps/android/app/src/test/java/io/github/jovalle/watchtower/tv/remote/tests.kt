package io.github.jovalle.watchtower.tv.remote

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class ShieldShortcutTest {
    @Test
    fun matchesOnlyTheShieldRemoteNetflixKey() {
        assertTrue(isShieldNetflixKey(0x0955, 0x7217, 0x301, 393, KeyEvent.KEYCODE_BUTTON_12))
        assertFalse(isShieldNetflixKey(0x054c, 0x7217, 0x301, 393, KeyEvent.KEYCODE_BUTTON_12))
        assertFalse(isShieldNetflixKey(0x0955, 0x7218, 0x301, 393, KeyEvent.KEYCODE_BUTTON_12))
        assertFalse(isShieldNetflixKey(0x0955, 0x7217, 0x101, 393, KeyEvent.KEYCODE_BUTTON_12))
        assertFalse(isShieldNetflixKey(0x0955, 0x7217, 0x301, 392, KeyEvent.KEYCODE_BUTTON_12))
        assertFalse(isShieldNetflixKey(0x0955, 0x7217, 0x301, 393, KeyEvent.KEYCODE_VOLUME_DOWN))
    }

    @Test
    fun launchesOnceAndConsumesTheEntirePress() {
        var launches = 0
        val press = ShieldShortcutPress {
            launches++
            true
        }

        assertFalse(press.handle(2, 90, KeyEvent.ACTION_UP, 0))
        assertTrue(press.handle(2, 100, KeyEvent.ACTION_DOWN, 0))
        assertTrue(press.handle(2, 100, KeyEvent.ACTION_DOWN, 0))
        assertTrue(press.handle(2, 100, KeyEvent.ACTION_DOWN, 3))
        assertFalse(press.handle(3, 100, KeyEvent.ACTION_UP, 0))
        assertTrue(press.handle(2, 100, KeyEvent.ACTION_UP, 0))
        assertTrue(press.handle(2, 200, KeyEvent.ACTION_DOWN, 0))
        assertTrue(press.handle(2, 200, KeyEvent.ACTION_UP, 0))
        assertEquals(2, launches)
    }

    @Test
    fun unavailableLaunchPassesThroughTheEntirePress() {
        var confirmed = false
        val press = ShieldShortcutPress { confirmed }

        assertFalse(press.handle(2, 100, KeyEvent.ACTION_DOWN, 0))
        confirmed = true
        assertFalse(press.handle(2, 100, KeyEvent.ACTION_DOWN, 0))
        assertFalse(press.handle(2, 100, KeyEvent.ACTION_DOWN, 1))
        assertFalse(press.handle(2, 100, KeyEvent.ACTION_UP, 0))
        assertTrue(press.handle(2, 200, KeyEvent.ACTION_DOWN, 0))
    }
}

class RemotePairingTest {
    @Test
    fun preservesOnlyOneCanonicalEcCertificate() {
        val certificate = "MIIBdzCCARygAwIBAgIUY51KQ9ZzadYka/Pme3viIflptGEwCgYIKoZIzj0EAwIwITEfMB0GA1UEAwwWV2F0Y2h0b3dlciBSZW1vdGUg" +
            "VGVzdDAeFw0yNjEyMDMyMzEzMzJaFw0yNjEyMTAyMzEzMzJaMCExHzAdBgNVBAMMFldhdGNodG93ZXIgUmVtb3RlIFRlc3QwWTATBgcqhkjO" +
            "PQIBBggqhkjOPQMBBwNCAAQ3TAiAV76WFzZ6Ydsi8hFBbmPciJ5yU2x8t+Y3toWdcNBlCTB9NWuhFm9ngyVZWppIByYrdYHA2KMeFyzz1vg6" +
            "ozIwMDAdBgNVHQ4EFgQUOM43REA3HAmTV7DuCJr1tal2W88wDwYDVR0TAQH/BAUwAwEB/zAKBggqhkjOPQQDAgNJADBGAiEAwjrVgtmuizuGwIMG" +
            "2ik8PQK9mO7aaA4fgC60h6Zp9ycCIQCPAcQcF8gtFRBZTC+MiBPMMHtyWlFeFnoS4YXTPVUJlQ=="
        assertEquals(certificate, normalizeRemoteCertificate(" $certificate\n"))

        val twoCertificates = Base64.getDecoder().decode(certificate).let { it + it }
        assertThrows(IllegalArgumentException::class.java) {
            normalizeRemoteCertificate(Base64.getEncoder().encodeToString(twoCertificates))
        }
        assertThrows(IllegalArgumentException::class.java) { normalizeRemoteCertificate("not a certificate") }
        assertThrows(IllegalArgumentException::class.java) { normalizeRemoteCertificate("A".repeat(4097)) }
    }
}
