package com.example.mypersonalvpn

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.wireguard.android.backend.GoBackend
import com.wireguard.android.backend.Tunnel
import com.wireguard.config.Config
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.io.BufferedReader
import java.io.StringReader

data class VpnServer(
    val country: String,
    val privateKey: String,
    val address: String,
    val dns: String,
    val publicKey: String,
    val endpoint: String
)

class MainActivity : AppCompatActivity() {

    private val SERVERS_URL = "https://githubusercontent.com"

    private lateinit var backend: GoBackend
    private var tunnel: WireGuardTunnel? = null
    private var serverList = mutableListOf<VpnServer>()
    private var isConnected = false

    private lateinit var tvStatus: TextView
    private lateinit var spinnerCountries: Spinner
    private lateinit var btnConnect: Button

    private val vpnPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            connectToSelectedServer()
        } else {
            Toast.makeText(this, "يجب منح صلاحية الـ VPN للاتصال", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(60, 60, 60, 60)
        }

        tvStatus = TextView(this).apply {
            text = "غير متصل"
            textSize = 22f
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 60)
        }

        spinnerCountries = Spinner(this).apply {
            setPadding(0, 0, 0, 60)
        }

        btnConnect = Button(this).apply {
            text = "اتصال"
            textSize = 18f
            setBackgroundColor(Color.parseColor("#2196F3"))
            setTextColor(Color.WHITE)
        }

        val btnRefresh = Button(this).apply {
            text = "تحديث قائمة الدول"
            textSize = 14f
        }

        layout.addView(tvStatus)
        layout.addView(spinnerCountries)
        layout.addView(btnConnect)
        layout.addView(btnRefresh)
        setContentView(layout)

        backend = GoBackend(this)
        tunnel = WireGuardTunnel()

        fetchServers()

        btnConnect.setOnClickListener {
            if (isConnected) disconnectVpn() else prepareAndConnect()
        }

        btnRefresh.setOnClickListener {
            fetchServers()
        }
    }

    private fun fetchServers() {
        tvStatus.text = "جاري تحميل الدول..."
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val client = OkHttpClient()
                val request = Request.Builder().url(SERVERS_URL).build()
                val response = client.newCall(request).execute()
                val jsonString = response.body?.string() ?: "[]"
                val jsonArray = JSONArray(jsonString)

                serverList.clear()
                val countryNames = mutableListOf<String>()

                for (i in 0 until jsonArray.length()) {
                    val obj = jsonArray.getJSONObject(i)
                    val server = VpnServer(
                        country = obj.getString("country"),
                        privateKey = obj.getString("privateKey"),
                        address = obj.getString("address"),
                        dns = obj.getString("dns"),
                        publicKey = obj.getString("publicKey"),
                        endpoint = obj.getString("endpoint")
                    )
                    serverList.add(server)
                    countryNames.add(server.country)
                }

                withContext(Dispatchers.Main) {
                    val adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, countryNames)
                    spinnerCountries.adapter = adapter
                    tvStatus.text = "جاهز للاتصال (${countryNames.size} دولة)"
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    tvStatus.text = "فشل تحميل السيرفرات، تأكد من الإنترنت"
                }
            }
        }
    }

    private fun prepareAndConnect() {
        if (serverList.isEmpty()) return
        val intent = GoBackend.VpnService.prepare(this)
        if (intent != null) {
            vpnPermissionLauncher.launch(intent)
        } else {
            connectToSelectedServer()
        }
    }

    private fun connectToSelectedServer() {
        val selectedIndex = spinnerCountries.selectedItemPosition
        val server = serverList[selectedIndex]

        val wgConfigText = """
            [Interface]
            PrivateKey = ${server.privateKey}
            Address = ${server.address}
            DNS = ${server.dns}

            [Peer]
            PublicKey = ${server.publicKey}
            Endpoint = ${server.endpoint}
            AllowedIPs = 0.0.0.0/0
            PersistentKeepalive = 25
        """.trimIndent()

        tvStatus.text = "جاري الاتصال بـ ${server.country}..."

        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val config = Config.parse(BufferedReader(StringReader(wgConfigText)))
                backend.setState(tunnel!!, Tunnel.State.UP, config)
                withContext(Dispatchers.Main) {
                    isConnected = true
                    tvStatus.text = "متصل بـ ${server.country} ✅"
                    btnConnect.text = "قطع الاتصال"
                    btnConnect.setBackgroundColor(Color.parseColor("#F44336"))
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    tvStatus.text = "فشل الاتصال: تأكد من صحة بيانات السيرفر"
                }
            }
        }
    }

    private fun disconnectVpn() {
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                backend.setState(tunnel!!, Tunnel.State.DOWN, null)
                withContext(Dispatchers.Main) {
                    isConnected = false
                    tvStatus.text = "غير متصل"
                    btnConnect.text = "اتصال"
                    btnConnect.setBackgroundColor(Color.parseColor("#2196F3"))
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    inner class WireGuardTunnel : Tunnel {
        override fun getName(): String = "MyPersonalTunnel"
        override fun onStateChange(newState: Tunnel.State) {}
    }
}
