package com.mistbell.tavern.network

import java.net.InetAddress

/**
 * 本机或局域网里的地址。
 *
 * Android 16 起，连这类地址要「本地网络访问」运行时权限：
 * 用户常把模型服务放在本机或局域网（Ollama、LM Studio、自建网关），
 * 没有权限就一律连不上，界面上只看到一条连接超时。
 */
internal object LocalEndpoint {
    /** 运行时权限名。清单里也要声明。 */
    const val PERMISSION = "android.permission.ACCESS_LOCAL_NETWORK"

    /** 连不上时的补充说明：多半是权限的事，不是地址写错。 */
    const val HINT =
        "\n\n如果模型服务在本机或局域网里，检查 Android 的「本地网络访问」权限：" +
            "设置 → 应用 → 雾铃酒馆 → 权限。"

    /** 只认写出来的 IPv4 字面量：主机名不去做域名解析。 */
    private val IPV4 = Regex("""\d{1,3}(\.\d{1,3}){3}""")

    /** 这个地址是不是本机或局域网里的。 */
    fun isLocal(baseUrl: String): Boolean {
        val host = hostOf(baseUrl) ?: return false
        return when {
            host == "localhost" -> true
            host == "::1" -> true
            host.endsWith(".local") -> true
            else -> isPrivateIpv4(host)
        }
    }

    /** 取地址里的主机名：端口、路径、用户信息都不算。 */
    private fun hostOf(baseUrl: String): String? {
        val trimmed = baseUrl.trim()
        if (trimmed.isEmpty()) return null
        val afterScheme = trimmed.substringAfter("://", trimmed)
        val authority = afterScheme.substringBefore('/').substringBefore('?').substringBefore('#')
        val host = authority.substringAfterLast('@')
        return if (host.startsWith("[")) {
            host.substringAfter('[').substringBefore(']')
        } else {
            host.substringBefore(':')
        }.takeIf { it.isNotEmpty() }
    }

    /**
     * 私有网段：10/8、127/8、172.16-31/12、192.168/16、169.254/16。
     *
     * 交给 [InetAddress] 判：它认得这些段，不用自己数点。
     */
    private fun isPrivateIpv4(host: String): Boolean {
        if (!IPV4.matches(host)) return false
        val address = runCatching { InetAddress.getByName(host) }.getOrNull()
        return address != null &&
            (address.isSiteLocalAddress || address.isLoopbackAddress || address.isLinkLocalAddress)
    }
}
