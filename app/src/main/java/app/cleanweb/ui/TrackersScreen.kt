package app.cleanweb.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import android.text.format.DateUtils
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import app.cleanweb.R
import app.cleanweb.data.LogEntry
import app.cleanweb.data.QueryStatus
import app.cleanweb.tracker.AppStat
import app.cleanweb.tracker.CompanyStat
import app.cleanweb.tracker.TrackerCategory
import java.text.NumberFormat

private enum class TrkTab { COMPANIES, APPS }

/** "Who is tracking you": companies that collect data, per app, and how much was blocked. */
@Composable
fun TrackersScreen(vm: MainViewModel, modifier: Modifier) {
    val c = Cw.colors
    var days by remember { mutableIntStateOf(1) }
    var tab by remember { mutableStateOf(TrkTab.COMPANIES) }
    var expanded by remember { mutableStateOf<String?>(null) }
    val report by vm.trackers.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val home by vm.homeStats.collectAsStateWithLifecycle()
    val nf = remember { NumberFormat.getIntegerInstance() }
    LaunchedEffect(days, home.today.total) { vm.loadTrackers(days) }

    LazyColumn(modifier.fillMaxSize()) {
        item {
            Row(Modifier.padding(horizontal = 20.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                NeuChip(days == 1, stringResource(R.string.trk_today)) { days = 1 }
                NeuChip(days == 7, stringResource(R.string.trk_week)) { days = 7 }
            }
        }
        if (!settings.logEnabled) {
            item { AlertCard(stringResource(R.string.trk_log_off_title), stringResource(R.string.trk_log_off_body), null, {}) }
        }
        val r = report
        if (r == null) return@LazyColumn

        // Summary
        item {
            NeuCard(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp), radius = 36.dp, padding = 24.dp) {
                Text(stringResource(R.string.trk_summary_label).uppercase(), style = MaterialTheme.typography.labelLarge, color = c.textMuted)
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(nf.format(r.companies.size), style = MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.Bold), color = c.text)
                    Spacer(Modifier.width(10.dp))
                    Text(stringResource(R.string.trk_companies_word), style = MaterialTheme.typography.titleMedium, color = c.textMuted, modifier = Modifier.padding(bottom = 6.dp))
                }
                Text(
                    stringResource(R.string.trk_summary, nf.format(r.requests), r.apps.size),
                    style = MaterialTheme.typography.bodyMedium, color = c.textMuted,
                )
                Spacer(Modifier.height(16.dp))
                val share = if (r.requests == 0) 0f else r.blocked.toFloat() / r.requests
                Box(Modifier.fillMaxWidth().height(10.dp).background(c.track, CircleShape)) {
                    Box(Modifier.fillMaxWidth(share).height(10.dp).background(c.accentHorizontal, CircleShape))
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.trk_blocked_share, (share * 100).toInt(), nf.format(r.blocked)),
                    style = MaterialTheme.typography.bodySmall, color = c.text,
                )
            }
        }
        if (r.companies.isEmpty()) {
            item {
                NeuCard(Modifier.fillMaxWidth().padding(20.dp)) {
                    Text(stringResource(R.string.trk_empty), color = c.textMuted, style = MaterialTheme.typography.bodyMedium)
                }
            }
            return@LazyColumn
        }
        item {
            Row(Modifier.padding(horizontal = 20.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                NeuChip(tab == TrkTab.COMPANIES, stringResource(R.string.trk_tab_companies)) { tab = TrkTab.COMPANIES; expanded = null }
                NeuChip(tab == TrkTab.APPS, stringResource(R.string.trk_tab_apps)) { tab = TrkTab.APPS; expanded = null }
            }
        }
        if (tab == TrkTab.COMPANIES) {
            items(r.companies, key = { "c" + it.company }) { co ->
                CompanyCard(
                    co, expanded == co.company, nf,
                    onToggle = { expanded = if (expanded == co.company) null else co.company },
                    loadEvents = { vm.trackerEvents(it) },
                    neededByApps = { vm.trackerDb.isNeededByApps(it) },
                )
            }
        } else {
            items(r.apps, key = { "a" + it.app }) { app ->
                AppCard(app, expanded == app.app, nf) { expanded = if (expanded == app.app) null else app.app }
            }
        }
        item { Spacer(Modifier.height(28.dp)) }
    }
}

