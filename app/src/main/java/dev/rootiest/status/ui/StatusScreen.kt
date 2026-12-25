package dev.rootiest.status.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberTooltipState
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.rootiest.status.R
import dev.rootiest.status.StatusUiState
import dev.rootiest.status.data.ServiceCard
import dev.rootiest.status.data.cards
import dev.rootiest.status.data.Event
import dev.rootiest.status.data.HostView
import dev.rootiest.status.data.LINK_HOST
import dev.rootiest.status.data.Span
import dev.rootiest.status.data.heading
import dev.rootiest.status.data.page
import dev.rootiest.status.data.recentMessages
import dev.rootiest.status.data.ServiceView
import dev.rootiest.status.data.ServiceListMode
import dev.rootiest.status.data.StatusView
import dev.rootiest.status.data.arranged
import dev.rootiest.status.ui.theme.palette
import dev.rootiest.status.ui.theme.toneOf
import java.time.Instant
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.CachePolicy
import coil3.request.ImageRequest

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StatusScreen(
    state: StatusUiState,
    listMode: ServiceListMode,
    onRefresh: () -> Unit,
    onOpenService: (group: String, name: String) -> Unit,
    onSignIn: () -> Unit,
    onSignOut: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenSupport: () -> Unit = {},
    onOpenAccount: () -> Unit = {},
    onOpenHistory: (() -> Unit)? = null,
    onOpenPage: (link: String) -> Unit = {}, // a message's page
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Rootiest Status") },
                actions = {
                    if (onOpenHistory != null) {
                        IconButton(onClick = onOpenHistory) { Icon(painterResource(R.drawable.ic_tabler_history), contentDescription = "History") }
                    }
                    AccountMenu(state.signedInAs, state.picture, onSignIn, onSignOut, onOpenSettings, onOpenSupport, onOpenAccount)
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
            when {
                view != null -> StatusList(view, state.viewFor, listMode, state.error, onOpenService, onOpenPage)
                state.loading -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
                else -> ErrorList(state.error ?: "No data")
            }
        }
    }
}

// The account and settings menu: under the signed-in person's picture, or under an account icon when nobody is. Signed
// in, it starts with their name, which opens their account on RootiestID.
@Composable
private fun AccountMenu(
    name: String?,
    picture: String?,
    onSignIn: () -> Unit,
    onSignOut: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenSupport: () -> Unit,
    onOpenAccount: () -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            if (name != null) {
                Avatar(name, picture, Modifier.semantics { contentDescription = "Account and settings, signed in as $name" })
            } else {
                Icon(painterResource(R.drawable.ic_account_circle), contentDescription = "Account and settings")
            }
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            if (name != null) {
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(name, fontWeight = FontWeight.SemiBold)
                            Text("RootiestID account", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    },
                    onClick = { open = false; onOpenAccount() },
                )
                HorizontalDivider()
            }
            DropdownMenuItem(text = { Text("Settings") }, onClick = { open = false; onOpenSettings() })
            DropdownMenuItem(text = { Text("Support") }, onClick = { open = false; onOpenSupport() })
            HorizontalDivider()
            if (name != null) {
                DropdownMenuItem(text = { Text("Sign out") }, onClick = { open = false; onSignOut() })
            } else {
                DropdownMenuItem(text = { Text("Sign in") }, onClick = { open = false; onSignIn() })
            }
        }
    }
}

