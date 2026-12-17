package com.mosenro.one.lab.integration

import java.net.URI

internal class GatewayAddress(url: String) {
    private val base = URI.create(url.trim().trimEnd('/')).also {
        require(it.scheme.equals("https", ignoreCase = true) && !it.host.isNullOrBlank() &&
            it.userInfo == null && it.rawQuery == null && it.rawFragment == null &&
            it.port in -1..65535 && (it.rawPath.isEmpty() || validPath(it.rawPath)))
    }
    val issuer = URI("https", null, base.host.lowercase(), base.port.takeUnless { it == 443 } ?: -1,
        base.path, null, null).toASCIIString()

    fun endpoint(path: String): URI {
        require(validPath(path))
        return URI.create(issuer + path)
    }

    fun allows(target: URI, prefix: String): Boolean {
        val root = endpoint(prefix)
        return target.scheme.equals(root.scheme, true) && target.host.equals(root.host, true) &&
            (if (target.port == -1) 443 else target.port) == (if (root.port == -1) 443 else root.port) &&
            target.rawUserInfo == null && target.rawFragment == null && validPath(target.rawPath) &&
            (target.rawPath == root.rawPath || target.rawPath.startsWith(root.rawPath + "/"))
    }

    companion object {
        fun validPath(path: String?): Boolean = path != null && path.startsWith('/') &&
            path.length in 2..512 && path.drop(1).split('/').all {
                it.isNotEmpty() && it != "." && it != ".." && it.all { char ->
                    char in 'a'..'z' || char in 'A'..'Z' || char in '0'..'9' || char in "._-~"
                }
            }
    }
}
