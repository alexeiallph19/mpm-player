package com.mpcmovil

import android.content.Context
import android.net.wifi.WifiManager
import android.provider.OpenableColumns
import android.util.Log
import android.util.Xml
import fi.iki.elonen.NanoHTTPD
import org.xmlpull.v1.XmlPullParser
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStreamWriter
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.URL
import java.net.HttpURLConnection
import java.nio.charset.StandardCharsets
import java.util.Collections
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Minimal DLNA Digital Media Renderer controller.
 *
 * libmpv remains the only local playback engine. This class discovers UPnP
 * MediaRenderer devices and serves the selected original file over HTTP so a
 * TV can fetch it using its own built-in decoder.
 */
class DlnaController(context: Context) {
    data class Device(
        val name: String,
        val location: String,
        val controlUrl: String,
        val serviceType: String
    )

    private val appContext = context.applicationContext
    private val resolver = appContext.contentResolver
    private val executor: ExecutorService = Executors.newSingleThreadExecutor()
    private val wifi = appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
    private var multicastLock: WifiManager.MulticastLock? = null
    @Volatile private var server: MediaServer? = null
    @Volatile private var activeDevice: Device? = null
    @Volatile private var released = false

    fun discover(callback: (List<Device>, String?) -> Unit) {
        executor.execute {
            if (released) return@execute
            val found = linkedMapOf<String, Device>()
            try {
                acquireMulticastLock()
                DatagramSocket().use { socket ->
                    socket.soTimeout = 350
                    socket.broadcast = true
                    val targets = listOf(
                        "urn:schemas-upnp-org:device:MediaRenderer:1",
                        "ssdp:all"
                    )
                    targets.forEach { target ->
                        val message = (
                            "M-SEARCH * HTTP/1.1\r\n" +
                            "HOST: 239.255.255.250:1900\r\n" +
                            "MAN: \"ssdp:discover\"\r\n" +
                            "MX: 2\r\n" +
                            "ST: $target\r\n\r\n"
                        ).toByteArray(StandardCharsets.US_ASCII)
                        socket.send(DatagramPacket(
                            message, message.size,
                            InetAddress.getByName("239.255.255.250"), 1900
                        ))
                    }
                    val deadline = System.currentTimeMillis() + 4500L
                    val buffer = ByteArray(8192)
                    while (System.currentTimeMillis() < deadline && !released) {
                        try {
                            val packet = DatagramPacket(buffer, buffer.size)
                            socket.receive(packet)
                            val response = String(packet.data, packet.offset, packet.length, StandardCharsets.US_ASCII)
                            val location = response.lineSequence().firstOrNull {
                                it.substringBefore(':').trim().equals("LOCATION", true)
                            }?.substringAfter(':')?.trim()
                            if (!location.isNullOrBlank() && !found.containsKey(location)) {
                                parseRenderer(location)?.let { found[location] = it }
                            }
                        } catch (_: java.net.SocketTimeoutException) {
                            // Keep listening until the discovery window ends.
                        }
                    }
                }
            } catch (error: Exception) {
                Log.w(TAG, "DLNA discovery failed", error)
            } finally {
                releaseMulticastLock()
            }
            callback(found.values.toList(), if (found.isEmpty()) "No se encontraron televisores DLNA en la misma red Wi-Fi." else null)
        }
    }

    fun play(device: Device, uri: android.net.Uri, title: String, mimeType: String, callback: (Boolean, String) -> Unit) {
        executor.execute {
            if (released) return@execute
            try {
                stopServer()
                val serverInstance = MediaServer(uri, mimeType.ifBlank { "application/octet-stream" })
                serverInstance.start(NanoHTTPD.SOCKET_READ_TIMEOUT, false)
                server = serverInstance
                val address = findLocalIpv4() ?: throw IOException("No se pudo obtener la dirección IP de la red Wi-Fi.")
                val mediaUrl = "http://$address:${serverInstance.listeningPort}/media"
                val size = querySize(uri)
                val metadata = didlMetadata(title, mimeType, mediaUrl, size)
                soap(device, "SetAVTransportURI",
                    "<InstanceID>0</InstanceID><CurrentURI>${xmlEscape(mediaUrl)}</CurrentURI><CurrentURIMetaData>${xmlEscape(metadata)}</CurrentURIMetaData>")
                soap(device, "Play", "<InstanceID>0</InstanceID><Speed>1</Speed>")
                activeDevice = device
                callback(true, "Reproducción enviada a ${device.name}.")
            } catch (error: Exception) {
                Log.e(TAG, "DLNA playback failed", error)
                stopServer()
                callback(false, error.message ?: "No se pudo iniciar la reproducción DLNA.")
            }
        }
    }