// The person's RootiestID picture in a circle, as on the status page; their initial until it loads, or when they have none or
// it cannot load. Kept in memory only, not on disk: a picture changed on RootiestID keeps its address, so a copy on disk
// would never be replaced. Each start of the app fetches it again.
@Composable
private fun Avatar(name: String, picture: String?, modifier: Modifier = Modifier) {
    var loaded by remember(picture) { mutableStateOf(false) }
    Box(modifier.size(32.dp).clip(CircleShape).background(palette.Surface1), contentAlignment = Alignment.Center) {
        if (!loaded) Text(initialOf(name), color = palette.Text, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
        if (picture != null) {
            AsyncImage(
                model = ImageRequest.Builder(LocalPlatformContext.current).data(picture).diskCachePolicy(CachePolicy.DISABLED).build(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                onSuccess = { loaded = true },
                modifier = Modifier.matchParentSize(),
            )
        }
    }
}

// The first letter of a name, upper-cased, as the status page's avatar; "?" for no name.
internal fun initialOf(name: String): String =
    name.trim().takeIf { it.isNotEmpty() }?.let { String(Character.toChars(it.codePointAt(0))).uppercase() } ?: "?"

// The headline sits above the list and never scrolls; inside the list each section's title sticks until the next
// section's title pushes it off. (Sticky headers all stick to the list's top edge, so the headline cannot be one.)
// Signing in or out starts the list over at the top: otherwise it keeps its place on the first section it showed, and
// the Servers section that signing in adds above it opens scrolled out of sight.
@Composable
private fun StatusList(
    full: StatusView,
    viewer: String?,
    listMode: ServiceListMode,
    error: String?,
    onOpenService: (String, String) -> Unit,
    onOpenPage: (String) -> Unit,
) {
    val view = full.arranged(listMode)
    val listState = key(viewer) { rememberLazyListState() }
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp)) { Headline(view) }
        LazyColumn(state = listState, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp), modifier = Modifier.fillMaxSize()) {
            // The list keeps its place on the item at its top, so anything that appears above that item would land out of sight. With this one always first, a list at the
            // top stays at the top and shows what arrived, and one scrolled further down is left where it is. It needs a height: the list skips an empty first item.
            item(key = "top") { Spacer(Modifier.height(1.dp)) }
            if (error != null) item { Box(Modifier.padding(top = 12.dp)) { ErrorBanner("Refresh failed: $error") } }
            // problems only, with none: say so rather than show an empty list
            if (view.Groups.isEmpty() && view.Hosts.isNullOrEmpty() && full.Groups.isNotEmpty()) item {
                Text(
                    "Nothing is down. Settings > Service list shows every service again.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 16.dp),
                )
            }
            // the newest message above the status, the older ones after it
            val messages = full.recentMessages()
            messages.firstOrNull()?.let { latest ->
                stickyHeader(key = "latest-message") { SectionHeader("Latest message") }
                item(key = "message:" + latest.Ref) { MessageRow(latest, onOpenPage) }
            }
            view.Hosts?.takeIf { it.isNotEmpty() }?.let { hosts ->
                stickyHeader(key = "servers") { SectionHeader("Servers") }
                items(hosts, key = { "host:" + it.Name }) { Box(Modifier.padding(bottom = 8.dp)) { HostRow(it) } }
            }
            view.Groups.forEach { group ->
                stickyHeader(key = "group:" + group.Name) { SectionHeader(group.Name) }
                val cards = group.cards()
                itemsIndexed(cards, key = { _, c -> "service:" + group.Name + "/" + c.service.Name }) { i, card ->
                    // the group's rows together look like one card: round only its first and last corners
                    val first = i == 0
                    val last = i == cards.lastIndex
                    val corner = 12.dp
                    Box(
                        Modifier.fillMaxWidth()
                            .background(
                                palette.Mantle,
                                RoundedCornerShape(
                                    topStart = if (first) corner else 0.dp, topEnd = if (first) corner else 0.dp,
                                    bottomStart = if (last) corner else 0.dp, bottomEnd = if (last) corner else 0.dp,
                                ),
                            )
                            .padding(start = 4.dp, end = 4.dp, top = if (first) 4.dp else 0.dp, bottom = if (last) 4.dp else 0.dp),
                    ) { ServiceRow(card) { onOpenService(group.Name, it) } }
                }
            }
            messages.drop(1).takeIf { it.isNotEmpty() }?.let { earlier ->
                stickyHeader(key = "earlier-messages") { SectionHeader("Earlier messages") }
                items(earlier, key = { "message:" + it.Ref }) { Box(Modifier.padding(bottom = 8.dp)) { MessageRow(it, onOpenPage) } }
            }
        }
    }
}

