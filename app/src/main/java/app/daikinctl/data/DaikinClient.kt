/*
 * Daikin Control
 * Copyright (c) 2026 Mohamed Samshad. All rights reserved.
 * See LICENSE and USAGE_POLICY.md in the project root.
 */
package app.daikinctl.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.concurrent.ConcurrentHashMap
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.X509TrustManager

/** Adapter answered, but refused the request (not registered, bad parameter, ...). */
class DaikinException(message: String) : Exception(message)

/**
 * Local API client for Daikin BRP072C Wi-Fi adapters (HTTPS + X-Daikin-uuid header).
 * Requests to one adapter are serialised: the adapter handles one connection at a time and
 * returns an empty reply when hit too quickly, so failed requests are retried with a backoff.
 */
object DaikinClient {
    private const val TAG = "DaikinClient"
    private val locks = ConcurrentHashMap<String, Mutex>()

    /** The adapter presents a certificate signed by Daikin's private CA, so accept it only if the issuer is Daikin. */
    private val sslFactory: SSLSocketFactory by lazy {
        val tm = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
            override fun checkServerTrusted(chain: Array<out X509Certificate>, authType: String?) {
                val issuer = chain.firstOrNull()?.issuerX500Principal?.name.orEmpty()
                if (!issuer.contains("DAIKIN", ignoreCase = true)) throw CertificateException("Not a Daikin adapter: $issuer")
            }
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
        SSLContext.getInstance("TLS").apply { init(null, arrayOf(tm), SecureRandom()) }.socketFactory
    }

    suspend fun request(host: String, uuid: String, path: String, attempts: Int = 3): Map<String, String> = withContext(Dispatchers.IO) {
        locks.getOrPut(host) { Mutex() }.withLock {
            var last: Exception = IOException("No response")
            repeat(attempts) { attempt ->
                try {
                    val body = httpGet(host, uuid, path)
                    if (body.isBlank()) throw IOException("Empty reply")
                    val m = parse(body)
                    if (m["ret"] != "OK") throw DaikinException("Adapter: ${m["ret"]} ${m["msg"].orEmpty()}".trim())
                    return@withLock m
                } catch (e: DaikinException) {
                    throw e
                } catch (e: IOException) {
                    last = e
                    android.util.Log.w(TAG, "$host/$path attempt ${attempt + 1} failed: $e", e.cause)
                    if (attempt < attempts - 1) delay(500L * (attempt + 1))
                }
            }
            throw last
        }
    }

    private fun httpGet(host: String, uuid: String, path: String): String {
        val conn = URL("https://$host/$path").openConnection() as HttpsURLConnection
        conn.sslSocketFactory = sslFactory
        conn.hostnameVerifier = javax.net.ssl.HostnameVerifier { _, _ -> true }
        conn.connectTimeout = 4000
        conn.readTimeout = 5000
        conn.useCaches = false
        conn.setRequestProperty("X-Daikin-uuid", uuid)
        conn.setRequestProperty("Connection", "close")
        try {
            when (val code = conn.responseCode) {
                HttpURLConnection.HTTP_OK -> return conn.inputStream.bufferedReader().use { it.readText() }
                HttpURLConnection.HTTP_FORBIDDEN -> throw DaikinException("Not registered with this adapter (check the KEY)")
                else -> throw IOException("HTTP $code")
            }
        } finally {
            conn.disconnect()
        }
    }

    fun parse(body: String): Map<String, String> =
        body.trim().split(',').mapNotNull {
            val i = it.indexOf('=')
            if (i <= 0) null else it.substring(0, i) to it.substring(i + 1)
        }.toMap()

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    // ---------------------------------------------------------------- API calls

    suspend fun register(host: String, uuid: String, key: String) {
        request(host, uuid, "common/register_terminal?key=${enc(key.trim())}")
    }

    suspend fun basicInfo(d: Device) = request(d.host, d.uuid, "common/basic_info")
    suspend fun modelInfo(d: Device) = request(d.host, d.uuid, "aircon/get_model_info")
    suspend fun control(d: Device, attempts: Int = 3) = Control.from(request(d.host, d.uuid, "aircon/get_control_info", attempts))
    suspend fun sensors(d: Device, attempts: Int = 3) = Sensors.from(request(d.host, d.uuid, "aircon/get_sensor_info", attempts))

    suspend fun setControl(d: Device, c: Control) {
        val q = "pow=${if (c.power) 1 else 0}&mode=${c.mode}&stemp=${enc(c.stemp)}&shum=${enc(c.shum)}" +
            "&f_rate=${c.fanRate}&f_dir=${c.fanDir}"
        request(d.host, d.uuid, "aircon/set_control_info?$q")
    }

    suspend fun weekPower(d: Device) = WeekPower.from(request(d.host, d.uuid, "aircon/get_week_power"))
    suspend fun yearPower(d: Device) = YearPower.from(request(d.host, d.uuid, "aircon/get_year_power"))

    suspend fun holiday(d: Device) = request(d.host, d.uuid, "common/get_holiday")["en_hol"] == "1"
    suspend fun setHoliday(d: Device, on: Boolean) {
        request(d.host, d.uuid, "common/set_holiday?en_hol=${if (on) 1 else 0}")
    }

    suspend fun scheduleInfo(d: Device) = request(d.host, d.uuid, "aircon/get_scdltimer_info")
    suspend fun schedule(d: Device, target: Int) =
        Schedule.from(request(d.host, d.uuid, "aircon/get_scdltimer_body?target=$target"))
    suspend fun setSchedule(d: Device, s: Schedule) {
        request(d.host, d.uuid, "aircon/set_scdltimer_body?${s.toQuery()}")
    }

    fun decodeName(raw: String?): String =
        try { URLDecoder.decode(raw.orEmpty(), "UTF-8").trim() } catch (_: Exception) { raw.orEmpty() }

    /** Broadcast Daikin UDP discovery; adapters answer with their basic_info. */
    suspend fun discover(timeoutMs: Int = 2500): List<Discovered> = withContext(Dispatchers.IO) {
        val found = linkedMapOf<String, Discovered>()
        DatagramSocket(null).use { s ->
            s.reuseAddress = true
            s.broadcast = true
            try {
                s.bind(java.net.InetSocketAddress(30000))
            } catch (_: Exception) {
                s.bind(null)
            }
            s.soTimeout = 400
            val msg = "DAIKIN_UDP/common/basic_info".toByteArray()
            repeat(2) {
                s.send(DatagramPacket(msg, msg.size, InetAddress.getByName("255.255.255.255"), 30050))
            }
            val end = System.currentTimeMillis() + timeoutMs
            val buf = ByteArray(4096)
            while (System.currentTimeMillis() < end) {
                try {
                    val p = DatagramPacket(buf, buf.size)
                    s.receive(p)
                    val m = parse(String(p.data, 0, p.length))
                    val mac = m["mac"] ?: continue
                    found[mac] = Discovered(p.address.hostAddress ?: continue, mac, decodeName(m["name"]))
                } catch (_: SocketTimeoutException) {
                }
            }
        }
        found.values.toList()
    }
}

data class Discovered(val host: String, val mac: String, val name: String)
