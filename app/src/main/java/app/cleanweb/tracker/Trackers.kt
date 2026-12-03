package app.cleanweb.tracker

enum class TrackerCategory { ADS, ANALYTICS, SOCIAL, ATTRIBUTION, CRASH }

/**
 * One tracking domain and who it belongs to. [country] is the company's home country (ISO code, may be empty).
 * [countOnly]: a domain apps also need to work (for example, Facebook login).
 */
data class TrackerDomain(val company: String, val category: TrackerCategory, val country: String, val domain: String, val countOnly: Boolean)

/** Domain → tracker company lookup from the bundled reference (assets/trackers.txt). */
class TrackerDb(lines: Sequence<String>) {
    private val byDomain = HashMap<String, TrackerDomain>()

    init {
        for (raw in lines) {
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("!")) continue
            val parts = line.split('|')
            if (parts.size != 4) continue
            val category = runCatching { TrackerCategory.valueOf(parts[1].trim().uppercase()) }.getOrNull() ?: continue
            val country = parts[2].trim().uppercase()
            for (d in parts[3].split(',')) {
                val t = d.trim().lowercase()
                if (t.isEmpty()) continue
                val countOnly = t.startsWith("~")
                val domain = t.removePrefix("~")
                byDomain.putIfAbsent(domain, TrackerDomain(parts[0].trim(), category, country, domain, countOnly))
            }
        }
    }

    val companies: Set<String> get() = byDomain.values.map { it.company }.toSet()

    /** The tracker entry for [host] or any of its parent domains. */
    fun match(host: String): TrackerDomain? {
        var d = host.lowercase()
        while (true) {
            byDomain[d]?.let { return it }
            val dot = d.indexOf('.')
            if (dot < 0) return null
            d = d.substring(dot + 1)
        }
    }

    /** Domains that apps need to work: shown with a note in the report. */
    fun isNeededByApps(domain: String): Boolean = match(domain)?.countOnly == true
}

/** One row of the query log grouped by app and domain, with the first and last time it was seen. */
data class AppDomainCount(
    val app: String?,
    val domain: String,
    val blocked: Int,
    val allowed: Int,
    val first: Long = 0,
    val last: Long = 0,
)

data class CompanyStat(
    val company: String,
    val country: String,
    val categories: Set<TrackerCategory>,
    val requests: Int,
    val blocked: Int,
    val apps: List<String>,
    /** Domains seen, with request counts, most used first. */
    val domains: List<Pair<String, Int>>,
    /** First and last contact in the period (epoch ms). */
    val firstSeen: Long = 0,
    val lastSeen: Long = 0,
) {
    val allowed: Int get() = requests - blocked
}

data class AppStat(val app: String, val requests: Int, val blocked: Int, val companies: List<CompanyStat>, val lastSeen: Long = 0)

data class TrackerReport(val companies: List<CompanyStat>, val apps: List<AppStat>) {
    val requests: Int get() = companies.sumOf { it.requests }
    val blocked: Int get() = companies.sumOf { it.blocked }
}

object TrackerReports {
    /** Builds the report: which companies each app talks to, how often, and how much was blocked. */
    fun build(rows: List<AppDomainCount>, db: TrackerDb, unknownApp: String): TrackerReport {
        data class Hit(val app: String, val t: TrackerDomain, val domain: String, val blocked: Int, val allowed: Int, val first: Long, val last: Long)
        val hits = rows.mapNotNull { r -> db.match(r.domain)?.let { Hit(r.app ?: unknownApp, it, r.domain, r.blocked, r.allowed, r.first, r.last) } }

        fun companyStats(list: List<Hit>): List<CompanyStat> = list.groupBy { it.t.company }.map { (company, hs) ->
            CompanyStat(
                company = company,
                country = hs.first().t.country,
                categories = hs.map { it.t.category }.toSet(),
                requests = hs.sumOf { it.blocked + it.allowed },
                blocked = hs.sumOf { it.blocked },
                apps = hs.groupBy { it.app }.entries.sortedByDescending { e -> e.value.sumOf { it.blocked + it.allowed } }.map { it.key },
                domains = hs.groupBy { it.domain }.map { (d, x) -> d to x.sumOf { it.blocked + it.allowed } }.sortedByDescending { it.second },
                firstSeen = hs.filter { it.first > 0 }.minOfOrNull { it.first } ?: 0,
                lastSeen = hs.maxOfOrNull { it.last } ?: 0,
            )
        }.sortedByDescending { it.requests }

        val companies = companyStats(hits)
        val apps = hits.groupBy { it.app }.map { (app, hs) ->
            AppStat(app, hs.sumOf { it.blocked + it.allowed }, hs.sumOf { it.blocked }, companyStats(hs), hs.maxOfOrNull { it.last } ?: 0)
        }.sortedWith(compareByDescending<AppStat> { it.companies.size }.thenByDescending { it.requests })
        return TrackerReport(companies, apps)
    }
}
