package com.localtruco.transport.lan

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.annotation.TargetApi
import com.localtruco.session.transport.Connection
import com.localtruco.session.transport.DiscoveredRoom
import com.localtruco.session.transport.HostEndpoint
import com.localtruco.session.transport.RoomAdvert
import com.localtruco.session.transport.Transport
import com.localtruco.session.transport.TransportException
import com.localtruco.session.transport.TransportKind
import java.net.Inet4Address
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Holds the application context the Android LAN transport needs. Call [init] at app startup. */
object LanTransportAndroid {
    @Volatile
    private var appContext: Context? = null

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    internal fun requireContext(): Context = appContext
        ?: error("LanTransportAndroid.init(context) must be called before createLanTransport()")
}

actual fun createLanTransport(): Transport = AndroidLanTransport(LanTransportAndroid.requireContext())

/**
 * Android LAN transport: NsdManager (DNS-SD register / discover / resolve, TXT attributes) plus
 * java.net TCP sockets with [Framing]. Holds a Wi-Fi MulticastLock while hosting or discovering,
 * since many devices filter multicast (mDNS) packets otherwise.
 *
 * Needs INTERNET, ACCESS_WIFI_STATE, ACCESS_NETWORK_STATE and CHANGE_WIFI_MULTICAST_STATE.
 */
class AndroidLanTransport(context: Context) : Transport {
    override val kind: TransportKind = TransportKind.LAN

    private val appContext = context.applicationContext
    private val nsd: NsdManager = appContext.getSystemService(NsdManager::class.java)
        ?: throw TransportException("NSD is not available on this device")
    private val multicastLock: WifiManager.MulticastLock? =
        appContext.getSystemService(WifiManager::class.java)
            ?.createMulticastLock("localtruco-lan")
            ?.apply { setReferenceCounted(true) }

    private fun acquireLock() = runCatching { multicastLock?.acquire() }
    private fun releaseLock() = runCatching { if (multicastLock?.isHeld == true) multicastLock.release() }

    // ---- Hosting ----

    override suspend fun host(advert: RoomAdvert): HostEndpoint {
        val server = TcpServer()
        acquireLock()
        var registration = try {
            register(serviceInfo(advert, server.port))
        } catch (e: Throwable) {
            server.close()
            releaseLock()
            throw e
        }
        val mutex = Mutex()
        var closed = false

        return object : HostEndpoint {
            override val incoming: Flow<Connection> = server.incoming

            /** NSD cannot update TXT records in place: re-register with the new attributes. */
            override suspend fun updateAdvert(advert: RoomAdvert) = mutex.withLock {
                if (closed) return@withLock
                unregister(registration)
                registration = register(serviceInfo(advert, server.port))
            }

            override suspend fun close() = mutex.withLock {
                if (closed) return@withLock
                closed = true
                unregister(registration)
                server.close()
                releaseLock()
            }
        }
    }

    private fun serviceInfo(advert: RoomAdvert, port: Int) = NsdServiceInfo().apply {
        serviceName = AdvertTxt.instanceName(advert)
        serviceType = LanConstants.SERVICE_TYPE
        setPort(port)
        for ((k, v) in AdvertTxt.encode(advert)) setAttribute(k, v)
    }