@Composable
internal fun CompanyCard(
    co: CompanyStat,
    open: Boolean,
    nf: NumberFormat,
    onToggle: () -> Unit,
    loadEvents: suspend (List<String>) -> List<LogEntry> = { emptyList() },
    neededByApps: (String) -> Boolean = { false },
) {
    val c = Cw.colors
    val ctx = LocalContext.current
    val cats = categoryNames()
    val country = countryName(co.country)
    NeuCard(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp), radius = 24.dp, padding = 14.dp) {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(onClick = onToggle), verticalAlignment = Alignment.CenterVertically) {
            Avatar(co.company)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(co.company, color = c.text, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(co.categories.joinToString(" · ") { cats.getValue(it) }, country).joinToString(" · "),
                    color = c.textMuted, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(6.dp))
                BlockBar(co.blocked, co.requests)
                Text(
                    stringResource(R.string.trk_company_line, nf.format(co.requests), co.apps.size, nf.format(co.blocked)) +
                        " · " + stringResource(R.string.trk_last, when_(ctx, co.lastSeen)),
                    color = c.textMuted, style = MaterialTheme.typography.bodySmall, maxLines = 2,
                )
            }
            Icon(if (open) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown, null, tint = c.textMuted)
        }
        AnimatedVisibility(open) {
            Column(Modifier.padding(top = 14.dp)) {
                // Where
                Label(stringResource(R.string.trk_where))
                Text(
                    if (country != null) stringResource(R.string.trk_where_line, co.company, country) else co.company,
                    color = c.text, style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(4.dp))
                co.domains.take(10).forEach { (d, n) ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text(d, color = c.text, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (neededByApps(d)) Text(stringResource(R.string.trk_needed), color = c.textMuted, style = MaterialTheme.typography.labelSmall)
                        }
                        Text(nf.format(n), color = c.textMuted, style = MaterialTheme.typography.bodySmall)
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(stringResource(R.string.trk_from_apps, co.apps.take(12).joinToString(", ")), color = c.textMuted, style = MaterialTheme.typography.bodySmall)

                // Why
                Spacer(Modifier.height(14.dp))
                Label(stringResource(R.string.trk_why))
                co.categories.sortedBy { it.ordinal }.forEach { cat ->
                    Text(
                        cats.getValue(cat) + ": " + stringResource(categoryWhy(cat)),
                        color = c.text, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(bottom = 6.dp),
                    )
                }

                // When
                Spacer(Modifier.height(8.dp))
                Label(stringResource(R.string.trk_when))
                Text(
                    stringResource(R.string.trk_first_last, when_(ctx, co.firstSeen), when_(ctx, co.lastSeen)),
                    color = c.text, style = MaterialTheme.typography.bodySmall,
                )
                var events by remember(co.company) { mutableStateOf<List<LogEntry>?>(null) }
                LaunchedEffect(co.company) { events = loadEvents(co.domains.map { it.first }) }
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.trk_recent), color = c.textMuted, style = MaterialTheme.typography.labelMedium)
                val list = events
                if (list == null || list.isEmpty()) {
                    Text(if (list == null) "…" else "—", color = c.textMuted)
                } else {
                    list.forEach { e ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier.size(8.dp).background(if (e.status == QueryStatus.BLOCKED) c.accentEnd else c.warning, CircleShape),
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    listOfNotNull(when_(ctx, e.time), e.app).joinToString(" · "),
                                    color = c.text, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                                Text(e.domain, color = c.textMuted, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Text(
                                stringResource(if (e.status == QueryStatus.BLOCKED) R.string.trk_ev_blocked else R.string.trk_ev_passed),
                                color = if (e.status == QueryStatus.BLOCKED) c.accentEnd else c.warning,
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** "14:32" for today, "5 Dec, 14:32" for earlier days. */
private fun when_(ctx: android.content.Context, t: Long): String {
    if (t <= 0) return "—"
    val today = DateUtils.isToday(t)
    val flags = DateUtils.FORMAT_SHOW_TIME or (if (today) 0 else DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH)
    return DateUtils.formatDateTime(ctx, t, flags)
}

/** Country name in the phone's language, or null when unknown. */
@Composable
private fun countryName(code: String): String? =
    if (code.isBlank()) null else java.util.Locale("", code).getDisplayCountry(LocalConfiguration.current.locales[0]).ifBlank { null }

private fun categoryWhy(cat: TrackerCategory): Int = when (cat) {
    TrackerCategory.ADS -> R.string.trk_why_ads
    TrackerCategory.ANALYTICS -> R.string.trk_why_analytics
    TrackerCategory.SOCIAL -> R.string.trk_why_social
    TrackerCategory.ATTRIBUTION -> R.string.trk_why_attribution
    TrackerCategory.CRASH -> R.string.trk_why_crash
}

@Composable
internal fun AppCard(app: AppStat, open: Boolean, nf: NumberFormat, onToggle: () -> Unit) {
    val c = Cw.colors
    val cats = categoryNames()
    NeuCard(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp), radius = 24.dp, padding = 14.dp) {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(onClick = onToggle), verticalAlignment = Alignment.CenterVertically) {
            Avatar(app.app)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(app.app, color = c.text, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    stringResource(R.string.trk_app_line, app.companies.size, nf.format(app.requests)) +
                        " · " + stringResource(R.string.trk_last, when_(LocalContext.current, app.lastSeen)),
                    color = c.textMuted, style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(6.dp))
                BlockBar(app.blocked, app.requests)
            }
            Icon(if (open) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown, null, tint = c.textMuted)
        }
        AnimatedVisibility(open) {
            Column(Modifier.padding(top = 12.dp)) {
                app.companies.forEach { co ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(co.company, color = c.text, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                            Text(
                                listOfNotNull(co.categories.joinToString(" · ") { cats.getValue(it) }, countryName(co.country)).joinToString(" · "),
                                color = c.textMuted, style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        Text(
                            stringResource(R.string.trk_blocked_of, nf.format(co.blocked), nf.format(co.requests)),
                            color = if (co.allowed == 0) c.allowed else c.textMuted,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }
    }
}

/** Thin bar: blocked share in the accent gradient, the rest in the warning colour. */
@Composable
private fun BlockBar(blocked: Int, total: Int) {
    val c = Cw.colors
    val share = if (total == 0) 0f else blocked.toFloat() / total
    Box(Modifier.fillMaxWidth().height(6.dp).background(if (share < 1f) c.warning.copy(alpha = 0.45f) else c.track, CircleShape)) {
        Box(Modifier.fillMaxWidth(share).height(6.dp).background(c.accentHorizontal, CircleShape))
    }
}

@Composable
private fun Avatar(name: String) {
    val c = Cw.colors
    // Stable colour per name so each company keeps its look.
    val hues = listOf(c.accentStart to c.accentEnd, Color(0xFFF7971E) to Color(0xFFE5484D), Color(0xFF11998E) to Color(0xFF38EF7D), Color(0xFF8E2DE2) to Color(0xFF4A00E0))
    val (a, b) = hues[(name.hashCode() and 0x7fffffff) % hues.size]
    Box(Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(Brush.linearGradient(listOf(a, b))), contentAlignment = Alignment.Center) {
        Text(name.take(1).uppercase(), color = Color.White, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun Label(text: String) =
    Text(text.uppercase(), color = Cw.colors.textMuted, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(bottom = 4.dp))

/** Category names, read once per composition (the lists below join them in plain lambdas). */
@Composable
private fun categoryNames(): Map<TrackerCategory, String> = TrackerCategory.entries.associateWith { categoryName(it) }

@Composable
private fun categoryName(cat: TrackerCategory): String = stringResource(
    when (cat) {
        TrackerCategory.ADS -> R.string.trk_cat_ads
        TrackerCategory.ANALYTICS -> R.string.trk_cat_analytics
        TrackerCategory.SOCIAL -> R.string.trk_cat_social
        TrackerCategory.ATTRIBUTION -> R.string.trk_cat_attribution
        TrackerCategory.CRASH -> R.string.trk_cat_crash
    },
)
