package io.github.jovalle.watchtower.remote.bootstrap;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class BootstrapPolicyTest {
    @Test public void pairingRequiresSixDigitsAndValidLocalPort() {
        assertTrue(BootstrapPolicy.validPairing(35975, "012345"));
        assertFalse(BootstrapPolicy.validPairing(65536, "012345"));
        assertFalse(BootstrapPolicy.validPairing(0, "012345"));
        assertFalse(BootstrapPolicy.validPairing(35975, "12345"));
        assertFalse(BootstrapPolicy.validPairing(35975, "١٢٣٤٥٦"));
        assertFalse(BootstrapPolicy.validPairing(35975, null));
    }

    @Test public void retriesAreBounded() {
        assertEquals(0, BootstrapPolicy.retryDelay(0));
        assertEquals(30000, BootstrapPolicy.retryDelay(3));
        assertEquals(60000, BootstrapPolicy.retryDelay(9));
        assertEquals(-1, BootstrapPolicy.retryDelay(10));
    }
}
