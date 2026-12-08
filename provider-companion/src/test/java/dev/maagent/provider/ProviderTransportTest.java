package dev.maagent.provider;

import java.net.InetAddress;
import org.junit.Test;
import static org.junit.Assert.*;

public class ProviderTransportTest {
    @Test public void onlyPairedLocalModeCanUsePrivateDestinations() throws Exception {
        for (String host : new String[]{"10.0.0.1", "192.168.1.1", "127.0.0.1", "::1", "fd00::1"}) {
            assertFalse(ProviderTransport.allowed(InetAddress.getByName(host), false));
            assertTrue(ProviderTransport.allowed(InetAddress.getByName(host), true));
        }
        for (String host : new String[]{"169.254.169.254", "0.0.0.0", "224.1.2.3", "fe80::1", "2002::1"}) {
            assertFalse(ProviderTransport.allowed(InetAddress.getByName(host), false));
            assertFalse(ProviderTransport.allowed(InetAddress.getByName(host), true));
        }
        assertTrue(ProviderTransport.allowed(InetAddress.getByName("8.8.8.8"), false));
        assertFalse(ProviderTransport.allowed(InetAddress.getByName("8.8.8.8"), true));
    }
}