    private suspend fun register(info: NsdServiceInfo): NsdManager.RegistrationListener =
        suspendCancellableCoroutine { cont ->
            val listener = object : NsdManager.RegistrationListener {
                override fun onServiceRegistered(serviceInfo: NsdServiceInfo) {
                    if (cont.isActive) cont.resume(this)
                }

                override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                    if (cont.isActive) cont.resumeWithException(TransportException("NSD registration failed ($errorCode)"))
                }

                override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) = Unit
                override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) = Unit
            }
            nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener)
            cont.invokeOnCancellation { runCatching { nsd.unregisterService(listener) } }
        }

    private fun unregister(listener: NsdManager.RegistrationListener) {
        runCatching { nsd.unregisterService(listener) }
    }

    // ---- Discovery ----

    override fun discover(): Flow<List<DiscoveredRoom>> = callbackFlow {
        acquireLock()
        val rooms = ConcurrentHashMap<String, DiscoveredRoom>() // by service name
        fun publish() {
            trySend(rooms.values.sortedBy { it.advert.roomName })
        }

        fun onResolved(info: NsdServiceInfo, addresses: List<InetAddress>) {
            val host = (addresses.firstOrNull { it is Inet4Address } ?: addresses.firstOrNull())?.hostAddress ?: return
            val advert = AdvertTxt.decodeBytes(info.attributes) ?: return
            rooms[info.serviceName] = DiscoveredRoom(advert, formatHostPort(host, info.port), TransportKind.LAN)
            publish()
        }

        fun onLost(name: String) {
            if (rooms.remove(name) != null) publish()
        }

        val resolver: Resolver = if (Build.VERSION.SDK_INT >= 34) {
            CallbackResolver(::onResolved, ::onLost)
        } else {
            val queue = Channel<NsdServiceInfo>(Channel.UNLIMITED)
            launch {
                for (info in queue) {
                    val resolved = resolveLegacy(info) ?: continue
                    @Suppress("DEPRECATION")
                    onResolved(resolved, listOfNotNull(resolved.host))
                }
            }
            LegacyResolver(queue)
        }

        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) = Unit
            override fun onDiscoveryStopped(serviceType: String) = Unit
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                close(TransportException("NSD discovery failed to start ($errorCode)"))
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
            override fun onServiceFound(serviceInfo: NsdServiceInfo) = resolver.watch(serviceInfo)
            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                resolver.unwatch(serviceInfo.serviceName)
                onLost(serviceInfo.serviceName)
            }
        }

        trySend(emptyList())
        nsd.discoverServices(LanConstants.SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        awaitClose {
            runCatching { nsd.stopServiceDiscovery(listener) }
            resolver.stop()
            releaseLock()
        }
    }.distinctUntilChanged()

    private interface Resolver {
        fun watch(info: NsdServiceInfo)
        fun unwatch(name: String)
        fun stop()
    }

    /** API 34+: ServiceInfoCallback keeps addresses and TXT attributes up to date. */
    @TargetApi(34)
    private inner class CallbackResolver(
        private val onResolved: (NsdServiceInfo, List<InetAddress>) -> Unit,
        private val onLost: (String) -> Unit,
    ) : Resolver {
        private val executor = Executors.newSingleThreadExecutor()
        private val callbacks = ConcurrentHashMap<String, NsdManager.ServiceInfoCallback>()

        override fun watch(info: NsdServiceInfo) {
            val name = info.serviceName
            if (callbacks.containsKey(name)) return
            val cb = object : NsdManager.ServiceInfoCallback {
                override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) {
                    callbacks.remove(name)
                }

                override fun onServiceUpdated(serviceInfo: NsdServiceInfo) = onResolved(serviceInfo, serviceInfo.hostAddresses)
                override fun onServiceLost() = onLost(name)
                override fun onServiceInfoCallbackUnregistered() = Unit
            }
            callbacks[name] = cb
            runCatching { nsd.registerServiceInfoCallback(info, executor, cb) }.onFailure { callbacks.remove(name) }
        }

        override fun unwatch(name: String) {
            callbacks.remove(name)?.let { runCatching { nsd.unregisterServiceInfoCallback(it) } }
        }

        override fun stop() {
            callbacks.keys.toList().forEach(::unwatch)
            executor.shutdown()
        }
    }

    /** Before API 34: resolveService, one at a time (NSD rejects concurrent resolves). */
    private class LegacyResolver(private val queue: Channel<NsdServiceInfo>) : Resolver {
        override fun watch(info: NsdServiceInfo) {
            queue.trySend(info)
        }

        override fun unwatch(name: String) = Unit
        override fun stop() {
            queue.close()
        }
    }

    @Suppress("DEPRECATION")
    private suspend fun resolveLegacy(info: NsdServiceInfo): NsdServiceInfo? {
        repeat(5) { attempt ->
            val result = suspendCancellableCoroutine<Result<NsdServiceInfo>> { cont ->
                nsd.resolveService(info, object : NsdManager.ResolveListener {
                    override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                        if (cont.isActive) cont.resume(Result.success(serviceInfo))
                    }

                    override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                        if (cont.isActive) cont.resume(Result.failure(TransportException("resolve failed ($errorCode)")))
                    }
                })
            }
            result.getOrNull()?.let { return it }
            delay(200L * (attempt + 1))
        }
        return null
    }

    // ---- Connecting ----

    override suspend fun connect(room: DiscoveredRoom): Connection = connectTcp(room.address)
}
