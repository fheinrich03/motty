package dev.motty.data

import org.json.JSONArray
import java.io.File

/** The host list, stored as JSON in the app's private files. */
class HostRepository(dir: File) {
    private val file = JsonFile(File(dir, "hosts.json"))

    @Synchronized
    fun all(): List<Host> = file.read().mapObjects { Host.fromJson(it) }

    @Synchronized
    fun save(host: Host) {
        val hosts = all().filter { it.id != host.id } + host
        write(hosts)
    }

    @Synchronized
    fun delete(id: String) = write(all().filter { it.id != id })

    private fun write(hosts: List<Host>) = file.write(JSONArray(hosts.map { it.toJson() }))
}
