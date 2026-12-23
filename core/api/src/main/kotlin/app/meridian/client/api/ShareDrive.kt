package app.meridian.client.api

import io.ktor.client.request.get
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.Serializable

/** An account whose drive opens shares found on [hosts]. */
data class ShareDrive(
    val accountId: String,
    val name: String,
    val enabled: Boolean,
    /** Shares can be added to the library without copying them to the drive first. */
    val direct: Boolean,
    private val hosts: List<String>,
) {
    private val address = shareAddress(hosts)

    /** [text] when it holds a link to a share on this drive, with the `https://` people leave out; else `null`. */
    fun shareIn(text: String): String? {
        val found = address.find(text) ?: return null
        return if (found.groupValues[1].isEmpty()) text.replaceRange(found.range, "https://${found.value}") else text
    }
}

private val P115_HOSTS = listOf("115.com/s", "115cdn.com/s", "anxia.com/s")
internal val P115_LINK = shareAddress(P115_HOSTS)

/** Finds one of [hosts] in a text, and not the end of a longer name: `115.com`, but not `x115.com`. */
private fun shareAddress(hosts: List<String>) =
    Regex("""(https?://)?(?<![\w-])(?:[\w-]+\.)*(?:${hosts.joinToString("|", transform = Regex::escape)})/""", RegexOption.IGNORE_CASE)

/** The drives shares can be opened on. Beyond 115 they come from plugins, which name their own hosts. */
suspend fun MeridianClient.shareDrives(): List<ShareDrive> = coroutineScope {
    val accounts = async { unwrap<List<Account>>(http.get("api/v1/accounts")) }
    val plugins = runCatching { unwrap<Plugins>(http.get("api/v1/plugins")).instances }.getOrDefault(emptyList())
    val direct = plugins.any { it.pluginId == "org.meridian.share-direct" && it.enabled }
    accounts.await().mapNotNull { account ->
        if (account.driverType == "p115") {
            return@mapNotNull ShareDrive(account.id, account.displayName.ifBlank { "115 网盘" }, account.enabled, direct, P115_HOSTS)
        }
        val plugin = plugins.firstOrNull { account.driverType == "plugin:${it.id}" } ?: return@mapNotNull null
        val hosts = plugin.manifest.drive?.shareHosts.orEmpty().ifEmpty { return@mapNotNull null }
        ShareDrive(account.id, account.displayName.ifBlank { plugin.displayName }, account.enabled && plugin.enabled, direct = false, hosts)
    }
}

@Serializable
private data class Account(val id: String, val driverType: String = "", val displayName: String = "", val enabled: Boolean = true)

@Serializable
private data class Plugins(val instances: List<Plugin> = emptyList())

@Serializable
private data class Plugin(
    val id: String = "",
    val pluginId: String = "",
    val displayName: String = "",
    val enabled: Boolean = false,
    val manifest: Manifest = Manifest(),
) {
    @Serializable
    data class Manifest(val drive: Drive? = null)

    @Serializable
    data class Drive(val shareHosts: List<String> = emptyList())
}
