package com.example.itagcontrol

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.*
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.CountDownTimer
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import java.util.*

class MainActivity : AppCompatActivity() {

    private lateinit var etMacAddress: EditText
    private lateinit var btnConnect: Button

    private lateinit var tvLedTimer: TextView
    private lateinit var etLedMinutes: EditText
    private lateinit var btnStartLedTimer: Button
    private lateinit var btnToggleLed: Button

    private lateinit var tvBuzzerTimer: TextView
    private lateinit var etBuzzerSeconds: EditText
    private lateinit var btnStartBuzzerTimer: Button
    private lateinit var btnToggleBuzzer: Button

    private lateinit var btnSaveParams: Button

    private var bluetoothGatt: BluetoothGatt? = null
    private var isConnected = false
    private var isLedOn = false
    private var isBuzzerOn = false

    private var ledCountDownTimer: CountDownTimer? = null
    private var buzzerCountDownTimer: CountDownTimer? = null

    private val IMMEDIATE_ALERT_SERVICE_UUID = UUID.fromString("00001802-0000-1000-8000-00805f9b34fb")
    private val ALERT_LEVEL_CHAR_UUID = UUID.fromString("00002a06-0000-1000-8000-00805f9b34fb")

    private val COLOR_GREEN = Color.parseColor("#2E7D32")
    private val COLOR_RED = Color.parseColor("#D32F2F")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        initViews()
        loadSavedParams()
        requestBlePermissions()
        setupListeners()
    }

    private fun initViews() {
        etMacAddress = findViewById(R.id.etMacAddress)
        btnConnect = findViewById(R.id.btnConnect)

        tvLedTimer = findViewById(R.id.tvLedTimer)
        etLedMinutes = findViewById(R.id.etLedMinutes)
        btnStartLedTimer = findViewById(R.id.btnStartLedTimer)
        btnToggleLed = findViewById(R.id.btnToggleLed)

        tvBuzzerTimer = findViewById(R.id.tvBuzzerTimer)
        etBuzzerSeconds = findViewById(R.id.etBuzzerSeconds)
        btnStartBuzzerTimer = findViewById(R.id.btnStartBuzzerTimer)
        btnToggleBuzzer = findViewById(R.id.btnToggleBuzzer)

        btnSaveParams = findViewById(R.id.btnSaveParams)
    }

    private fun loadSavedParams() {
        val prefs = getSharedPreferences("iTagPrefs", Context.MODE_PRIVATE)
        etMacAddress.setText(prefs.getString("MAC", ""))
        val savedMin = prefs.getInt("LED_MIN", 1)
        val savedSec = prefs.getInt("BUZZER_SEC", 5)

        etLedMinutes.setText(savedMin.toString())
        etBuzzerSeconds.setText(savedSec.toString())
        updateLedTimerText(savedMin * 60 * 1000L)
        updateBuzzerTimerText(savedSec * 1000L)
    }

    private fun setupListeners() {
        btnSaveParams.setOnClickListener {
            val prefs = getSharedPreferences("iTagPrefs", Context.MODE_PRIVATE).edit()
            val mac = etMacAddress.text.toString().trim().uppercase(Locale.ROOT)
            val ledMin = etLedMinutes.text.toString().toIntOrNull() ?: 1
            val buzSec = etBuzzerSeconds.text.toString().toIntOrNull() ?: 5

            etMacAddress.setText(mac)
            prefs.putString("MAC", mac)
            prefs.putInt("LED_MIN", ledMin)
            prefs.putInt("BUZZER_SEC", buzSec)
            prefs.apply()

            updateLedTimerText(ledMin * 60 * 1000L)
            updateBuzzerTimerText(buzSec * 1000L)
            Toast.makeText(this, "Параметры сохранены", Toast.LENGTH_SHORT).show()
        }

        btnConnect.setOnClickListener {
            if (isConnected) {
                disconnectDevice()
            } else {
                connectToSingleDevice()
            }
        }

        btnToggleLed.setOnClickListener {
            if (!isConnected) {
                Toast.makeText(this, "Нет связи с брелком!", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            setLedState(!isLedOn)
            if (!isLedOn) {
                ledCountDownTimer?.cancel()
            }
        }

        btnStartLedTimer.setOnClickListener {
            if (!isConnected) {
                Toast.makeText(this, "Нет связи с брелком!", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val minutes = etLedMinutes.text.toString().toLongOrNull() ?: 0L
            if (minutes <= 0) return@setOnClickListener

            ledCountDownTimer?.cancel()
            setLedState(true)

            ledCountDownTimer = object : CountDownTimer(minutes * 60 * 1000L, 1000L) {
                override fun onTick(millisUntilFinished: Long) {
                    updateLedTimerText(millisUntilFinished)
                }

                override fun onFinish() {
                    updateLedTimerText(0L)
                    setLedState(false)
                }
            }.start()
        }

        btnToggleBuzzer.setOnClickListener {
            if (!isConnected) {
                Toast.makeText(this, "Нет связи с брелком!", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            setBuzzerState(!isBuzzerOn)
            if (!isBuzzerOn) {
                buzzerCountDownTimer?.cancel()
            }
        }

        btnStartBuzzerTimer.setOnClickListener {
            if (!isConnected) {
                Toast.makeText(this, "Нет связи с брелком!", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val seconds = etBuzzerSeconds.text.toString().toLongOrNull() ?: 0L
            if (seconds <= 0) return@setOnClickListener

            buzzerCountDownTimer?.cancel()
            setBuzzerState(true)

            buzzerCountDownTimer = object : CountDownTimer(seconds * 1000L, 1000L) {
                override fun onTick(millisUntilFinished: Long) {
                    updateBuzzerTimerText(millisUntilFinished)
                }

                override fun onFinish() {
                    updateBuzzerTimerText(0L)
                    setBuzzerState(false)
                }
            }.start()
        }
    }

    @SuppressLint("MissingPermission")
    private fun connectToSingleDevice() {
        val mac = etMacAddress.text.toString().trim().uppercase(Locale.ROOT)
        if (!BluetoothAdapter.checkBluetoothAddress(mac)) {
            Toast.makeText(this, "Введите корректный MAC-адрес", Toast.LENGTH_SHORT).show()
            return
        }

        val bluetoothManager = getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
        val adapter = bluetoothManager.adapter
        if (adapter == null || !adapter.isEnabled) {
            Toast.makeText(this, "Включите Bluetooth на телефоне", Toast.LENGTH_SHORT).show()
            return
        }

        btnConnect.text = "Подключение..."
        val device = adapter.getRemoteDevice(mac)
        bluetoothGatt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            device.connectGatt(this, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
        } else {
            device.connectGatt(this, false, gattCallback)
        }
    }

    @SuppressLint("MissingPermission")
    private fun disconnectDevice() {
        ledCountDownTimer?.cancel()
        buzzerCountDownTimer?.cancel()
        bluetoothGatt?.disconnect()
        bluetoothGatt?.close()
        bluetoothGatt = null
        updateConnectionUI(false)
        setLedState(false, sendBle = false)
        setBuzzerState(false, sendBle = false)
    }

    private val gattCallback = object : BluetoothGattCallback() {
        @SuppressLint("MissingPermission")
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                gatt.discoverServices()
                runOnUiThread { updateConnectionUI(true) }
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                runOnUiThread {
                    updateConnectionUI(false)
                    setLedState(false, sendBle = false)
                    setBuzzerState(false, sendBle = false)
                }
            }
        }
    }

    private fun updateConnectionUI(connected: Boolean) {
        isConnected = connected
        if (connected) {
            btnConnect.text = "Подключено"
            btnConnect.backgroundTintList = ColorStateList.valueOf(COLOR_GREEN)
        } else {
            btnConnect.text = "нет связи"
            btnConnect.backgroundTintList = ColorStateList.valueOf(COLOR_RED)
        }
    }

    private fun setLedState(turnOn: Boolean, sendBle: Boolean = true) {
        isLedOn = turnOn
        btnToggleLed.backgroundTintList = ColorStateList.valueOf(if (turnOn) COLOR_GREEN else COLOR_RED)
        if (sendBle) sendCommandToiTag()
    }

    private fun setBuzzerState(turnOn: Boolean, sendBle: Boolean = true) {
        isBuzzerOn = turnOn
        btnToggleBuzzer.backgroundTintList = ColorStateList.valueOf(if (turnOn) COLOR_GREEN else COLOR_RED)
        if (sendBle) sendCommandToiTag()
    }

    @SuppressLint("MissingPermission", "DEPRECATION")
    private fun sendCommandToiTag() {
        val gatt = bluetoothGatt ?: return
        val service = gatt.getService(IMMEDIATE_ALERT_SERVICE_UUID) ?: return
        val characteristic = service.getCharacteristic(ALERT_LEVEL_CHAR_UUID) ?: return

        val commandByte: Byte = when {
            isBuzzerOn -> 0x02
            isLedOn -> 0x01
            else -> 0x00
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            gatt.writeCharacteristic(
                characteristic,
                byteArrayOf(commandByte),
                BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
            )
        } else {
            characteristic.value = byteArrayOf(commandByte)
            characteristic.writeType = BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
            gatt.writeCharacteristic(characteristic)
        }
    }

    private fun updateLedTimerText(millis: Long) {
        val totalSeconds = millis / 1000
        val mins = totalSeconds / 60
        val secs = totalSeconds % 60
        tvLedTimer.text = String.format(Locale.getDefault(), "Таймер: %02d:%02d", mins, secs)
    }

    private fun updateBuzzerTimerText(millis: Long) {
        val secs = millis / 1000
        tvBuzzerTimer.text = String.format(Locale.getDefault(), "Таймер: %02d сек", secs)
    }

    private fun requestBlePermissions() {
        val permissions = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(
                Manifest.permission.BLUETOOTH_CONNECT,
                Manifest.permission.BLUETOOTH_SCAN
            )
        } else {
            arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
            )
        }
        ActivityCompat.requestPermissions(this, permissions, 101)
    }

    override fun onDestroy() {
        super.onDestroy()
        disconnectDevice()
    }
}
