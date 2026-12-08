package dev.rootiest.status.data

// Services shown inside another's card, as the status page draws them (rootiest-hub's joinCards): Webmail in Mail's card, Signal push and
// the MQTT brokers in Notifications'. The hub marks each part with PartOf, its card's ID, only when the viewer sees that service too, and
// still lists the part in its group, so a client that knows nothing of cards shows it as a row of its own.

// One card in a group: a service and the services shown inside it, in the group's order.
data class ServiceCard(val service: ServiceView, val parts: List<ServiceView> = emptyList()) {
    // The part worse off than the card's own service, the worst one first in the group's order when several are; null when none is.
    val worsePart: ServiceView?
        get() {
            var worst: ServiceView? = null
            for (part in parts) {
                val r = rank(part.State)
                if (r > rank(service.State) && r > (worst?.let { rank(it.State) } ?: 0)) worst = part
            }
            return worst
        }

    // What the card's dot says: the worst state among its services, as the page's pill and dot.
    val shownState: String get() = (worsePart ?: service).shownState

    // What the page's pill says: the service's state, or "<part> <its state>" when a part is worse off.
    val stateText: String get() = worsePart?.let { "${it.Name} ${it.shownState}" } ?: service.shownState

    val isProblem: Boolean get() = service.isProblem || parts.any { it.isProblem }
}

// The group's cards in its order. A part whose card is not in the group (only an older or odd hub would send one) is a card of its own.
fun GroupView.cards(): List<ServiceCard> {
    val ids = Services.mapNotNull { it.ID.ifEmpty { null } }.toSet()
    val isPart = { s: ServiceView -> s.PartOf.isNotEmpty() && s.PartOf in ids }
    return Services.filterNot(isPart).map { s ->
        ServiceCard(s, if (s.ID.isEmpty()) emptyList() else Services.filter { isPart(it) && it.PartOf == s.ID })
    }
}

// The card that shows this service, by name, whether it is the card's own service or one of its parts.
fun GroupView.cardOf(name: String): ServiceCard? = cards().firstOrNull { c -> c.service.Name == name || c.parts.any { it.Name == name } }

// The service a part is shown inside, in the same group; null for a service that is not a part.
fun StatusView.cardServiceOf(part: ServiceView): ServiceView? =
    part.PartOf.takeIf { it.isNotEmpty() }?.let { id -> Groups.firstNotNullOfOrNull { g -> g.Services.firstOrNull { it.ID == id } } }

// How bad a state is, as rootiest-hub ranks it: a card shows a part's state only when it ranks above its own service's.
internal fun rank(state: String): Int = when (state) {
    "degraded" -> 1
    "unhealthy" -> 2
    "down" -> 3
    else -> 0
}
