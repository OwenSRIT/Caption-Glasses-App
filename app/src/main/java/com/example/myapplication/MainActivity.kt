package com.example.myapplication

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.os.Build
import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.annotation.RequiresApi
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import androidx.core.app.ActivityCompat
import com.pedro.library.rtsp.RtspOnlyAudio
import kotlinx.serialization.*
import kotlinx.serialization.json.*
import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.annotation.RequiresPermission
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import java.util.UUID

const val REQUEST_CODE = 200

val connectChecker = RtspConnectChecker()
class MainActivity : ComponentActivity() {

    val rtspStream = RtspOnlyAudio(connectChecker)
    private var audioPermissions = arrayOf(android.Manifest.permission.RECORD_AUDIO)
    @RequiresApi(Build.VERSION_CODES.S)
    private var bluetoothPermissions = arrayOf(android.Manifest.permission.BLUETOOTH_SCAN)
    private var bluetoothConnectionPermissions = arrayOf(android.Manifest.permission.BLUETOOTH_CONNECT)
    private var locationPermissions = arrayOf(android.Manifest.permission.ACCESS_FINE_LOCATION)
    private var micPermissionGranted = false
    private var bluetoothPermissionsGranted = false
    private var bluetoothConnectionPermissionsGranted = false
    private var locationPermissionsGranted = false

    lateinit var bluetoothGatt: BluetoothGatt

    lateinit var device: BluetoothDevice

    private var scanning = false

    @SuppressLint("UnsafeOptInUsageError")
    @Serializable
    data class SoundType(val type: String, val sound: String)

    @SuppressLint("UnsafeOptInUsageError")
    @Serializable
    data class Speech(val type: String, val text: String)
    private val handler = Handler(Looper.getMainLooper())
    private val SCAN_PERIOD: Long = 10000


