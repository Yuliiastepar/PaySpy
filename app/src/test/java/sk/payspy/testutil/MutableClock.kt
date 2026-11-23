package sk.payspy.testutil

import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

class MutableClock(
    private var instant: Instant,
    private val zone: ZoneId = ZoneId.of("Europe/Bratislava"),
) : Clock() {
    override fun getZone(): ZoneId = zone
    override fun withZone(zone: ZoneId): Clock = MutableClock(instant, zone)
    override fun instant(): Instant = instant
    fun advanceBy(d: Duration) { instant = instant.plus(d) }
    fun set(i: Instant) { instant = i }
}