    fun stop(callback: ((Boolean, String) -> Unit)? = null) {
        executor.execute {
            val device = activeDevice
            val result = runCatching {
                if (device != null) soap(device, "Stop", "<InstanceID>0</InstanceID>")
                true
            }.getOrElse {
                Log.w(TAG, "DLNA stop failed", it)
                false
            }
            activeDevice = null
            stopServer()
            callback?.invoke(result, if (result) "Emisión detenida." else "No se pudo detener el televisor.")
        }
    }

    fun release() {
        released = true
        runCatching { releaseMulticastLock() }
        executor.execute {
            stopServer()
            activeDevice = null
        }
        executor.shutdown()
    }

    private fun parseRenderer(location: String): Device? {
        val connection = URL(location).openConnection() as HttpURLConnection
        connection.connectTimeout = 2500
        connection.readTimeout = 2500
        connection.requestMethod = "GET"
        try {
            connection.inputStream.use { input ->
                val parser = Xml.newPullParser()
                parser.setInput(input, "UTF-8")
                var urlBase: String? = null
                var friendlyName: String? = null
                var serviceType: String? = null
                var controlPath: String? = null
                var currentTag = ""
                var inService = false
                var event = parser.eventType
                while (event != XmlPullParser.END_DOCUMENT) {
                    when (event) {
                        XmlPullParser.START_TAG -> {
                            currentTag = parser.name
                            if (currentTag == "service") {
                                inService = true
                                serviceType = null
                                controlPath = null
                            }
                        }
                        XmlPullParser.TEXT -> {
                            val value = parser.text?.trim().orEmpty()
                            if (value.isNotEmpty()) {
                                when (currentTag) {
                                    "URLBase" -> urlBase = value
                                    "friendlyName" -> if (friendlyName == null) friendlyName = value
                                    "serviceType" -> if (inService) serviceType = value
                                    "controlURL" -> if (inService) controlPath = value
                                }
                            }
                        }
                        XmlPullParser.END_TAG -> {
                            if (parser.name == "service") {
                                if (!serviceType.isNullOrBlank() && serviceType!!.contains("AVTransport", true) && !controlPath.isNullOrBlank()) {
                                    val base = URL(urlBase ?: location)
                                    val control = base.toURI().resolve(controlPath).toURL().toString()
                                    return Device(friendlyName ?: "Televisor DLNA", location, control, serviceType!!)
                                }
                                inService = false
                            }
                            currentTag = ""
                        }
                    }
                    event = parser.next()
                }
            }
        } finally {
            connection.disconnect()
        }
        return null
    }

    private fun soap(device: Device, action: String, body: String) {
        val envelope = """<?xml version="1.0" encoding="utf-8"?>
<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">
<s:Body><u:$action xmlns:u="${device.serviceType}">$body</u:$action></s:Body>
</s:Envelope>"""
        val connection = URL(device.controlUrl).openConnection() as HttpURLConnection
        connection.connectTimeout = 5000
        connection.readTimeout = 7000
        connection.requestMethod = "POST"
        connection.doOutput = true
        connection.setRequestProperty("Content-Type", "text/xml; charset=\"utf-8\"")
        connection.setRequestProperty("SOAPAction", "\" ${device.serviceType}#$action \"".trim())
        connection.setRequestProperty("Connection", "close")
        try {
            OutputStreamWriter(connection.outputStream, StandardCharsets.UTF_8).use { it.write(envelope) }
            val code = connection.responseCode
            if (code !in 200..299) {
                val detail = runCatching {
                    (connection.errorStream ?: connection.inputStream).bufferedReader().use { it.readText().take(500) }
                }.getOrDefault("")
                throw IOException("El televisor rechazó $action (HTTP $code). $detail")
            }
            runCatching { connection.inputStream.close() }
        } finally {
            connection.disconnect()
        }
    }

    private fun didlMetadata(title: String, mime: String, url: String, size: Long): String {
        val safeMime = mime.ifBlank { "application/octet-stream" }
        val sizeAttribute = if (size > 0L) " size=\"$size\"" else ""
        return """<DIDL-Lite xmlns="urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/" xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:upnp="urn:schemas-upnp-org:metadata-1-0/upnp/">
<item id="0" parentID="0" restricted="1"><dc:title>${xmlEscape(title)}</dc:title><upnp:class>object.item.videoItem</upnp:class><res protocolInfo="http-get:*:$safeMime:*"$sizeAttribute>${xmlEscape(url)}</res></item>
</DIDL-Lite>"""
    }

