package oms.urp3.config

import kotlin.test.*

class GoogleReviewConfigurationTest {
    private fun valid() = mutableMapOf(
        "OMS_GOOGLE_REVIEW" to "true", "OMS_PUBLIC_BASE_URL" to "https://review.example.test",
        "DATABASE_URL" to "jdbc:mysql://review-db:3306/oms_google_review?allowPublicKeyRetrieval=true&useSSL=false",
        "DATABASE_USER" to "oms_google_review", "DATABASE_PASSWORD" to "test-only-password",
        "OMS_JWT_SECRET" to "test-only-secret-which-is-at-least-32-characters",
        "OMS_UPLOAD_DIR" to "/var/lib/oms-review/uploads", "OMS_GOOGLE_DRIVE_MODE" to "picker",
        "OMS_GOOGLE_REDIRECT_URI" to "https://review.example.test/api/v1/auth/google/callback",
        "PROCUREMENT_AUTO_REFRESH_ENABLED" to "false", "SUBPROJECT_AUTO_REFRESH_ENABLED" to "false",
        "PAYMENT_MONITORING_AUTO_REFRESH_ENABLED" to "false",
        "OMS_REVIEW_PROCUREMENT_FILE_ID" to "synthetic-procurement-id-12345",
        "OMS_REVIEW_PAYMENTS_FILE_ID" to "synthetic-payment-id-123456789"
    )
    @Test fun `default installation is unchanged`() {
        assertNull(GoogleReviewConfiguration.load { null })
        assertNull(GoogleReviewConfiguration.load { if (it == "OMS_GOOGLE_REVIEW") "false" else null })
        assertFails { GoogleReviewConfiguration.load { if (it == "OMS_GOOGLE_REVIEW") "tru" else null } }
    }
    @Test fun `review requires independently configured storage and sources`() {
        val values = valid()
        val review = assertNotNull(GoogleReviewConfiguration.load(values::get))
        assertEquals("https://review.example.test", review.origin)
        assertEquals(values["OMS_REVIEW_PAYMENTS_FILE_ID"], review.paymentsId)
        for (field in values.keys) {
            val broken = valid().apply { remove(field) }
            if (field != "OMS_GOOGLE_REVIEW") assertFails(field) { GoogleReviewConfiguration.load(broken::get) }
        }
    }
    @Test fun `production storage origins sources and automatic jobs are rejected`() {
        val forbidden = mapOf(
            "DATABASE_URL" to "jdbc:mysql://mysql:3306/urp3",
            "DATABASE_USER" to "root", "OMS_PUBLIC_BASE_URL" to "https://ua-oms.com",
            "OMS_UPLOAD_DIR" to "/var/lib/oms/uploads", "OMS_GOOGLE_DRIVE_MODE" to "direct",
            "OMS_REVIEW_PROCUREMENT_FILE_ID" to "1tN1kbjw94g3zHKLRNDjgryuBXbYWuk2j",
            "OMS_REVIEW_PAYMENTS_FILE_ID" to "1DDhqbcsF57uwQYwVAgG5kGZUvIr5_9yyCu2eFsvc5UI",
            "PROCUREMENT_AUTO_REFRESH_ENABLED" to "true", "SUBPROJECT_AUTO_REFRESH_ENABLED" to "true",
            "PAYMENT_MONITORING_AUTO_REFRESH_ENABLED" to "true", "OMS_BRAND" to "usif",
            "GOOGLE_APPLICATION_CREDENTIALS" to "/run/production.json", "PROCUREMENT_SOURCE_URL" to "https://example.test/source.xlsx"
        )
        forbidden.forEach { (field, value) ->
            val broken = valid().apply { put(field, value) }
            assertFails(field) { GoogleReviewConfiguration.load(broken::get) }
        }
    }
}