// A message someone wrote: its title (its severity without one, which the dot says too), when, the text, and for staff who it is for. One with a page the app
// may open (a deploy waiting for an approval) says so in its last line, and a tap anywhere on it opens the page. The line names only the site: the rest of
// the address is what lets someone see the page.
@Composable
private fun MessageRow(message: Event, onOpenPage: (String) -> Unit) {
    val color = when (message.Severity) {
        "critical" -> palette.Red
        "warn" -> palette.Yellow
        "notice" -> palette.Blue
        else -> palette.Overlay0
    }
    val page = message.page
    val shape = RoundedCornerShape(12.dp)
    Column(
        Modifier.fillMaxWidth().background(palette.Mantle, shape)
            .then(if (page != null) Modifier.clip(shape).clickable(onClickLabel = "Open the page", role = Role.Button) { onOpenPage(page) } else Modifier)
            .padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Dot(color)
            Spacer(Modifier.width(8.dp))
            Text(message.heading, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            if (message.Title.isBlank()) MessageTime(message)
        }
        // beside a title, which can be long, the time would leave it half the width
        if (message.Title.isNotBlank()) MessageTime(message)
        Text(message.Detail, modifier = Modifier.padding(top = 4.dp))
        if (message.Audience.isNotEmpty()) {
            Text("For " + message.Audience.joinToString(", "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
        }
        if (page != null) {
            Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Open $LINK_HOST", color = palette.Blue)
                Spacer(Modifier.width(6.dp))
                Icon(painterResource(R.drawable.ic_tabler_external_link), contentDescription = null, Modifier.size(18.dp), tint = palette.Blue)
            }
        }
    }
}

@Composable
private fun MessageTime(message: Event) =
    Text(LocalTimeFormat.current.format(message.At, Instant.now()), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

// A list, not a plain Box, so pull-to-refresh still works after a failed first load.
@Composable
internal fun ErrorList(message: String) {
    LazyColumn(contentPadding = PaddingValues(16.dp), modifier = Modifier.fillMaxSize()) {
        item { ErrorBanner("Could not load status: $message\nPull down to try again.") }
    }
}

@Composable
private fun Headline(view: StatusView) {
    Card(colors = CardDefaults.cardColors(containerColor = toneOf(view.Level))) {
        Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                view.Headline,
                color = palette.Base,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
            if (view.Failover) Text("Failover active", color = palette.Base)
        }
    }
}

@Composable
private fun HostRow(host: HostView) {
    Card(colors = CardDefaults.cardColors(containerColor = palette.Mantle)) {
        Column(Modifier.fillMaxWidth().padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // the server's icon with its state as the dot, as the page shows it (the page plays the animated one)
                ServiceIcon(host.Icon, host.State, behind = palette.Mantle)
                Spacer(Modifier.width(10.dp))
                Text(host.Name, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.weight(1f))
                // in its dot's color, as the status page colors it
                Text(host.State, color = toneOf(host.State))
            }
            // its vitals, internet line and (staff) IP and boot time, figures in bold; an older hub sends them only as plain lines
            HostLine(host.VitalsRich, host.Vitals)
            HostLine(host.NetRich, host.Net)
            if (host.NetDetailRich.isNotEmpty()) host.NetDetailRich.forEach { HostLine(it, "") } else HostLine(emptyList(), host.NetDetail)
            HostNote(host)
        }
    }
}

