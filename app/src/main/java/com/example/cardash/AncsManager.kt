package com.example.cardash

import android.annotation.SuppressLint
import android.bluetooth.*
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.ParcelUuid
import androidx.core.content.ContextCompat
import java.util.UUID

/**
 * EXPERIMENTAL: reads iPhone notifications via Apple's Notification Center Service (ANCS).
 *
 * The iPhone only offers ANCS to a BLE *peripheral* that advertises the ANCS
 * "service solicitation" UUID. So this phone advertises, the iPhone connects to it,
 * then we connect back as a client and subscribe to ANCS.
 */
@SuppressLint("MissingPermission")
class AncsManager(private val ctx: Context) {

    companion object {
        val ANCS: UUID = UUID.fromString("7905F431-B5CE-4E99-A40F-4B1E122D00D0")
        val NOTIF_SRC: UUID = UUID.fromString("9FBF120D-6301-42D9-8C58-25E699A21DBD")
        val CTRL_POINT: UUID = UUID.fromString("69D1D8F3-45E1-49A8-9821-9BBDFDAAD9D9")
        val DATA_SRC: UUID = UUID.fromString("22EAC6E9-24D6-4BB5-BE44-B36ACE7C7BFB")
        val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
    }

    private val bm = ctx.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
    private var server: BluetoothGattServer? = null
    private var gatt: BluetoothGatt? = null
    private var running = false

    // One GATT operation at a time
    private val ops = ArrayDeque<(BluetoothGatt) -> Boolean>()
    private var busy = false

    private val buffer = ArrayList<Byte>()

    // ---- public API ----
    fun start() {
        if (running) return
        val adapter = bm.adapter ?: return
        val advertiser = adapter.bluetoothLeAdvertiser
        if (advertiser == null) {
            DashState.iphoneStatus.value = "This phone can't advertise over BLE"
            return
        }
        running = true
        server = bm.openGattServer(ctx, serverCb)
        ContextCompat.registerReceiver(
            ctx, bondReceiver, IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED),
            ContextCompat.RECEIVER_EXPORTED
        )
        val settings = AdvertiseSettings.Builder()
            .setConnectable(true)
            .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
            .setTimeout(0)
            .build()
        val data = AdvertiseData.Builder()
            .setIncludeDeviceName(false)
            .addServiceSolicitationUuid(ParcelUuid(ANCS))
            .build()
        val scan = AdvertiseData.Builder().setIncludeDeviceName(true).build()
        advertiser.startAdvertising(settings, data, scan, advCb)
        DashState.iphoneStatus.value = "Waiting for iPhone… (pair from iPhone Bluetooth settings)"
    }

    fun stop() {
        if (!running) return
        running = false
        try { bm.adapter?.bluetoothLeAdvertiser?.stopAdvertising(advCb) } catch (_: Exception) {}
        try { ctx.unregisterReceiver(bondReceiver) } catch (_: Exception) {}
        gatt?.close(); gatt = null
        server?.close(); server = null
        synchronized(this) { ops.clear(); busy = false }
        DashState.iphoneStatus.value = "iPhone link is off"
    }

    // ---- advertising / server ----
    private val advCb = object : AdvertiseCallback() {
        override fun onStartFailure(errorCode: Int) {
            DashState.iphoneStatus.value = "Advertising failed (code $errorCode)"
        }
    }

    private val serverCb = object : BluetoothGattServerCallback() {
        override fun onConnectionStateChange(device: BluetoothDevice, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                DashState.iphoneStatus.value = "iPhone connecting…"
                gatt?.close()
                gatt = device.connectGatt(ctx, false, clientCb, BluetoothDevice.TRANSPORT_LE)
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED && running) {
                DashState.iphoneStatus.value = "Waiting for iPhone…"
            }
        }
    }

    // After pairing finishes, retry service discovery
    private val bondReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            val state = i.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, -1)
            if (state == BluetoothDevice.BOND_BONDED) gatt?.discoverServices()
        }
    }

    // ---- GATT client (talks to ANCS on the iPhone) ----
    private val clientCb = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED) g.discoverServices()
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            val svc = g.getService(ANCS)
            if (svc == null) {
                DashState.iphoneStatus.value =
                    "ANCS not available. On the iPhone, enable 'Show Notifications' for this device."
                return
            }
            val ds = svc.getCharacteristic(DATA_SRC)
            val ns = svc.getCharacteristic(NOTIF_SRC)
            enableNotify(ds)
            enableNotify(ns)
        }

        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS && d.characteristic.uuid == NOTIF_SRC) {
                DashState.iphoneStatus.value = "iPhone connected"
            }
            done()
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) = done()

        @Deprecated("Deprecated in API 33; still invoked on all versions")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            val v = c.value ?: return
            when (c.uuid) {
                NOTIF_SRC -> onNotificationSource(v)
                DATA_SRC -> onDataSource(v)
            }
        }
    }

    private fun enableNotify(c: BluetoothGattCharacteristic) = enqueue { g ->
        g.setCharacteristicNotification(c, true)
        val d = c.getDescriptor(CCCD)
        d.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
        g.writeDescriptor(d)
    }

    /** Notification Source packet: [event, flags, category, count, uid(4)] */
    private fun onNotificationSource(v: ByteArray) {
        if (v.size < 8) return
        if (v[0].toInt() != 0) return            // 0 = notification added
        val uid = v.copyOfRange(4, 8)
        // Get Notification Attributes: appId, title(max 64), message(max 200)
        val req = byteArrayOf(0) + uid +
            byteArrayOf(0, 1, 0x40, 0x00, 3, 0xC8.toByte(), 0x00)
        enqueue { g ->
            val cp = g.getService(ANCS)?.getCharacteristic(CTRL_POINT) ?: return@enqueue false
            cp.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            cp.value = req
            g.writeCharacteristic(cp)
        }
    }

    /** Data Source: [cmd, uid(4), then (attrId, len16 LE, bytes)*]; may arrive in fragments. */
    private fun onDataSource(v: ByteArray) {
        synchronized(buffer) {
            buffer.addAll(v.toList())
            val b = buffer.toByteArray()
            if (b.size < 5) return
            var i = 5
            val attrs = HashMap<Int, String>()
            while (i + 3 <= b.size) {
                val id = b[i].toInt() and 0xFF
                val len = (b[i + 1].toInt() and 0xFF) or ((b[i + 2].toInt() and 0xFF) shl 8)
                if (i + 3 + len > b.size) return      // wait for more fragments
                attrs[id] = String(b, i + 3, len, Charsets.UTF_8)
                i += 3 + len
            }
            if (attrs.size >= 3) {
                buffer.clear()
                val app = (attrs[0] ?: "").substringAfterLast('.')
                    .replaceFirstChar { it.uppercase() }
                val item = NotifItem(app, attrs[1] ?: "", attrs[3] ?: "")
                DashState.iphoneNotifications.value =
                    (listOf(item) + DashState.iphoneNotifications.value).take(30)
            }
        }
    }

    // ---- operation queue (Android allows one GATT op at a time) ----
    @Synchronized private fun enqueue(op: (BluetoothGatt) -> Boolean) { ops.addLast(op); next() }
    @Synchronized private fun done() { busy = false; next() }
    @Synchronized private fun next() {
        val g = gatt ?: return
        while (!busy) {
            val op = ops.removeFirstOrNull() ?: return
            busy = op(g)
        }
    }
}
