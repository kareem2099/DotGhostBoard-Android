package dev.dotsuite.ghostboard.core.crypto

/**
 * Which sites in the Vault are protected by two-factor sign-in, matching DotGhostBoard for
 * Linux (`core/security/vault/otp_coverage.py`). Sites are matched by name and saved URL only.
 */
object OtpCoverage {
    const val PASSWORD_CATEGORY = "password"
    private const val MIN_PREFIX = 4
    private val BACKUP_TITLE = Regex("""(?i)(?<![a-z])(?:backup|recovery|emergency|scratch)[\s_-]*(?:codes?|keys?)""")
    private val EMAIL = Regex("""\S+@\S+""")
    private val PARENS = Regex("""\([^)]*\)|\[[^\]]*]""")
    private val NOISE = Regex(
        """(?i)(?<![a-z0-9])(?:2fa|mfa|otp|totp|authenticator|backup|recovery|emergency|""" +
            """scratch|codes?|keys?|password|passwd|pass|login|log in|sign[ -]?in|account|""" +
            """personal|work|old|new|the)(?![a-z0-9])""",
    )
    private val URL_LINE = Regex("""(?m)^url: (\S+)\s*$""")
    private val HOST_LIKE = Regex("""(?:[a-z]+://)?[a-z0-9-]+(?:\.[a-z0-9-]+)+(?:[/:?#]\S*)?""")
    private val TWO_PART_SUFFIXES = setOf("co", "com", "net", "org", "gov", "edu", "ac")
    val ALIASES = mapOf(
        "npmjs" to "npm", "gmail" to "google", "youtube" to "google",
        "twitter" to "x", "hotmail" to "microsoft", "outlook" to "microsoft",
        "live" to "microsoft", "githubcom" to "github",
    )

    private fun hostLabel(text: String): String {
        var rest = text.trim()
        rest = if ("://" in rest) rest.substringAfter("://") else rest.removePrefix("//")
        var host = rest.substringBefore('/').substringBefore('?').substringBefore('#')
        host = host.substringAfterLast('@').substringBefore(':').lowercase()
        val labels = host.split('.').filter { it.isNotEmpty() && it != "www" }
        if (labels.size < 2) return ""
        if (labels.size >= 3 && labels[labels.size - 2] in TWO_PART_SUFFIXES && labels.last().length == 2) {
            return labels[labels.size - 3]
        }
        return labels[labels.size - 2]
    }

    fun siteKey(name: String, url: String = ""): String {
        val key = rawSiteKey(name, url)
        return ALIASES[key] ?: key
    }

    private fun rawSiteKey(name: String, url: String): String {
        if (url.isNotEmpty()) hostLabel(url).let { if (it.isNotEmpty()) return it }
        if (HOST_LIKE.matches(name.trim().lowercase())) hostLabel(name).let { if (it.isNotEmpty()) return it }
        val cleaned = NOISE.replace(PARENS.replace(EMAIL.replace(name, " "), " "), " ")
        return cleaned.lowercase().replace(Regex("[^0-9a-z]+"), "")
    }

    fun sameSite(a: String, b: String): Boolean {
        if (a.isEmpty() || b.isEmpty()) return false
        if (a == b) return true
        val (short, long) = if (a.length <= b.length) a to b else b to a
        return short.length >= MIN_PREFIX && long.startsWith(short)
    }

    fun isBackupCodes(title: String, category: String): Boolean =
        category != Otp.VAULT_CATEGORY && BACKUP_TITLE.containsMatchIn(title)

    fun passwordUrl(secret: String): String = URL_LINE.find(secret)?.groupValues?.get(1).orEmpty()

    class Site(var key: String, var name: String) {
        val passwords = mutableListOf<String>()
        val otp = mutableListOf<String>()
        val backupCodes = mutableListOf<String>()
        val needs2fa get() = passwords.isNotEmpty() && otp.isEmpty()
        val needsBackupCodes get() = otp.isNotEmpty() && backupCodes.isEmpty()
    }

    class Coverage(val sites: List<Site>, val hidden: Set<String>) {
        val missing2fa: List<Site> get() = sites.filter { it.needs2fa && it.key !in hidden }
        val missingBackupCodes: List<Site> get() = sites.filter { it.needsBackupCodes && it.key !in hidden }
        fun forOtp(id: String): Site? = sites.firstOrNull { id in it.otp }
    }

    /** Groups [records]; [accounts] are the decoded 2FA accounts by record id. */
    fun build(records: List<VaultRecord>, accounts: Map<String, OtpAccount>, hidden: Set<String> = emptySet()): Coverage {
        val sites = mutableListOf<Site>()
        fun siteFor(key: String, name: String): Site? {
            if (key.isEmpty()) return null
            sites.firstOrNull { sameSite(it.key, key) }?.let { site ->
                if (key.length < site.key.length) {
                    site.key = key
                    site.name = name
                }
                return site
            }
            return Site(key, name).also(sites::add)
        }
        records.filter { it.id in accounts }.sortedBy { it.title.lowercase() }.forEach { record ->
            val account = accounts.getValue(record.id)
            val name = account.issuer.ifEmpty { account.account }
            siteFor(siteKey(name), name)?.otp?.add(record.id)
        }
        records.filter { it.category != Otp.VAULT_CATEGORY }.forEach { record ->
            when {
                isBackupCodes(record.title, record.category) ->
                    siteFor(siteKey(record.title), record.title)?.backupCodes?.add(record.id)
                record.category == PASSWORD_CATEGORY ->
                    siteFor(siteKey(record.title, passwordUrl(record.secret)), record.title)?.passwords?.add(record.id)
            }
        }
        return Coverage(sites.sortedBy { it.name.lowercase() }, hidden)
    }
}
