package com.example.network

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.URL
import java.util.concurrent.TimeUnit

data class UpnpPortMappingResult(
    val success: Boolean,
    val externalIp: String? = null,
    val mappedPort: Int = 0,
    val statusMessage: String
)

data class ActiveUpnpMapping(
    val controlUrl: String,
    val serviceType: String,
    val externalPort: Int,
    val internalIp: String,
    val internalPort: Int
)

/**
 * Real UPnP Internet Gateway Device (IGD) SSDP discovery and SOAP AddPortMapping / DeletePortMapping client.
 * Attempts automatic TCP port forwarding on the local router without fake fallback states.
 */
object UpnpPortMapper {

    private const val SSDP_MULTICAST_IP = "239.255.255.250"
    private const val SSDP_PORT = 1900
    private val mappingLock = Any()

    @Volatile
    private var activeMapping: ActiveUpnpMapping? = null

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(2500, TimeUnit.MILLISECONDS)
            .readTimeout(2500, TimeUnit.MILLISECONDS)
            .build()
    }

    internal fun getActiveMapping(): ActiveUpnpMapping? = synchronized(mappingLock) { activeMapping }

    internal fun clearActiveMappingStateForTesting() {
        synchronized(mappingLock) {
            activeMapping = null
        }
    }

    fun tryForwardTcpPort(localIp: String, localPort: Int): UpnpPortMappingResult {
        return tryForwardTcpPortWithLocations(localIp, localPort, locationsOverride = null)
    }

    internal fun tryForwardTcpPortWithLocations(
        localIp: String,
        localPort: Int,
        locationsOverride: List<String>?
    ): UpnpPortMappingResult {
        if (localIp.isBlank() || localPort !in 1..65535) {
            return UpnpPortMappingResult(false, statusMessage = "Unavailable (missing local LAN IP)")
        }

        val locations = locationsOverride ?: discoverIgdLocations()
        if (locations.isEmpty()) {
            return UpnpPortMappingResult(false, statusMessage = "No UPnP IGD router found")
        }

        for (locationUrl in locations) {
            try {
                val (serviceType, controlUrl) = resolveIgdControlUrl(locationUrl) ?: continue
                val mapped = sendAddPortMapping(
                    controlUrl = controlUrl,
                    serviceType = serviceType,
                    internalIp = localIp,
                    internalPort = localPort,
                    externalPort = localPort
                )
                if (mapped) {
                    synchronized(mappingLock) {
                        activeMapping = ActiveUpnpMapping(
                            controlUrl = controlUrl,
                            serviceType = serviceType,
                            externalPort = localPort,
                            internalIp = localIp,
                            internalPort = localPort
                        )
                    }
                    val extIp = queryExternalIpAddress(controlUrl, serviceType)
                    return UpnpPortMappingResult(
                        success = true,
                        externalIp = extIp,
                        mappedPort = localPort,
                        statusMessage = "Mapped TCP :$localPort"
                    )
                }
            } catch (_: Exception) {
                // Continue to next gateway candidate
            }
        }

        return UpnpPortMappingResult(false, statusMessage = "Gateway refused or unsupported")
    }

    fun deleteActivePortMapping(): Boolean {
        val mapping = synchronized(mappingLock) {
            val current = activeMapping
            activeMapping = null
            current
        } ?: return false
        return try {
            sendDeletePortMapping(
                controlUrl = mapping.controlUrl,
                serviceType = mapping.serviceType,
                externalPort = mapping.externalPort
            )
        } catch (_: Exception) {
            false
        }
    }

    private fun discoverIgdLocations(): List<String> {
        val searchTargets = listOf(
            "urn:schemas-upnp-org:device:InternetGatewayDevice:1",
            "urn:schemas-upnp-org:service:WANIPConnection:1",
            "urn:schemas-upnp-org:service:WANPPPConnection:1"
        )
        val found = linkedSetOf<String>()

        for (st in searchTargets) {
            try {
                DatagramSocket().use { socket ->
                    socket.soTimeout = 1400
                    val query = buildString {
                        append("M-SEARCH * HTTP/1.1\r\n")
                        append("HOST: $SSDP_MULTICAST_IP:$SSDP_PORT\r\n")
                        append("MAN: \"ssdp:discover\"\r\n")
                        append("MX: 1\r\n")
                        append("ST: $st\r\n\r\n")
                    }.toByteArray(Charsets.US_ASCII)

                    val packet = DatagramPacket(
                        query,
                        query.size,
                        InetAddress.getByName(SSDP_MULTICAST_IP),
                        SSDP_PORT
                    )
                    socket.send(packet)

                    val buf = ByteArray(2048)
                    val deadline = System.currentTimeMillis() + 1400L
                    while (System.currentTimeMillis() < deadline) {
                        try {
                            val resp = DatagramPacket(buf, buf.size)
                            socket.receive(resp)
                            val text = String(buf, 0, resp.length, Charsets.UTF_8)
                            val match = Regex("(?im)^LOCATION:\\s*(\\S+)\\s*$").find(text)
                            val loc = match?.groupValues?.getOrNull(1)?.trim()
                            if (!loc.isNullOrBlank() && (loc.startsWith("http://") || loc.startsWith("https://"))) {
                                found.add(loc)
                            }
                        } catch (_: Exception) {
                            break
                        }
                    }
                }
            } catch (_: Exception) {}
        }
        return found.toList()
    }

    internal fun parseIgdControlUrl(baseUrl: String, descriptionXml: String): Pair<String, String>? {
        val base = URL(baseUrl)
        val serviceBlocks = Regex("(?s)<service>(.*?)</service>").findAll(descriptionXml)
        for (block in serviceBlocks) {
            val content = block.groupValues[1]
            val serviceType = Regex("(?is)<serviceType>\\s*([^<]+)\\s*</serviceType>")
                .find(content)?.groupValues?.getOrNull(1)?.trim() ?: continue
            if (!serviceType.contains("WANIPConnection", ignoreCase = true) &&
                !serviceType.contains("WANPPPConnection", ignoreCase = true)
            ) {
                continue
            }
            val rawControl = Regex("(?is)<controlURL>\\s*([^<]+)\\s*</controlURL>")
                .find(content)?.groupValues?.getOrNull(1)?.trim() ?: continue
            val resolved = URL(base, rawControl).toString()
            return Pair(serviceType, resolved)
        }
        return null
    }

    private fun resolveIgdControlUrl(locationUrl: String): Pair<String, String>? {
        val req = Request.Builder().url(locationUrl).get().build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val xml = resp.body?.string() ?: return null
            return parseIgdControlUrl(locationUrl, xml)
        }
    }

    private fun sendAddPortMapping(
        controlUrl: String,
        serviceType: String,
        internalIp: String,
        internalPort: Int,
        externalPort: Int
    ): Boolean {
        val soap = """<?xml version="1.0"?>
<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">
  <s:Body>
    <u:AddPortMapping xmlns:u="$serviceType">
      <NewRemoteHost></NewRemoteHost>
      <NewExternalPort>$externalPort</NewExternalPort>
      <NewProtocol>TCP</NewProtocol>
      <NewInternalPort>$internalPort</NewInternalPort>
      <NewInternalClient>$internalIp</NewInternalClient>
      <NewEnabled>1</NewEnabled>
      <NewPortMappingDescription>KaziumMeshP2P</NewPortMappingDescription>
      <NewLeaseDuration>3600</NewLeaseDuration>
    </u:AddPortMapping>
  </s:Body>
</s:Envelope>"""
        val req = Request.Builder()
            .url(controlUrl)
            .addHeader("Content-Type", "text/xml; charset=\"utf-8\"")
            .addHeader("SOAPACTION", "\"$serviceType#AddPortMapping\"")
            .post(soap.toRequestBody("text/xml; charset=utf-8".toMediaType()))
            .build()
        httpClient.newCall(req).execute().use { resp ->
            return resp.isSuccessful
        }
    }

    fun sendDeletePortMapping(
        controlUrl: String,
        serviceType: String,
        externalPort: Int
    ): Boolean {
        if (controlUrl.isBlank() || serviceType.isBlank() || externalPort !in 1..65535) {
            return false
        }
        val soap = """<?xml version="1.0"?>
<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">
  <s:Body>
    <u:DeletePortMapping xmlns:u="$serviceType">
      <NewRemoteHost></NewRemoteHost>
      <NewExternalPort>$externalPort</NewExternalPort>
      <NewProtocol>TCP</NewProtocol>
    </u:DeletePortMapping>
  </s:Body>
</s:Envelope>"""
        val req = Request.Builder()
            .url(controlUrl)
            .addHeader("Content-Type", "text/xml; charset=\"utf-8\"")
            .addHeader("SOAPACTION", "\"$serviceType#DeletePortMapping\"")
            .post(soap.toRequestBody("text/xml; charset=utf-8".toMediaType()))
            .build()
        return try {
            httpClient.newCall(req).execute().use { resp ->
                resp.isSuccessful
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun queryExternalIpAddress(controlUrl: String, serviceType: String): String? {
        val soap = """<?xml version="1.0"?>
<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">
  <s:Body>
    <u:GetExternalIPAddress xmlns:u="$serviceType"/>
  </s:Body>
</s:Envelope>"""
        val req = Request.Builder()
            .url(controlUrl)
            .addHeader("Content-Type", "text/xml; charset=\"utf-8\"")
            .addHeader("SOAPACTION", "\"$serviceType#GetExternalIPAddress\"")
            .post(soap.toRequestBody("text/xml; charset=utf-8".toMediaType()))
            .build()
        return try {
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val xml = resp.body?.string() ?: return null
                Regex("(?is)<NewExternalIPAddress>\\s*([^<]+)\\s*</NewExternalIPAddress>")
                    .find(xml)?.groupValues?.getOrNull(1)?.trim()
            }
        } catch (_: Exception) {
            null
        }
    }
}
