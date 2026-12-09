package dev.codyncspot.storage

import dev.codyncspot.data.PairedHost
import dev.codyncspot.model.HostId
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** Explicit allowlist: transient pairing inputs never enter the persistent schema. */
internal object HostJson {
    fun encode(hosts: List<PairedHost>): ByteArray {
        val array = JSONArray()
        hosts.forEach { host ->
            array.put(
                JSONObject()
                    .put("computerId", host.id.computerId)
                    .put("name", host.name)
                    .put("device", host.device ?: JSONObject.NULL)
                    .put("signKey", host.signKey)
                    .put("urls", JSONArray(host.urls))
                    .put("pairedAtMillis", host.pairedAtMillis),
            )
        }
        return JSONObject().put("version", 1).put("hosts", array).toString().toByteArray(Charsets.UTF_8)
    }

    fun decode(bytes: ByteArray): List<PairedHost> {
        val root = JSONObject(bytes.toString(Charsets.UTF_8))
        if (root.get("version") != 1) throw JSONException("Unknown credential version")
        val array = root.getJSONArray("hosts")
        val hosts =
            (0 until array.length()).map { index ->
                val host = array.getJSONObject(index)
                val device = host.get("device")
                val urls = host.getJSONArray("urls")
                val time = host.get("pairedAtMillis")
                if (time !is Long && time !is Int) throw JSONException("Invalid pairing time")
                PairedHost(
                    id = HostId(host.string("computerId")),
                    name = host.string("name"),
                    device = if (device == JSONObject.NULL) null else host.string("device"),
                    signKey = host.string("signKey"),
                    urls = (0 until urls.length()).map { urls.string(it) },
                    pairedAtMillis = (time as Number).toLong(),
                )
            }
        checkUnique(hosts)
        return hosts
    }

    private fun checkUnique(hosts: List<PairedHost>) {
        if (hosts.distinctBy { it.id }.size != hosts.size) throw JSONException("Duplicate host")
    }

    private fun JSONObject.string(name: String): String =
        get(name) as? String ?: throw JSONException("Invalid host field")

    private fun JSONArray.string(index: Int): String =
        get(index) as? String ?: throw JSONException("Invalid address field")
}
