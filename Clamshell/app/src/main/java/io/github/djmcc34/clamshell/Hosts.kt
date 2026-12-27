package io.github.djmcc34.clamshell

/** A computer to connect to. There is no place for a password on purpose: ssh asks for it. */
data class Host(val name: String, val address: String, val user: String = "", val port: Int = 22) {
    override fun toString() = (if (user.isEmpty()) "" else "$user@") + address + if (port == 22) "" else ":$port"
}

const val HOSTS_FILE = "clamshell-hosts"
private const val HOSTS_NOTE = "# Written by Clamshell (Menu, SSH hosts). Put your own settings in the file config."

fun goodName(s: String) = Regex("[A-Za-z0-9_][A-Za-z0-9_.-]*").matches(s)
fun goodAddress(s: String) = when {
    Regex("[0-9.]+").matches(s) -> s.split('.').let { parts -> parts.size == 4 && parts.all { (it.toIntOrNull() ?: 256) < 256 } }
    else -> Regex("[A-Za-z0-9_][A-Za-z0-9_.-]*|[0-9A-Fa-f:]*:[0-9A-Fa-f:.]+(%[a-z0-9]+)?").matches(s)
}
fun goodPort(s: String) = s.toIntOrNull()?.takeIf { it in 1..65535 }

/** The hosts as a file for ssh, so that scp, sftp and git know them too. */
fun writeHosts(hosts: List<Host>) = hosts.joinToString("") { h ->
    "\nHost ${h.name}\n    HostName ${h.address}\n" + (if (h.user.isEmpty()) "" else "    User ${h.user}\n") + "    Port ${h.port}\n"
}.let { "$HOSTS_NOTE\n$it" }

fun parseHosts(text: String): List<Host> {
    val hosts = ArrayList<Host>()
    for (line in text.lineSequence().map(String::trim)) {
        val value = line.substringAfter(' ', "").trim()
        when (line.substringBefore(' ')) {
            "Host" -> hosts += Host(value, "")
            "HostName" -> hosts.edit { it.copy(address = value) }
            "User" -> hosts.edit { it.copy(user = value) }
            "Port" -> hosts.edit { it.copy(port = goodPort(value) ?: 22) }
        }
    }
    return hosts.filter { goodName(it.name) && goodAddress(it.address) && (it.user.isEmpty() || goodName(it.user)) }
}

private fun ArrayList<Host>.edit(change: (Host) -> Host) {
    if (isNotEmpty()) this[lastIndex] = change(last())
}

/** ssh's own config file with our list taken in, or null when it already is. It has to be above the first Host. */
fun withInclude(config: String) = if (config.lineSequence().any { it.trim() == "Include $HOSTS_FILE" }) null else "Include $HOSTS_FILE\n\n$config"