    @RequiresPermission(Manifest.permission.BLUETOOTH_SCAN)
    @RequiresApi(Build.VERSION_CODES.S)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.layout)

        val bluetoothManager = getSystemService(BLUETOOTH_SERVICE) as BluetoothManager
        val bluetoothAdapter: BluetoothAdapter = bluetoothManager.adapter
        val bluetoothLeScanner = bluetoothAdapter.bluetoothLeScanner
        val leDeviceListAdapter = LeDeviceListAdapter(applicationContext)
        val leScanCallback: ScanCallback = object : ScanCallback() {
            @RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                super.onScanResult(callbackType, result)
                if (result.device != null) {
                    if (result.device.name != null) {
                        if (result.device.name.equals("CGPI")) {
                            println("Found PI")
                            device = result.device
                            bluetoothGatt = device.connectGatt(applicationContext, false, gattCallback)
                        }
                    }
                }

            }
        }
        println(audioPermissions[0])
        bluetoothPermissionsGranted = ActivityCompat.checkSelfPermission(
            applicationContext,
            bluetoothPermissions[0]
        ) == PackageManager.PERMISSION_GRANTED
        if (!bluetoothPermissionsGranted) {
            ActivityCompat.requestPermissions(this, bluetoothPermissions, REQUEST_CODE)
        }

        bluetoothConnectionPermissionsGranted = ActivityCompat.checkSelfPermission(
            applicationContext,
            bluetoothConnectionPermissions[0]
        ) == PackageManager.PERMISSION_GRANTED
        if (!bluetoothConnectionPermissionsGranted) {
            ActivityCompat.requestPermissions(this, bluetoothConnectionPermissions, REQUEST_CODE)
        }

        locationPermissionsGranted = ActivityCompat.checkSelfPermission(
            applicationContext,
            locationPermissions[0]
        ) == PackageManager.PERMISSION_GRANTED
        if (!locationPermissionsGranted) {
            ActivityCompat.requestPermissions(this, locationPermissions, REQUEST_CODE)
        }

        scanLeDevice(leScanCallback, bluetoothLeScanner)

        val listen_url = "ws://129.21.81.43:33333/ws"
        val textView: TextView = findViewById(R.id.textView)
        val startButton: Button = findViewById(R.id.button2)
        val stopButton: Button = findViewById(R.id.button)
        val scanButton: Button = findViewById(R.id.button3)
        val client = OkHttpClient()
        val request = Request.Builder().url(listen_url).build()
        val listener = object: com.example.myapplication.WebSocketListener(listen_url) {
            @RequiresApi(Build.VERSION_CODES.TIRAMISU)
            @RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
            override fun onMessage(webSocket: WebSocket, text: String) {
                try {
                    val deserializedSound = Json.decodeFromString<SoundType>(text)
                    val message = "[" + deserializedSound.sound + "]"
                    sendString(bluetoothGatt, message)
                    println("Websocket Received: [" + deserializedSound.sound + "]")
                }
                catch (e : Exception){
                    val deserializedSound = Json.decodeFromString<Speech>(text)
                    val message = deserializedSound.text
                    sendString(bluetoothGatt, message)
                    println("Websocket Received: " + deserializedSound.text)
                }
            }
        }
       println("Connecting to the server...")
        micPermissionGranted = ActivityCompat.checkSelfPermission(
            applicationContext,
            audioPermissions[0]
        ) == PackageManager.PERMISSION_GRANTED
        if (!micPermissionGranted) {
            ActivityCompat.requestPermissions(this, audioPermissions, REQUEST_CODE)
        }
        startButton.setOnClickListener { v ->
            startStream()
            val websocket = listen(client, request, listener)
        }
        stopButton.setOnClickListener { v ->
            if(rtspStream.isStreaming){
                rtspStream.stopStream()
            }
        }
        scanButton.setOnClickListener { v ->
            scanLeDevice(leScanCallback, bluetoothLeScanner)
        }
    }

    @RequiresPermission(Manifest.permission.BLUETOOTH_SCAN)
    private fun scanLeDevice(leScanCallback: ScanCallback, bluetoothLeScanner: BluetoothLeScanner) {
        println("Scan Try")
        if (!scanning) { // Stops scanning after a pre-defined scan period.
            handler.postDelayed(@RequiresPermission(Manifest.permission.BLUETOOTH_SCAN) {
                scanning = false
                println("Scan Stop")
                bluetoothLeScanner.stopScan(leScanCallback)
            }, SCAN_PERIOD)
            scanning = true
            println("Scan Start")
            bluetoothLeScanner.startScan(leScanCallback)
        } else {
            println("Scan Stop")
            scanning = false
            bluetoothLeScanner.stopScan(leScanCallback)
        }
    }

    private fun getIpAddress() : String? {
        val connectivityManager = getSystemService(CONNECTIVITY_SERVICE)
        if (connectivityManager is ConnectivityManager) {
            var link: LinkProperties = connectivityManager.getLinkProperties(connectivityManager.activeNetwork) as LinkProperties
            return link.linkAddresses[1].address.hostAddress!!
        }
        return null
    }
    @RequiresApi(Build.VERSION_CODES.S)
    fun startStream(){
        if (!micPermissionGranted){
            ActivityCompat.requestPermissions(this, audioPermissions, REQUEST_CODE)
        }
        if(!rtspStream.isStreaming) {
            val ip = getIpAddress()
            if(ip != null) {
                val url = "rtsp://129.21.81.43:8554/live"
                rtspStream.prepareAudio()
                rtspStream.startStream(url)
            }
            else {
                println("IP is NULL")
            }
        }
    }

        @Throws(InterruptedException::class)
        fun listen(client: OkHttpClient, request: Request, listener: WebSocketListener): WebSocket {
            val websocket = client.newWebSocket(request, listener)
            return websocket
    }
}

private val gattCallback = object : BluetoothGattCallback() {

    @RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
    override fun onConnectionStateChange(
        gatt: BluetoothGatt,
        status: Int,
        newState: Int
    ) {
        if (newState == BluetoothProfile.STATE_CONNECTED) {
            println("Connected!")

            // Step 3: discover services
            gatt.discoverServices()
        } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
            println("Disconnected")
        }
    }

    override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
        if (status == BluetoothGatt.GATT_SUCCESS) {
            println("Services discovered")

            val services = gatt.services
            services.forEach { service ->
                println("Service: ${service.uuid}")

                service.characteristics.forEach { char ->
                    println("  Characteristic: ${char.uuid}")
                }
            }
        }
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
fun sendString(gatt: BluetoothGatt, message: String) {
    val service = gatt.getService(
        UUID.fromString("6e400001-b5a3-f393-e0a9-e50e24dcca9e")
    ) ?: return

    val characteristic = service.getCharacteristic(
        UUID.fromString("6e400002-b5a3-f393-e0a9-e50e24dcca9e")
    ) ?: return

    val data = message.toByteArray(Charsets.UTF_8)

    gatt.writeCharacteristic(
        characteristic,
        data,
        BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
    )
}