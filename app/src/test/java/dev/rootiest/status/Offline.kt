package dev.rootiest.status

import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI
import org.junit.rules.ExternalResource

// For a test of something that fetches from the live address by itself: every request goes to a port of this machine nothing listens on, and so fails.
class Offline : ExternalResource() {
    private val before: ProxySelector? = ProxySelector.getDefault()

    override fun before() = ProxySelector.setDefault(object : ProxySelector() {
        override fun select(uri: URI) = listOf(Proxy(Proxy.Type.HTTP, InetSocketAddress.createUnresolved("127.0.0.1", 9)))
        override fun connectFailed(uri: URI, sa: SocketAddress, e: IOException) = Unit
    })

    override fun after() = ProxySelector.setDefault(before)
}
