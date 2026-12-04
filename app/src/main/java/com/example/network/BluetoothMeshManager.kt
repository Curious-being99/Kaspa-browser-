package com.example.network

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.bluetooth.le.BluetoothLeAdvertiser
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.ParcelUuid
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.data.AppDatabase
import com.example.data.PeerEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Semaphore
import java.util.concurrent.atomic.AtomicInteger

/**
 * Off-grid Bluetooth LE discovery + Bluetooth RFCOMM encrypted KZM2 browser-to-browser data transport.
 *
 * When both Wi-Fi and cellular connectivity are unavailable, peers discover each other via BLE beacons
 * and exchange signed mesh content blocks over an X25519 + ChaCha20-Poly1305 KZM2 RFCOMM channel.
 */
class BluetoothMeshManager(
    private val context: Context,
    private val database: AppDatabase,
    private val scope: CoroutineScope
) {
    private val TAG = "BluetoothMeshManager"

    private val SERVICE_UUID_STRING = "7e937d94-916c-482f-b441-2b0e917d0577"
    private val SERVICE_UUID = UUID.fromString(SERVICE_UUID_STRING)
    private val PARCEL_UUID = ParcelUuid(SERVICE_UUID)

    private val bluetoothManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val bluetoothAdapter: BluetoothAdapter? = bluetoothManager?.adapter

    private var advertiser: BluetoothLeAdvertiser? = null
    private var scanner: BluetoothLeScanner? = null

    private val _isMeshRunning = MutableStateFlow(false)
    val isMeshRunning: StateFlow<Boolean> = _isMeshRunning.asStateFlow()

    private val _isBluetoothEnabled = MutableStateFlow(false)
    val isBluetoothEnabled: StateFlow<Boolean> = _isBluetoothEnabled.asStateFlow()

    private val _discoveredBtPeersCount = MutableStateFlow(0)
    val discoveredBtPeersCount: StateFlow<Int> = _discoveredBtPeersCount.asStateFlow()

    private var advertiseCallback: AdvertiseCallback? = null
    private var scanCallback: ScanCallback? = null

    private var rfcommServerSocket: BluetoothServerSocket? = null
    private var rfcommServerJob: Job? = null
    private val btDevicesByPeerId = ConcurrentHashMap<String, BluetoothDevice>()
    private val btExitSem = Semaphore(1)
    private val btActiveTunnels = AtomicInteger(0)

    data class BtNodeHost(
        val localPeerId: String,
        val localNodeName: String,
        val listeningPort: Int,
        val localPubKeyHex: String,
        val localIdentityKeyPair: MeshTunnelProtocol.NodeIdentityKeyPair?,
        val pinnedBlocksProvider: () -> Int,
        val contentCatalogProvider: () -> List<MeshTunnelProtocol.MeshContentSummary>,
        val contentFetcher: (String) -> MeshTunnelProtocol.MeshContentBlock?,
        val onBytesMoved: (Long, Long) -> Unit
    )

    @Volatile
    private var hostProvider: (() -> BtNodeHost)? = null

    fun attachNodeHost(provider: () -> BtNodeHost) {
        hostProvider = provider
    }

    init {
        updateBluetoothState()
    }

    fun updateBluetoothState() {
        val enabled = bluetoothAdapter?.isEnabled ?: false
        _isBluetoothEnabled.value = enabled
        if (!enabled && _isMeshRunning.value) {
            stopMesh()
        }
    }

    fun hasRequiredPermissions(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_ADVERTISE) == PackageManager.PERMISSION_GRANTED &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH) == PackageManager.PERMISSION_GRANTED &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_ADMIN) == PackageManager.PERMISSION_GRANTED
        }
    }

    fun getRequiredPermissions(): List<String> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            listOf(
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_ADVERTISE,
                Manifest.permission.BLUETOOTH_CONNECT
            )
        } else {
            listOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.BLUETOOTH,
                Manifest.permission.BLUETOOTH_ADMIN
            )
        }
    }

    fun startMesh(): Boolean {
        if (!hasRequiredPermissions()) {
            Log.w(TAG, "Cannot start Bluetooth Mesh: Missing runtime permissions.")
            return false
        }

        updateBluetoothState()
        val adapter = bluetoothAdapter ?: return false
        if (!adapter.isEnabled) {
            Log.w(TAG, "Cannot start Bluetooth Mesh: Bluetooth is disabled.")
            return false
        }

        if (_isMeshRunning.value) return true

        return try {
            advertiser = adapter.bluetoothLeAdvertiser
            scanner = adapter.bluetoothLeScanner

            if (advertiser == null || scanner == null) {
                Log.e(TAG, "BLE Advertiser or Scanner is not supported on this device.")
                return false
            }

            startRfcommKzm2Server(adapter)
            startAdvertising()
            startScanning()

            _isMeshRunning.value = true
            Log.i(TAG, "Bluetooth P2P Mesh + KZM2 RFCOMM transport started.")
            true
        } catch (e: SecurityException) {
            Log.e(TAG, "Security Exception during Bluetooth setup: ${e.message}")
            stopMesh()
            false
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start Bluetooth Mesh: ${e.message}")
            stopMesh()
            false
        }
    }

    fun stopMesh() {
        if (!_isMeshRunning.value) return

        try {
            stopAdvertising()
            stopScanning()
            stopRfcommKzm2Server()
        } catch (_: Exception) {}

        _isMeshRunning.value = false
        Log.i(TAG, "Bluetooth P2P Mesh stopped.")
    }

    @SuppressLint("MissingPermission")
    private fun startRfcommKzm2Server(adapter: BluetoothAdapter) {
        if (!hasRequiredPermissions()) return
        stopRfcommKzm2Server()
        rfcommServerJob = scope.launch(Dispatchers.IO) {
            try {
                val server = adapter.listenUsingInsecureRfcommWithServiceRecord("KaziumMeshKZM2", SERVICE_UUID)
                rfcommServerSocket = server
                while (isActive && rfcommServerSocket != null) {
                    val btSocket = try {
                        server.accept()
                    } catch (_: Exception) {
                        break
                    }
                    val host = hostProvider?.invoke()
                    if (host == null) {
                        try { btSocket.close() } catch (_: Exception) {}
                        continue
                    }
                    scope.launch(Dispatchers.IO) {
                        MeshTunnelProtocol.handleIncomingEncryptedStreamSession(
                            rawIn = btSocket.inputStream,
                            rawOut = btSocket.outputStream,
                            closeable = btSocket,
                            alreadyReadMagic = false,
                            remoteAddress = null,
                            localPeerId = host.localPeerId,
                            localNodeName = host.localNodeName,
                            listeningPort = host.listeningPort,
                            localPubKeyHex = host.localPubKeyHex,
                            pinnedBlocksProvider = host.pinnedBlocksProvider,
                            onlinePeersProvider = { JSONArray() },
                            allowExitRelay = { false }, // Never exit internet over insecure pairingless RFCOMM
                            exitTunnelSemaphore = btExitSem,
                            activeTunnelsCounter = btActiveTunnels,
                            onBytesMoved = host.onBytesMoved,
                            onTunnelStateChanged = {},
                            localIdentityKeyPair = host.localIdentityKeyPair,
                            allowRemoteInternetExit = { false },
                            contentCatalogProvider = host.contentCatalogProvider,
                            contentFetcher = host.contentFetcher,
                            allowRelayForwarding = { false }
                        )
                    }
                }
            } catch (e: SecurityException) {
                Log.w(TAG, "Bluetooth RFCOMM permission notice: ${e.message}")
            } catch (e: Exception) {
                Log.w(TAG, "Bluetooth RFCOMM server stopped: ${e.message}")
            }
        }
    }

    private fun stopRfcommKzm2Server() {
        rfcommServerJob?.cancel()
        rfcommServerJob = null
        try { rfcommServerSocket?.close() } catch (_: Exception) {}
        rfcommServerSocket = null
    }

    @SuppressLint("MissingPermission")
    suspend fun fetchContentFromBluetoothPeers(
        queryOrCid: String,
        localPeerId: String,
        localKeyPair: MeshTunnelProtocol.NodeKeyPair?,
        localIdentityKeyPair: MeshTunnelProtocol.NodeIdentityKeyPair?,
        onBytesMoved: (Long, Long) -> Unit = { _, _ -> }
    ): MeshTunnelProtocol.MeshContentBlock? = withContext(Dispatchers.IO) {
        if (!hasRequiredPermissions() || bluetoothAdapter?.isEnabled != true) return@withContext null
        for ((peerId, device) in btDevicesByPeerId.entries) {
            var btSocket: android.bluetooth.BluetoothSocket? = null
            var session: MeshTunnelProtocol.EncryptedSession? = null
            try {
                btSocket = device.createInsecureRfcommSocketToServiceRecord(SERVICE_UUID)
                btSocket.connect()
                session = MeshTunnelProtocol.EncryptedSession.openStreamAsInitiator(
                    rawIn = btSocket.inputStream,
                    rawOut = btSocket.outputStream,
                    closeable = btSocket,
                    onBytesMoved = onBytesMoved
                )
                val existingPin = try {
                    context.getSharedPreferences("kaspa_peer_key_pins", Context.MODE_PRIVATE)
                        .getString("pin_$peerId", null)
                } catch (_: Exception) { null }

                val caps = MeshTunnelProtocol.verifyPinnedServerIdentity(
                    session = session,
                    expectedIdentityPubKeyHex = existingPin,
                    localPeerId = localPeerId,
                    localNodeName = "Kazium-${Build.MODEL.take(12)}",
                    listeningPort = 0,
                    localPubKeyHex = localKeyPair?.publicKeyHex ?: "",
                    localIdentityKeyPair = localIdentityKeyPair
                )
                if (caps.identityVerified && caps.identityPubKeyHex.isNotBlank()) {
                    MeshTunnelProtocol.resolveAndPinPeerIdentity(
                        context = context,
                        peerId = peerId,
                        incomingVerifiedPubKeyHex = caps.identityPubKeyHex
                    )
                }

                val block = MeshTunnelProtocol.fetchContentOverSession(session, queryOrCid)
                if (block != null) {
                    return@withContext block
                }
            } catch (e: Exception) {
                Log.d(TAG, "BT RFCOMM content fetch from $peerId skipped: ${e.message}")
            } finally {
                try { session?.close() } catch (_: Exception) {}
                try { btSocket?.close() } catch (_: Exception) {}
            }
        }
        null
    }

    private fun startAdvertising() {
        val adv = advertiser ?: return

        val localPeerId = try {
            CryptoUtils.getOrCreateLocalPeerId(context)
        } catch (_: Exception) {
            "DNetBtNode"
        }

        val shortPeerId = if (localPeerId.length > 14) localPeerId.takeLast(14) else localPeerId
        val payloadBytes = shortPeerId.toByteArray(StandardCharsets.UTF_8)

        val settings = AdvertiseSettings.Builder()
            .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
            .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_HIGH)
            .setConnectable(false)
            .build()

        val data = AdvertiseData.Builder()
            .setIncludeDeviceName(false)
            .setIncludeTxPowerLevel(false)
            .addServiceUuid(PARCEL_UUID)
            .addServiceData(PARCEL_UUID, payloadBytes)
            .build()

        advertiseCallback = object : AdvertiseCallback() {
            override fun onStartSuccess(settingsInEffect: AdvertiseSettings?) {
                Log.d(TAG, "BLE Advertising started successfully with payload: $shortPeerId")
            }

            override fun onStartFailure(errorCode: Int) {
                Log.e(TAG, "BLE Advertising failed with error code: $errorCode")
            }
        }

        try {
            adv.startAdvertising(settings, data, advertiseCallback)
        } catch (e: SecurityException) {
            Log.e(TAG, "Security Exception in startAdvertising: ${e.message}")
        }
    }

    private fun stopAdvertising() {
        val adv = advertiser ?: return
        val callback = advertiseCallback ?: return
        try {
            adv.stopAdvertising(callback)
        } catch (e: SecurityException) {
            Log.e(TAG, "Security Exception in stopAdvertising: ${e.message}")
        } finally {
            advertiseCallback = null
        }
    }

    private fun startScanning() {
        val scn = scanner ?: return

        val filter = ScanFilter.Builder()
            .setServiceUuid(PARCEL_UUID)
            .build()

        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()

        val activeBtPeers = mutableMapOf<String, Long>()

        scanCallback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult?) {
                val scanRecord = result?.scanRecord ?: return
                val serviceDataBytes = scanRecord.getServiceData(PARCEL_UUID) ?: return
                val shortPeerId = String(serviceDataBytes, StandardCharsets.UTF_8).trim()

                if (shortPeerId.isEmpty()) return

                val fullPeerId = "12D3KooW_BT_$shortPeerId"
                result.device?.let { dev ->
                    btDevicesByPeerId[fullPeerId] = dev
                }

                val rssi = result.rssi
                val latency = (100 - (rssi + 100)).coerceIn(5, 500).toLong()

                scope.launch(Dispatchers.IO) {
                    val peer = PeerEntity(
                        peerId = fullPeerId,
                        name = "BT Swarm Peer ($shortPeerId)",
                        multiaddress = "/bluetooth/mesh/$shortPeerId",
                        latencyMs = latency,
                        isOnline = true,
                        blocksShared = 0,
                        region = "Bluetooth KZM2 Mesh",
                        isBootstrap = false
                    )
                    database.peerDao().insertPeers(listOf(peer))

                    activeBtPeers[fullPeerId] = System.currentTimeMillis()
                    _discoveredBtPeersCount.value = activeBtPeers.size
                    Log.d(TAG, "Discovered BLE Mesh Node: $shortPeerId (RSSI: $rssi, Latency: ${latency}ms)")
                }
            }

            override fun onBatchScanResults(results: MutableList<ScanResult>?) {
                results?.forEach { onScanResult(ScanSettings.CALLBACK_TYPE_ALL_MATCHES, it) }
            }

            override fun onScanFailed(errorCode: Int) {
                Log.e(TAG, "BLE Scan failed with error code: $errorCode")
            }
        }

        try {
            scn.startScan(listOf(filter), settings, scanCallback)
            Log.d(TAG, "BLE Scan started successfully with filter for UUID: $SERVICE_UUID_STRING")
        } catch (e: SecurityException) {
            Log.e(TAG, "Security Exception in startScanning: ${e.message}")
        }
    }

    private fun stopScanning() {
        val scn = scanner ?: return
        val callback = scanCallback ?: return
        try {
            scn.stopScan(callback)
        } catch (e: SecurityException) {
            Log.e(TAG, "Security Exception in stopScanning: ${e.message}")
        } finally {
            scanCallback = null
        }
    }
}
