import Foundation

/// vyshgorod.in.ua and alerts.energy were already requested within the last hour.
struct PagesResting: Error {}

/// Kyiv city and Dnipro use the public YASNO API. Kyiv oblast uses the DTEK ajax schedule.
/// If that call fails, oblast still tries vyshgorod.in.ua/svitlo and then alerts.energy.
/// Those two pages are requested at most once an hour. A rate-limit on DTEK or YASNO does not fall through.
enum ScheduleLoad {
    private static let quietLock = NSLock()
    private static var dtekQuietUntilMs: Int64 = 0
    private static var yasnoQuietUntilMs: Int64 = 0

    static func load(region: String = Regions.kyivOblast, operatorId: String = "") async throws -> ParsedPage {
        let now = ScheduleMath.millis(Date())
        let slug = Regions.normalize(region)
        let household = operatorId.isEmpty || operatorId == AlertsEnergy.kyivOblastDtek
        if let direct = try await direct(slug: slug, operatorId: operatorId, household: household, now: now) {
            return direct
        }
        return try await html(slug: slug, operatorId: operatorId, household: household, now: now)
    }

    private static func html(slug: String, operatorId: String, household: Bool, now: Int64) async throws -> ParsedPage {
        var attempted = false
        do {
            if slug == Regions.kyivOblast && household && PageGap.tryAcquire(PageGap.vyshgorod, at: now) {
                attempted = true
                if let body = try await tolerate({ try await SvitloClient.fetchPage() }) {
                    var page = SvitloParser.parse(html: body)
                    if !page.days.isEmpty {
                        page.region = slug
                        page.operatorId = AlertsEnergy.kyivOblastDtek
                        return page
                    }
                }
            }
            if PageGap.tryAcquire(PageGap.alerts(slug), at: now) {
                attempted = true
                if let body = try await tolerate({ try await SvitloClient.fetchAlerts(region: slug) }) {
                    var page = AlertsEnergy.parse(html: body, operatorId: operatorId)
                    if !page.days.isEmpty {
                        page.region = slug
                        return page
                    }
                }
            }
        } catch is RateLimited {
            throw SvitloError.message(Copy.tooMany())
        }
        if !attempted { throw PagesResting() }
        let message = slug == Regions.kyivOblast && household ? Copy.bothSitesFailed() : Copy.alertsFailed()
        throw SvitloError.message(message)
    }

    /// A published direct chart, or nil when the older pages should be tried. A quiet clock does not fall through.
    private static func direct(slug: String, operatorId: String, household: Bool, now: Int64) async throws -> ParsedPage? {
        let fromDtek = slug == Regions.kyivOblast && household
        let fromYasno = Yasno.covers(slug)
        if !fromDtek && !fromYasno { return nil }
        if fromDtek && now < dtekQuiet() { throw SvitloError.message(Copy.tooMany()) }
        if fromYasno && now < yasnoQuiet() { throw SvitloError.message(Copy.tooMany()) }
        do {
            let page: ParsedPage?
            if fromDtek {
                let json = try await AddressDirectory.shared.oblastSchedule()
                page = DtekSchedule.parse(json)
            } else {
                page = try await Yasno.load(region: slug, operatorId: operatorId)
            }
            if var page, !page.days.isEmpty {
                page.region = slug
                return page
            }
        } catch let rate as RateLimited {
            let until = now + rate.waitMs
            if fromDtek { setQuiet(dtek: until) } else { setQuiet(yasno: until) }
            throw SvitloError.message(Copy.tooMany())
        } catch {
        }
        return nil
    }

    private static func tolerate(_ block: () async throws -> String) async throws -> String? {
        do {
            return try await block()
        } catch let rate as RateLimited {
            throw rate
        } catch {
            return nil
        }
    }

    private static func dtekQuiet() -> Int64 {
        quietLock.lock()
        defer { quietLock.unlock() }
        return dtekQuietUntilMs
    }

    private static func yasnoQuiet() -> Int64 {
        quietLock.lock()
        defer { quietLock.unlock() }
        return yasnoQuietUntilMs
    }

    private static func setQuiet(dtek: Int64? = nil, yasno: Int64? = nil) {
        quietLock.lock()
        if let dtek { dtekQuietUntilMs = dtek }
        if let yasno { yasnoQuietUntilMs = yasno }
        quietLock.unlock()
    }
}
