package dev.rootiest.status.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.rootiest.status.R
import dev.rootiest.status.StatusUiState
import dev.rootiest.status.data.BarCell
import dev.rootiest.status.data.Event
import dev.rootiest.status.data.ServiceView
import dev.rootiest.status.data.cardOf
import dev.rootiest.status.data.cardServiceOf
import dev.rootiest.status.data.eventsFor
import dev.rootiest.status.data.service
import dev.rootiest.status.data.summary
import dev.rootiest.status.ui.theme.palette
import dev.rootiest.status.ui.theme.toneOf
import java.time.Instant

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ServiceScreen(
    state: StatusUiState,
    group: String,
    name: String,
    muted: Boolean,
    onMute: (Boolean) -> Unit,
    onRefresh: () -> Unit,
    onBack: () -> Unit,
    onOpenService: (String) -> Unit = {}, // another service in the same group, by name: a part of this one's card, or the card it is in
    onOpenHistory: ((String) -> Unit)? = null, // its history, by catalog id; none from a hub too old to give the id
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(name) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = "Back") }
                },
                // the same setting as its switch in Settings > Services to notify about
                actions = {
                    val id = state.view?.service(group, name)?.ID.orEmpty()
                    if (onOpenHistory != null && id.isNotEmpty()) {
                        IconButton(onClick = { onOpenHistory(id) }) {
                            Icon(painterResource(R.drawable.ic_tabler_history), contentDescription = "History of $name")
                        }
                    }
                    IconButton(onClick = { onMute(!muted) }) {
                        Icon(
                            painterResource(if (muted) R.drawable.ic_notifications_off else R.drawable.ic_notifications),
                            contentDescription = if (muted) "Muted: notify about $name" else "Notifying: mute $name",
                        )
                    }
                },
            )
        },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = state.loading && state.view != null,
            onRefresh = onRefresh,
            modifier = Modifier.fillMaxSize().padding(padding),
        ) {
            val view = state.view
            val service = view?.service(group, name)
            when {
                service != null -> ServiceDetailList(
                    service,
                    parts = view.Groups.firstOrNull { it.Name == group }?.cardOf(name)?.takeIf { it.service.Name == name }?.parts.orEmpty(),
                    cardService = view.cardServiceOf(service),
                    events = view.eventsFor(name),
                    error = state.error,
                    onOpenService = onOpenService,
                )
                // the service left the catalog since the list was shown, or the app restarted here without data yet
                else -> ErrorList(state.error ?: "$name is not in the current status")
            }
        }
    }
}

// The summary card sits above the list and never scrolls; "Recent changes" sticks until "Daily uptime" pushes it off.
@Composable
private fun ServiceDetailList(
    service: ServiceView,
    parts: List<ServiceView>,
    cardService: ServiceView?,
    events: List<Event>,
    error: String?,
    onOpenService: (String) -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp)) { Summary(service, cardService, onOpenService) }
        LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp), modifier = Modifier.fillMaxSize()) {
            if (error != null) item { Box(Modifier.padding(top = 12.dp)) { ErrorBanner("Refresh failed: $error") } }
            // the services shown inside this one's card, each opening its own screen
            if (parts.isNotEmpty()) {
                stickyHeader(key = "parts") { SectionHeader("In this card") }
                items(parts, key = { "part:" + it.Name }) { part -> Box(Modifier.padding(bottom = 8.dp)) { PartSummary(part) { onOpenService(part.Name) } } }
            }
            stickyHeader(key = "changes") { SectionHeader("Recent changes") }
            if (events.isEmpty()) {
                item { Text("No changes in the recent history.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            } else {
                items(events) { Box(Modifier.padding(bottom = 8.dp)) { EventRow(it) } }
            }
            stickyHeader(key = "days") { SectionHeader("Daily uptime (UTC days)") }
            // newest first, unlike the strip; days before the history began are left out
            items(service.Bar.asReversed().filter { it.Class != "none" }, key = { it.Day }) { cell ->
                DayRow(cell)
            }
        }
    }
}

@Composable
private fun DayRow(cell: BarCell) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Dot(toneOf(cell.Class))
        Spacer(Modifier.width(8.dp))
        Text(cell.Day)
        Spacer(Modifier.weight(1f))
        Text(cell.summary(), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Summary(service: ServiceView, cardService: ServiceView?, onOpenService: (String) -> Unit) {
    val uri = LocalUriHandler.current
    Card(colors = CardDefaults.cardColors(containerColor = palette.Mantle)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ServiceIcon(service.Icon, service.shownState, behind = palette.Mantle, size = 40.dp)
                Spacer(Modifier.width(12.dp))
                Text(service.Name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.weight(1f))
                Text(
                    if (service.Planned) "planned downtime" else service.shownState,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (service.Planned) palette.Yellow else toneOf(service.shownState),
                )
            }
            Text(service.uptimeLine.annotated(), color = MaterialTheme.colorScheme.onSurfaceVariant)
            // a part says whose card it is shown in, and goes there
            cardService?.let { card ->
                Text(
                    "Shown in ${card.Name}'s card",
                    color = palette.Blue,
                    modifier = Modifier.clickable { onOpenService(card.Name) }.padding(vertical = 4.dp),
                )
            }
            if (service.hasLines) Column { ServiceLines(service) }
            // a Direct service is probed by TCP connect: its Host is a name, not a web page
            if (service.Host.isNotEmpty()) {
                if (service.Direct) {
                    Text(service.Host, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    Text(
                        service.Host,
                        color = palette.Blue,
                        modifier = Modifier.clickable { uri.openUri("https://${service.Host}") }.padding(vertical = 4.dp),
                    )
                }
            }
            if (service.Spark.Has) {
                Column {
                    ResponseChart(service.Spark)
                    ResponseLegend(service.Spark)
                }
            }
            if (service.Runs.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(4.dp)) { RunCharts(service.Runs) }
            UptimeBar(service.Bar)
        }
    }
}

// A part of this service's card: its state, its lines, its own response-time chart and any others (Bluetooth's devices), and a thin uptime
// strip. Tapping it opens its screen.
@Composable
private fun PartSummary(part: ServiceView, onClick: () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = palette.Mantle), modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ServiceIcon(part.Icon, part.shownState, behind = palette.Mantle, size = 28.dp)
                Spacer(Modifier.width(10.dp))
                Text(part.Name, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.weight(1f))
                Text(if (part.Planned) "planned downtime" else part.shownState, color = if (part.Planned) palette.Yellow else toneOf(part.shownState))
            }
            if (part.Uptime.isNotEmpty()) Text(part.uptimeLine.annotated(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (part.hasLines) Column { ServiceLines(part) }
            ResponseChart(part.Spark, height = 24.dp)
            RunCharts(part.Runs)
            UptimeBar(part.Bar, height = 8.dp)
        }
    }
}

@Composable
private fun EventRow(event: Event) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Dot(toneOf(event.To))
            Spacer(Modifier.width(8.dp))
            Text("${event.From} → ${event.To}", fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.weight(1f))
            Text(LocalTimeFormat.current.format(event.At, Instant.now()), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (event.Detail.isNotEmpty()) Text(event.Detail, style = MaterialTheme.typography.bodySmall)
        HorizontalDivider(Modifier.padding(top = 8.dp), color = palette.Surface0)
    }
}
