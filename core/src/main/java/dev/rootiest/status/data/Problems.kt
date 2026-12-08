package dev.rootiest.status.data

// What the widget lists under the headline: every service that is down and every server that is not healthy.
// A standby copy is down on purpose, so it is not a problem.
fun StatusView.problems(): List<String> {
    val services = Groups.flatMap { it.Services }
        .filter { it.isProblem }
        .map { if (it.Planned) "${it.Name}: ${it.State} (planned)" else "${it.Name}: ${it.State}" }
    val hosts = Hosts.orEmpty()
        .filter { it.isProblem }
        .map { if (it.Planned) "${it.Name}: ${it.State} (planned)" else "${it.Name}: ${it.State}" }
    return hosts + services
}

val ServiceView.isProblem: Boolean get() = State != "up" && State != "standby"
val HostView.isProblem: Boolean get() = State != "healthy"

// The list as the user chose to see it (Settings > Service list). Problems first keeps each group in place and moves
// its problems to the top, in their order; problems only also drops healthy rows and groups left empty. A card goes as one: a part that
// is down moves its whole card (and keeps it in the list), and the parts of a card that moves go with it.
fun StatusView.arranged(mode: ServiceListMode): StatusView = when (mode) {
    ServiceListMode.All -> this
    ServiceListMode.ProblemsFirst -> copy(
        Hosts = Hosts?.sortedBy { !it.isProblem },
        Groups = Groups.map { g -> g.problemCards().let { bad -> g.copy(Services = g.Services.sortedBy { !bad(it) }) } },
    )
    ServiceListMode.ProblemsOnly -> copy(
        Hosts = Hosts?.filter { it.isProblem },
        Groups = Groups.map { g -> g.problemCards().let { bad -> g.copy(Services = g.Services.filter(bad)) } }.filter { it.Services.isNotEmpty() },
    )
}

// Whether a service's card (its own, or the one it is shown inside) has a problem in it.
private fun GroupView.problemCards(): (ServiceView) -> Boolean {
    val bad = cards().filter { it.isProblem }.flatMap { c -> listOf(c.service) + c.parts }.toSet()
    return { it in bad }
}