// One of the lines under a server: rich when the hub marked its figures, else the plain line; nothing when both are empty.
@Composable
private fun HostLine(rich: List<Span>, plain: String) {
    val text = if (rich.isNotEmpty()) rich.annotated() else AnnotatedString(plain)
    if (text.isNotEmpty()) Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

// The server's note. Its location ("MO") is a tap target whose tooltip says where it is, as on the status page; a hub too old to
// send the place gets the note as it is.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HostNote(host: HostView) {
    val style = MaterialTheme.typography.bodySmall
    if (host.Location.isEmpty() || host.Place.isEmpty()) {
        if (host.Note.isNotEmpty()) Text(host.Note, style = style)
        return
    }
    val tip = rememberTooltipState(isPersistent = true) // stays until a tap elsewhere: a place takes a moment to read
    val scope = rememberCoroutineScope()
    val underline = MaterialTheme.colorScheme.onSurfaceVariant
    Row(verticalAlignment = Alignment.CenterVertically) {
        TooltipBox(
            positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
            tooltip = { PlainTooltip { Text(host.Place) } },
            state = tip,
        ) {
            Text(
                host.Location,
                style = style,
                fontWeight = FontWeight.Bold, // as the page sets it
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .clickable(onClickLabel = "Show where it is") { scope.launch { tip.show() } }
                    .padding(vertical = 4.dp)
                    .dottedUnderline(underline)
                    .semantics { contentDescription = host.Place },
            )
        }
        val rest = host.noteRest
        if (rest.isNotEmpty()) Text(" · $rest", style = style)
    }
}

// A dotted line under the content, the page's mark for "tap or hover for more".
private fun Modifier.dottedUnderline(color: Color) = drawBehind {
    val y = size.height - 0.5.dp.toPx()
    drawLine(
        color,
        Offset(0f, y),
        Offset(size.width, y),
        strokeWidth = 1.dp.toPx(),
        pathEffect = PathEffect.dashPathEffect(floatArrayOf(1.5.dp.toPx(), 1.5.dp.toPx())),
    )
}

// A service's row, and inside it each service shown in its card (a part), as on the status page. The icon's dot says the worst state
// among them; a part that is worse off is named beside the uptime. Each part opens its own screen.
@Composable
private fun ServiceRow(card: ServiceCard, onOpen: (String) -> Unit) {
    val service = card.service
    Column(Modifier.clip(RoundedCornerShape(8.dp)).clickable { onOpen(service.Name) }.padding(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ServiceIcon(service.Icon, card.shownState, behind = palette.Mantle)
            Spacer(Modifier.width(12.dp))
            Text(service.Name, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.weight(1f))
            val worse = card.worsePart
            if (worse != null) {
                Text(card.stateText, style = MaterialTheme.typography.bodySmall, color = toneOf(worse.shownState))
            } else {
                Text(service.uptimeLine.annotated(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        ServiceLines(service)
        Spacer(Modifier.height(6.dp))
        UptimeBar(service.Bar)
        card.parts.forEach { part -> PartRow(part, cardIcon = service.Icon) { onOpen(part.Name) } }
    }
}

// A service inside another's card: its own icon when it differs from the card's, else a dot; its name, note and state; a thinner
// uptime strip; and its lines.
@Composable
private fun PartRow(part: ServiceView, cardIcon: String, onClick: () -> Unit) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.padding(top = 10.dp).fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick).padding(start = 8.dp, top = 4.dp, bottom = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (part.Icon.isNotEmpty() && part.Icon != cardIcon) {
                ServiceIcon(part.Icon, part.shownState, behind = palette.Mantle, size = 24.dp)
            } else {
                Dot(toneOf(part.shownState))
            }
            Spacer(Modifier.width(8.dp))
            Text(part.Name, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.weight(1f))
            Text(
                if (part.Planned) "planned downtime" else part.shownState,
                style = MaterialTheme.typography.bodySmall,
                color = if (part.Planned) palette.Yellow else toneOf(part.shownState),
            )
        }
        if (part.Uptime.isNotEmpty()) Text(part.uptimeLine.annotated(), style = MaterialTheme.typography.bodySmall, color = muted)
        ServiceLines(part)
        Spacer(Modifier.height(4.dp))
        UptimeBar(part.Bar, height = 8.dp)
    }
}
