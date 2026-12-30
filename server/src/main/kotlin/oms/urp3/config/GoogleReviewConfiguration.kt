package oms.urp3.config

import java.net.URI

/** An opt-in, empty installation for verification; never a switch on the production database. */
internal data class GoogleReviewConfiguration(val origin: String, val procurementId: String, val paymentsId: String) {
    companion object {
        fun load(env: (String) -> String? = System::getenv): GoogleReviewConfiguration? {
            when (env("OMS_GOOGLE_REVIEW")) {
                null, "false" -> return null
                "true" -> Unit
                else -> error("Invalid OMS_GOOGLE_REVIEW flag.")
            }
            require((env("OMS_BRAND") ?: "ur3") == "ur3")
            val origin = requireNotNull(env("OMS_PUBLIC_BASE_URL"))
            require(origin.matches(Regex("https://[a-z0-9.-]+")))
            val uri = URI(origin)
            require(uri.scheme == "https" && uri.host != null && uri.rawAuthority == uri.host &&
                uri.userInfo == null && uri.query == null && uri.fragment == null && uri.path.isEmpty() &&
                uri.host.trimEnd('.') !in setOf("ua-oms.com", "www.ua-oms.com")) { "Review requires a separate HTTPS origin." }
            // Only the isolated Compose DNS alias/schema are accepted. A typo
            // must not redirect review migrations or imports to the live DB.
            require(env("DATABASE_URL") == "jdbc:mysql://review-db:3306/oms_google_review?allowPublicKeyRetrieval=true&useSSL=false")
            require(env("DATABASE_USER") == "oms_google_review" && !env("DATABASE_PASSWORD").isNullOrBlank())
            require((env("OMS_JWT_SECRET")?.length ?: 0) >= 32)
            require(env("OMS_UPLOAD_DIR") == "/var/lib/oms-review/uploads")
            require(env("OMS_GOOGLE_DRIVE_MODE") == "picker")
            require(env("OMS_GOOGLE_REDIRECT_URI") == "$origin/api/v1/auth/google/callback")
            listOf("PROCUREMENT_AUTO_REFRESH_ENABLED", "SUBPROJECT_AUTO_REFRESH_ENABLED", "PAYMENT_MONITORING_AUTO_REFRESH_ENABLED")
                .forEach { require(env(it) == "false") }
            listOf("PROCUREMENT_SOURCE_URL", "PAYMENT_MONITORING_SOURCE_URL", "GOOGLE_APPLICATION_CREDENTIALS", "OMS_FLYWAY_REPAIR")
                .forEach { require(env(it).isNullOrBlank()) { "Review cannot use shared source overrides or migration repair." } }
            fun book(name: String): String = requireNotNull(env(name)).also {
                require(it.matches(Regex("[A-Za-z0-9_-]{20,200}")))
                require(it !in setOf("1tN1kbjw94g3zHKLRNDjgryuBXbYWuk2j", "1DDhqbcsF57uwQYwVAgG5kGZUvIr5_9yyCu2eFsvc5UI")) {
                    "Review requires synthetic workbooks, not approved production sources."
                }
            }
            val procurement = book("OMS_REVIEW_PROCUREMENT_FILE_ID")
            val payments = book("OMS_REVIEW_PAYMENTS_FILE_ID")
            require(procurement != payments)
            return GoogleReviewConfiguration(origin, procurement, payments)
        }
    }
}
