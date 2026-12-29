// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.alexprox7.printguin.net

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Handler
import android.os.Looper
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Ascolta per qualche secondo chi si annuncia sulla rete (mDNS). */
class Discovery(context: Context) {
    private val nsd = context.getSystemService(NsdManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val active = mutableMapOf<String, NsdManager.DiscoveryListener>()

    /** [found] riceve nome, indirizzo e proprietà di ciascuno, fuori dal thread principale. */
    fun listen(type: String, found: (NsdServiceInfo) -> Unit) { main.post {
        if (nsd == null || type in active) return@post
        val l = object : NsdManager.DiscoveryListener {
            override fun onServiceFound(s: NsdServiceInfo) { worker.execute { resolve(s)?.let { runCatching { found(it) } } } }
            override fun onServiceLost(s: NsdServiceInfo) {}
            override fun onDiscoveryStarted(type: String) {}
            override fun onDiscoveryStopped(type: String) {}
            override fun onStartDiscoveryFailed(t: String, code: Int) { main.post { active.remove(type, this) } }
            override fun onStopDiscoveryFailed(type: String, code: Int) {}
        }
        active[type] = l
        if (runCatching { nsd.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, l) }.isFailure) { active -= type; return@post }
        main.postDelayed({ if (active.remove(type, l)) runCatching { nsd.stopServiceDiscovery(l) } }, 15_000)
    } }

    /** Una alla volta: Android rifiuta due ricerche di indirizzo insieme. */
    @Suppress("DEPRECATION")
    private fun resolve(s: NsdServiceInfo): NsdServiceInfo? {
        val answer = ArrayBlockingQueue<Any>(1)
        nsd!!.resolveService(s, object : NsdManager.ResolveListener {
            override fun onServiceResolved(i: NsdServiceInfo) { answer.offer(i) }
            override fun onResolveFailed(i: NsdServiceInfo, code: Int) { answer.offer(code) }
        })
        return (answer.poll(5, TimeUnit.SECONDS) as? NsdServiceInfo)?.takeIf { it.host?.hostAddress != null }
    }
}

fun NsdServiceInfo.text(key: String): String? = attributes[key]?.let { String(it).trim('/') }?.ifEmpty { null }
