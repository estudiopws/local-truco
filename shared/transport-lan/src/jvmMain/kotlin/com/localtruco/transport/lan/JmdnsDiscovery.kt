package com.localtruco.transport.lan

import com.localtruco.session.transport.DiscoveredRoom
import com.localtruco.session.transport.RoomAdvert
import com.localtruco.session.transport.TransportKind
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.util.concurrent.ConcurrentHashMap
import javax.jmdns.JmDNS
import javax.jmdns.ServiceEvent
import javax.jmdns.ServiceInfo
import javax.jmdns.ServiceListener
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Real mDNS / DNS-SD on the JVM via JmDNS, so the desktop build sees (and is seen by) iOS and
 * Android devices advertising `_localtruco._tcp`. Binds to one IPv4 interface (the first
 * site-local address, or [bindAddress] if given).
 */
class JmdnsDiscovery(private val bindAddress: InetAddress? = null) : JvmLanDiscovery {
    private val fqType = "${LanConstants.SERVICE_TYPE}.${LanConstants.SERVICE_DOMAIN}"
    private val lock = Mutex()
    private var jmdns: JmDNS? = null

    private suspend fun instance(): JmDNS = lock.withLock {
        jmdns ?: withContext(Dispatchers.IO) {
            JmDNS.create(bindAddress ?: pickAddress(), "localtruco-${ProcessHandle.current().pid()}")
        }.also { jmdns = it }
    }

    /**
     * Picks the LAN address to bind to: the default-route address if it belongs to a real LAN
     * interface, otherwise the first site-local IPv4 address of a broadcast-capable, non-VPN,
     * non-virtual interface (Wi-Fi/Ethernet first).
     */
    private fun pickAddress(): InetAddress {
        val lanInterfaces = NetworkInterface.networkInterfaces().toList().filter {
            runCatching {
                it.isUp && !it.isLoopback && !it.isPointToPoint && !it.isVirtual && it.supportsMulticast()
            }.getOrDefault(false)
        }
        val lanAddresses = lanInterfaces
            .sortedBy { if (it.name.startsWith("en") || it.name.startsWith("wlan") || it.name.startsWith("eth")) 0 else 1 }
            .flatMap { ni -> ni.interfaceAddresses.filter { it.broadcast != null }.map { it.address } }
            .filterIsInstance<Inet4Address>()
        val routed = runCatching {
            java.net.DatagramSocket().use { s ->
                s.connect(InetAddress.getByName("192.0.2.1"), 9) // TEST-NET-1: no packet is sent.
                s.localAddress
            }
        }.getOrNull()
        return routed?.takeIf { it in lanAddresses }
            ?: lanAddresses.firstOrNull { it.isSiteLocalAddress }
            ?: lanAddresses.firstOrNull()
            ?: InetAddress.getLoopbackAddress()
    }

    override suspend fun advertise(advert: RoomAdvert, port: Int): JvmLanDiscovery.Advertisement {
        val dns = instance()
        val info = ServiceInfo.create(fqType, AdvertTxt.instanceName(advert), port, 0, 0, AdvertTxt.encode(advert))
        withContext(Dispatchers.IO) { dns.registerService(info) }
        return object : JvmLanDiscovery.Advertisement {
            override suspend fun update(advert: RoomAdvert) = withContext(Dispatchers.IO) {
                info.setText(AdvertTxt.encode(advert))
            }

            override suspend fun stop() = withContext(Dispatchers.IO) { dns.unregisterService(info) }
        }
    }

    override fun discover(): Flow<List<DiscoveredRoom>> = callbackFlow {
        val dns = instance()
        val rooms = ConcurrentHashMap<String, DiscoveredRoom>() // by service instance name

        fun publish() {
            trySend(rooms.values.sortedBy { it.advert.roomName })
        }

        val listener = object : ServiceListener {
            override fun serviceAdded(event: ServiceEvent) {
                event.dns.requestServiceInfo(event.type, event.name, true)
            }

            override fun serviceRemoved(event: ServiceEvent) {
                if (rooms.remove(event.name) != null) publish()
            }

            override fun serviceResolved(event: ServiceEvent) {
                val info = event.info ?: return
                val host = (info.inet4Addresses.firstOrNull() ?: info.inetAddresses.firstOrNull())?.hostAddress ?: return
                val txt = buildMap {
                    for (name in info.propertyNames.toList()) put(name, info.getPropertyString(name).orEmpty())
                }
                val advert = AdvertTxt.decode(txt) ?: return
                rooms[event.name] = DiscoveredRoom(advert, formatHostPort(host, info.port), TransportKind.LAN)
                publish()
            }
        }
        send(emptyList())
        dns.addServiceListener(fqType, listener)
        awaitClose { dns.removeServiceListener(fqType, listener) }
    }.distinctUntilChanged().flowOn(Dispatchers.IO)
}
