package com.xenocideend.wirelessromtransfer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class PcAddressesTest {
    @Test
    public void homeComesFirstThenTailscale() {
        List<String> fromPc = Arrays.asList("100.101.102.103:8765", "192.168.1.20:8765", "10.2.0.2:8765");
        assertEquals(Arrays.asList("192.168.1.20:8765", "10.2.0.2:8765", "100.101.102.103:8765"),
            PcAddresses.order("192.168.1.20:8765", fromPc));
    }

    @Test
    public void pairedOverTailscaleStillTriesHomeFirst() {
        assertEquals(Arrays.asList("192.168.1.20:8765", "100.101.102.103:8765"),
            PcAddresses.order("100.101.102.103:8765", Arrays.asList("192.168.1.20:8765", "100.101.102.103:8765")));
    }

    @Test
    public void publicAndLoopbackAddressesAreLeftOutUnlessPaired() {
        assertEquals(Collections.singletonList("192.168.1.20:8765"),
            PcAddresses.order("192.168.1.20:8765", Arrays.asList("127.0.0.1:8765", "8.8.8.8:8765", "169.254.3.4:8765")));
        assertEquals(Arrays.asList("192.168.1.20:8765", "media-pc:8765"),
            PcAddresses.order("media-pc:8765", Collections.singletonList("192.168.1.20:8765")));
    }

    @Test
    public void nothingReportedYetMeansJustThePairedAddress() {
        assertEquals(Collections.singletonList("192.168.1.20:8765"), PcAddresses.order("192.168.1.20:8765", null));
        assertEquals(Collections.emptyList(), PcAddresses.order("", Collections.emptyList()));
    }

    @Test
    public void kindsFollowTheAddressRanges() {
        assertEquals(PcAddresses.Kind.HOME, PcAddresses.kind("172.16.0.5:8765"));
        assertEquals(PcAddresses.Kind.OTHER, PcAddresses.kind("172.32.0.5:8765"));
        assertEquals(PcAddresses.Kind.TAILSCALE, PcAddresses.kind("100.64.0.1:8765"));
        assertEquals(PcAddresses.Kind.TAILSCALE, PcAddresses.kind("100.127.255.254"));
        assertEquals(PcAddresses.Kind.OTHER, PcAddresses.kind("100.128.0.1:8765"));
        assertEquals(PcAddresses.Kind.OTHER, PcAddresses.kind("100.34.1.2:8765"));
        assertNull(PcAddresses.ipv4("192.168.1.300:8765"));
        assertEquals("home network", PcAddresses.describe("192.168.1.20:8765"));
        assertEquals("Tailscale", PcAddresses.describe("100.101.102.103:8765"));
    }

    @Test
    public void theAddressThatWorkedLastIsTriedFirst() {
        List<String> all = Arrays.asList("192.168.1.20:8765", "100.101.102.103:8765");
        assertEquals(all, Api.tryOrder(all, ""));
        assertEquals(Arrays.asList("100.101.102.103:8765", "192.168.1.20:8765"), Api.tryOrder(all, "100.101.102.103:8765"));
        assertEquals(all, Api.tryOrder(all, "10.9.9.9:8765"));
    }
}
