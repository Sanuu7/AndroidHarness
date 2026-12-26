package com.androidharness.app.data.env

/**
 * A repository line from an apt sources file, for example
 * `deb https://packages-cf.termux.dev/apt/termux-x11/ x11 main`.
 */
data class AptSource(
    val baseUrl: String,
    val suite: String,
    val component: String,
) {
    /** Last path segment of [baseUrl], e.g. `termux-x11`. */
    val id: String get() = baseUrl.trimEnd('/').substringAfterLast('/')

    /** Path of the Packages index below a host base, e.g. `dists/x11/main/binary-aarch64/Packages`. */
    fun indexPath(abi: String): String = "dists/$suite/$component/binary-$abi/Packages"
}

/**
 * Termux repositories this app can read. termux-main is always enabled. The extra
 * repositories are enabled the same way as in Termux: installing their marker package
 * (`x11-repo`, `root-repo`, `glibc-repo`) writes a list file under `etc/apt/sources.list.d/` (#219).
 */
object PackageRepositories {
    const val MAIN = "termux-main"

    private const val CF = "https://packages-cf.termux.dev"
    private const val DIRECT = "https://packages.termux.dev"

    /** Marker package -> extra repository id it enables. */
    private val markerRepositories = mapOf(
        "x11-repo" to "termux-x11",
        "root-repo" to "termux-root",
        "glibc-repo" to "termux-glibc",
    )

    /** Extra repository ids an installed marker package can enable. */
    private val extraIds: Set<String> = markerRepositories.values.toSet()

    fun repositoryForMarker(packageName: String): String? = markerRepositories[packageName]

    /** Official hosts for [id], the Cloudflare edge first. Only termux-main has public mirrors. */
    fun hosts(id: String): List<String> {
        require(id == MAIN || id in extraIds) { "Unknown repository: $id" }
        return if (id == MAIN) PackageMirrors.official else listOf("$CF/apt/$id", "$DIRECT/apt/$id")
    }

    /**
     * True for an extra repository that points at one of the two official Termux hosts.
     * A list file names its own URL, so anything else (another host, a tampered path, an
     * unsupported repository) is ignored instead of being fetched and trusted.
     */
    fun isTrusted(source: AptSource): Boolean {
        val base = source.baseUrl.trimEnd('/')
        val id = source.id
        return id in extraIds && (base == "$CF/apt/$id" || base == "$DIRECT/apt/$id")
    }
}

/** Parses apt `sources.list` text. Only `deb` lines are read; comments, `deb-src` lines and `[option]` blocks are skipped. */
object AptSources {
    fun parse(text: String): List<AptSource> = text.lineSequence().mapNotNull { raw ->
        val line = raw.substringBefore('#').trim()
        if (line.isEmpty()) return@mapNotNull null
        val tokens = line.split(Regex("\\s+")).toMutableList()
        if (tokens.removeFirstOrNull() != "deb") return@mapNotNull null
        if (tokens.firstOrNull()?.startsWith("[") == true) {
            while (tokens.isNotEmpty() && !tokens[0].endsWith("]")) tokens.removeAt(0)
            if (tokens.isNotEmpty()) tokens.removeAt(0)
        }
        val url = tokens.getOrNull(0)?.trimEnd('/') ?: return@mapNotNull null
        val suite = tokens.getOrNull(1) ?: return@mapNotNull null
        val component = tokens.getOrNull(2) ?: return@mapNotNull null
        if (!url.startsWith("https://")) return@mapNotNull null
        AptSource(url, suite, component)
    }.toList()
}
