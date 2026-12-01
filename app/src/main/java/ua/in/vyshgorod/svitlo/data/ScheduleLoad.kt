package ua.`in`.vyshgorod.svitlo.data

import java.io.File

/** vyshgorod.in.ua and alerts.energy were already requested within the last hour. */
class PagesResting : RuntimeException()

/**
 * Kyiv city and Dnipro use the public YASNO API. Kyiv oblast uses the DTEK ajax schedule.
 * If that call fails, oblast still tries vyshgorod.in.ua/svitlo and then alerts.energy.
 * Those two pages are requested at most once an hour. A rate-limit on DTEK or YASNO does not fall through.
 */
object ScheduleLoad {
    @Volatile private var dtekQuietUntilMs = 0L
    @Volatile private var yasnoQuietUntilMs = 0L

    fun load(
        region: String,
        operatorId: String = "",
        streetCache: File? = null,
    ): ParsedPage {
        val now = System.currentTimeMillis()
        val slug = Regions.normalize(region)
        val household = operatorId.isBlank() || operatorId == AlertsEnergy.KYIV_OBLAST_DTEK
        val direct = direct(slug, operatorId, household, streetCache, now)
        if (direct != null) return direct
        return html(slug, operatorId, household, streetCache?.parentFile, now)
    }

    private fun html(
        slug: String,
        operatorId: String,
        household: Boolean,
        directory: File?,
        now: Long,
    ): ParsedPage {
        var attempted = false
        try {
            if (slug == Regions.KYIV_OBLAST && household && PageGap.tryAcquire(directory, PageGap.VYSHGOROD, now)) {
                attempted = true
                val primary = tolerate { SvitloParser.parse(SvitloClient.fetchPage()) }
                if (primary != null && primary.days.isNotEmpty()) {
                    return primary.copy(region = slug, operatorId = AlertsEnergy.KYIV_OBLAST_DTEK)
                }
            }
            if (PageGap.tryAcquire(directory, PageGap.alerts(slug), now)) {
                attempted = true
                val alternate = tolerate { AlertsEnergy.parse(SvitloClient.fetchAlerts(slug), operatorId) }
                if (alternate != null && alternate.days.isNotEmpty()) return alternate.copy(region = slug)
            }
        } catch (_: RateLimited) {
            error(L10n.tooMany())
        }
        if (!attempted) throw PagesResting()
        error(if (slug == Regions.KYIV_OBLAST && household) L10n.bothSitesFailed() else L10n.alertsFailed())
    }

    /** A published direct chart, or null when the older pages should be tried. A quiet clock does not fall through. */
    private fun direct(
        slug: String,
        operatorId: String,
        household: Boolean,
        streetCache: File?,
        now: Long,
    ): ParsedPage? {
        val fromDtek = slug == Regions.KYIV_OBLAST && household
        val fromYasno = Yasno.covers(slug)
        if (!fromDtek && !fromYasno) return null
        if (fromDtek && now < dtekQuietUntilMs) error(L10n.tooMany())
        if (fromYasno && now < yasnoQuietUntilMs) error(L10n.tooMany())
        try {
            val page = if (fromDtek) streetCache?.let { DtekSchedule.load(it) } else Yasno.load(slug, operatorId)
            if (page != null && page.days.isNotEmpty()) return page.copy(region = slug)
        } catch (rate: RateLimited) {
            val until = now + rate.waitMs
            if (fromDtek) dtekQuietUntilMs = until else yasnoQuietUntilMs = until
            error(L10n.tooMany())
        } catch (_: Exception) {
        }
        return null
    }

    private inline fun <T> tolerate(block: () -> T): T? {
        try {
            return block()
        } catch (rate: RateLimited) {
            throw rate
        } catch (_: Exception) {
            return null
        }
    }
}
