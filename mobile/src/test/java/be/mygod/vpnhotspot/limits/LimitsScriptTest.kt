package be.mygod.vpnhotspot.limits

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LimitsScriptTest {
    private fun plan(ip: String, mac: String, dev: String = "wlan1", down: Long = 0, up: Long = 0,
                     drop: Boolean = false) = LimitsEnforcer.Plan(ip, mac, dev, down, up, drop)

    @Test
    fun aSpeedIsKeptByQueueingNotByDropping() {
        // A speed is a class that lets the traffic out at that speed. Throwing packets away makes the sender send them
        // again, which is what used to waste data and stutter.
        val script = LimitsEnforcer.buildRebuild(
            listOf(plan("192.168.49.24", "aa:bb:cc:dd:ee:ff", down = 512, up = 256)), "rmnet_data0")
        assertTrue(script.contains("classid 7a01:16 htb rate 4096kbit ceil 4096kbit quantum 1500"))
        assertTrue(script.contains("classid 7a02:16 htb rate 2048kbit ceil 2048kbit quantum 1500"))
        assertTrue(script.contains("u32 match ip dst 192.168.49.24/32 flowid 7a01:16"))
        assertTrue(script.contains("dev 'routify_ifb' parent 7a02: protocol ip prio 1 " +
                "u32 match ip src 192.168.49.24/32 flowid 7a02:16"))
        assertTrue(script.contains("filter add dev 'wlan1' ingress pref 1 protocol all u32 match u32 0 0 " +
                "action mirred egress redirect dev routify_ifb"))
        assertFalse("a mark does not survive offload or the tunnel", script.contains("-j MARK"))
        assertFalse("a speed must not throw packets away", script.contains("hashlimit"))
        assertFalse(script.contains("-A routify_lim_in -s 192.168.49.24 -j DROP"))
        assertFalse(script.contains("-A routify_lim_out -d 192.168.49.24 -j DROP"))
    }

    @Test
    fun theQueueUnderAClassIsFqCodelOrAPlainOne() {
        val script = LimitsEnforcer.buildShaping(
            listOf(plan("192.168.49.24", "aa:bb:cc:dd:ee:ff", down = 500)), null)
        assertTrue(script.contains("parent 7a01:16 fq_codel 2>/dev/null || " +
                "/system/bin/tc qdisc replace dev 'wlan1' parent 7a01:16 pfifo limit 400"))
    }

    @Test
    fun aClientWithoutASpeedIsLeftAlone() {
        // No speed anywhere means no shaper at all: the device keeps the whole connection.
        val script = LimitsEnforcer.buildShaping(listOf(plan("192.168.49.24", "aa:bb:cc:dd:ee:ff")), "rmnet_data0")
        assertFalse(script.contains("htb"))
        assertFalse(script.contains("u32"))
        assertFalse(script.contains(" fw "))
    }

    @Test
    fun aSpeedOnAnotherInterfaceIsQueuedThere() {
        // USB tethering, repeater and the hotspot all end on the interface the client is on, and upload leaves by the
        // interface the phone uses for the internet, whatever those are called.
        val script = LimitsEnforcer.buildShaping(listOf(
            plan("192.168.42.2", "aa:bb:cc:dd:ee:01", dev = "rndis0", down = 300, up = 100),
            plan("192.168.49.24", "aa:bb:cc:dd:ee:02", dev = "wlan1", down = 300),
        ), "rmnet_data0")
        assertTrue(script.contains("qdisc replace dev 'rndis0' root handle 7a01: htb default 2"))
        assertTrue(script.contains("qdisc replace dev 'wlan1' root handle 7a01: htb default 2"))
        assertTrue(script.contains("qdisc replace dev 'routify_ifb' root handle 7a02: htb default 2"))
        assertTrue(script.contains("filter add dev 'rndis0' ingress pref 1"))
        assertFalse("a client without an upload speed is not redirected",
            script.contains("filter add dev 'wlan1' ingress"))
        assertTrue(script.contains("match ip dst 192.168.42.2/32 flowid 7a01:16"))
        assertTrue(script.contains("match ip dst 192.168.49.24/32 flowid 7a01:16"))
    }

    @Test
    fun blockedClientGetsDropRules() {
        val script = LimitsEnforcer.buildRebuild(
            listOf(plan("192.168.49.25", "11:22:33:44:55:66", drop = true)))
        assertTrue(script.contains("-A routify_lim_in -s 192.168.49.25 -j DROP"))
        assertTrue(script.contains("-A routify_lim_out -d 192.168.49.25 -j DROP"))
        assertFalse(script.contains("htb"))
        assertFalse(script.contains("hashlimit"))
    }

    @Test
    fun aNewShareOnlyRewritesTheLimitRules() {
        // Rebuilding the counting chains would throw away the bytes counted since the last read, so a change of speed
        // touches the limit chains and the shaper only.
        val script = LimitsEnforcer.buildLimitUpdate(
            listOf(plan("192.168.49.24", "aa:bb:cc:dd:ee:ff", down = 1200, up = 600)), "rmnet_data0")
        assertTrue(script.contains("-F routify_lim_in"))
        assertTrue(script.contains("-F routify_lim_out"))
        assertTrue(script.contains("rate 9600kbit ceil 9600kbit"))
        assertTrue(script.contains("rate 4800kbit ceil 4800kbit"))
        assertFalse("the counting chains must survive a new share", script.contains("routify_acct"))
        assertFalse("the chains must not be recreated", script.contains("-N routify_lim"))
    }

    @Test
    fun accountingRulesAlwaysPresent() {
        val script = LimitsEnforcer.buildRebuild(listOf(plan("192.168.49.24", "aa:bb:cc:dd:ee:ff")))
        assertTrue(script.contains("-A routify_acct_in -s 192.168.49.24 -j RETURN"))
        assertTrue(script.contains("-A routify_acct_out -d 192.168.49.24 -j RETURN"))
        assertTrue(script.contains("-I PREROUTING 1 -j routify_lim_in"))
    }

    @Test
    fun theShaperIsTakenAwayWithTheChains() {
        val script = LimitsEnforcer.buildClean(listOf("wlan1", "rmnet_data0"))
        assertTrue(script.contains("-X routify_lim_in"))
        assertTrue(script.contains("qdisc del dev 'wlan1' root"))
        assertTrue(script.contains("qdisc del dev 'rmnet_data0' root"))
        assertTrue(script.indexOf("filter del dev") < script.indexOf("link del routify_ifb"))
    }

    @Test
    fun aShaperThatWentAwayIsNoticed() {
        val plans = listOf(plan("192.168.49.24", "aa:bb:cc:dd:ee:ff", down = 500, up = 500))
        val installed = """
            qdisc htb 7a01: dev wlan1 root refcnt 2 r2q 10 default 0x2
            qdisc htb 7a02: dev routify_ifb root refcnt 2 r2q 10 default 0x2
            redirect wlan1
        """.trimIndent()
        assertFalse(LimitsEnforcer.shaperMissing(plans, installed))
        for (line in installed.lines()) {
            assertTrue(line, LimitsEnforcer.shaperMissing(plans, installed.replace(line, "")))
        }
    }

    @Test
    fun clientsLoseIpv6WhileALimitIsInForce() {
        // The counters are IPv4 only, so a client's IPv6 would escape both the quota and the block.
        val off = LimitsEnforcer.buildShaping(
            listOf(plan("192.168.49.24", "aa:bb:cc:dd:ee:ff", down = 500)), null, blockIpv6 = true)
        assertTrue(off.contains("ip6tables -w -t filter -A routify6 -i 'wlan1' -j DROP"))
        assertTrue(off.contains("ip6tables -w -t filter -A routify6 -o 'wlan1' -j DROP"))
        val on = LimitsEnforcer.buildShaping(
            listOf(plan("192.168.49.24", "aa:bb:cc:dd:ee:ff", down = 500)), null, blockIpv6 = false)
        assertFalse("with nothing enforced the clients keep their IPv6", on.contains("routify6 -i"))
        assertTrue("the stop is always taken away first", on.contains("-X routify6"))
    }

    @Test
    fun writeTheScriptsTheEmulatorMeasurementApplies() {
        // The CI measurement applies exactly what the app would run on a phone, so the speed it reports is the speed
        // this generator produces, not a copy of it. In the upload script the "client" is the runner: what it sends comes
        // in on the emulator's interface, just as a hotspot client's upload does.
        val dir = java.io.File("build/shaper").apply { mkdirs() }
        java.io.File(dir, "down.sh").writeText(LimitsEnforcer.buildRebuild(
            listOf(plan("10.0.2.2", "aa:bb:cc:dd:ee:ff", dev = "eth0", down = 500)), null))
        java.io.File(dir, "up.sh").writeText(LimitsEnforcer.buildRebuild(
            listOf(plan("10.0.2.2", "aa:bb:cc:dd:ee:ff", dev = "eth0", up = 500)), null))
    }
}