    private fun querySize(uri: android.net.Uri): Long {
        return runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use {
                if (it.moveToFirst()) it.getLong(0) else -1L
            } ?: -1L
        }.getOrDefault(-1L)
    }

    private fun findLocalIpv4(): String? {
        val interfaces = Collections.list(NetworkInterface.getNetworkInterfaces())
            .filter { runCatching { it.isUp && !it.isLoopback }.getOrDefault(false) }
            .sortedBy { if (it.name.startsWith("wlan", true) || it.name.startsWith("ap", true)) 0 else 1 }
        return interfaces.asSequence()
            .flatMap { Collections.list(it.inetAddresses).asSequence() }
            .filterIsInstance<Inet4Address>()
            .firstOrNull { !it.isLoopbackAddress && !it.isLinkLocalAddress }
            ?.hostAddress
    }

    private fun acquireMulticastLock() {
        if (multicastLock?.isHeld == true) return
        multicastLock = wifi?.createMulticastLock("MPMPlayerDLNA")?.apply {
            setReferenceCounted(false)
            acquire()
        }
    }

    private fun releaseMulticastLock() {
        runCatching { multicastLock?.let { if (it.isHeld) it.release() } }
        multicastLock = null
    }

    private fun stopServer() {
        runCatching { server?.stop() }
        server = null
    }

    private inner class MediaServer(
        private val mediaUri: android.net.Uri,
        private val mediaMime: String
    ) : NanoHTTPD("0.0.0.0", 0) {
        override fun serve(session: IHTTPSession): Response {
            if (session.uri != "/media") return newFixedLengthResponse(Response.Status.NOT_FOUND, MIME_PLAINTEXT, "Not found")
            val total = querySize(mediaUri)
            if (total <= 0L) return newFixedLengthResponse(Response.Status.INTERNAL_ERROR, MIME_PLAINTEXT, "Unknown media length")
            val range = session.headers["range"]
            var start = 0L
            var end = total - 1L
            var partial = false
            if (!range.isNullOrBlank() && range.startsWith("bytes=")) {
                val parts = range.removePrefix("bytes=").substringBefore(',').split('-', limit = 2)
                start = parts.getOrNull(0)?.toLongOrNull() ?: 0L
                end = parts.getOrNull(1)?.toLongOrNull() ?: end
                if (start < 0L || start >= total || end < start) {
                    val response = newFixedLengthResponse(Response.Status.RANGE_NOT_SATISFIABLE, MIME_PLAINTEXT, "")
                    response.addHeader("Content-Range", "bytes */$total")
                    return response
                }
                end = end.coerceAtMost(total - 1L)
                partial = true
            }
            return try {
                val input = resolver.openInputStream(mediaUri) ?: throw IOException("No se pudo abrir el archivo multimedia.")
                skipFully(input, start)
                val length = end - start + 1L
                val limited = LimitedInputStream(input, length)
                val status = if (partial) Response.Status.PARTIAL_CONTENT else Response.Status.OK
                val response = newFixedLengthResponse(status, mediaMime, limited, length)
                response.addHeader("Accept-Ranges", "bytes")
                response.addHeader("Content-Length", length.toString())
                response.addHeader("Connection", "close")
                if (partial) response.addHeader("Content-Range", "bytes $start-$end/$total")
                response
            } catch (error: Exception) {
                Log.e(TAG, "DLNA HTTP file response failed", error)
                newFixedLengthResponse(Response.Status.INTERNAL_ERROR, MIME_PLAINTEXT, "Unable to read media")
            }
        }
    }

    private class LimitedInputStream(input: InputStream, private var remaining: Long) : FilterInputStream(input) {
        override fun read(): Int {
            if (remaining <= 0L) return -1
            val value = super.read()
            if (value >= 0) remaining--
            return value
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (remaining <= 0L) return -1
            val count = super.read(buffer, offset, minOf(length.toLong(), remaining).toInt())
            if (count > 0) remaining -= count.toLong()
            return count
        }
    }

    private fun skipFully(input: InputStream, count: Long) {
        var left = count
        while (left > 0L) {
            val skipped = input.skip(left)
            if (skipped > 0L) {
                left -= skipped
            } else {
                if (input.read() < 0) throw IOException("No se pudo acceder al segmento solicitado.")
                left--
            }
        }
    }

    private fun xmlEscape(value: String): String = value
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")

    companion object {
        private const val TAG = "MPM_DLNA"
    }
}
