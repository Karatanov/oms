package oms.urp3

import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.testing.*
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import oms.urp3.module
import kotlin.test.*

class ApplicationTest {

    @Test fun googlePickerAndImportTicketsRequireAuthentication() = testApplication {
        application { module(configureDatabase = false) }
        for (path in listOf("/api/v1/auth/google/start", "/api/v1/auth/google/picker",
            "/api/v1/procurements/refresh/google", "/api/v1/financials/payment-monitoring/refresh/google")) {
            val response = client.post(path) {
                contentType(ContentType.Application.Json)
                setBody("{\"ticket\":\"untrusted\",\"selectedFileId\":\"untrusted\"}")
            }
            assertEquals(HttpStatusCode.Unauthorized, response.status, path)
        }
    }

    @Test fun healthAndVersionEndpointsRemainAvailableWithoutDatabase() = testApplication {
        application { module(configureDatabase = false) }

        val health = client.get("/health")
        assertEquals(HttpStatusCode.OK, health.status)
        assertEquals("nosniff", health.headers["X-Content-Type-Options"])
        assertEquals("strict-origin-when-cross-origin", health.headers["Referrer-Policy"])
        assertEquals("SAMEORIGIN", health.headers["X-Frame-Options"])
        val readiness = client.get("/ready")
        assertEquals(HttpStatusCode.ServiceUnavailable, readiness.status)
        assertTrue(readiness.bodyAsText().contains("\"status\":\"NOT_READY\""))
        val version = client.get("/version")
        assertEquals(HttpStatusCode.OK, version.status)
        assertTrue(version.bodyAsText().contains("\"revision\":\"local\""))
    }

    @Test fun unexpectedErrorsDoNotExposeInternalExceptionDetails() = testApplication {
        application {
            module(configureDatabase = false)
            routing {
                get("/test/unexpected-error") {
                    throw IllegalStateException("database password must stay private")
                }
            }
        }

        val response = client.get("/test/unexpected-error")
        assertEquals(HttpStatusCode.InternalServerError, response.status)
        assertTrue(response.bodyAsText().contains("An unexpected server error occurred."))
        assertFalse(response.bodyAsText().contains("database password"))
    }

    @Test fun manualProcurementCreationRouteIsUnavailable() = testApplication {
        application { module(configureDatabase = false) }
        // The collection remains readable, so Ktor correctly reports a
        // disallowed write method instead of a missing resource.
        assertEquals(HttpStatusCode.MethodNotAllowed, client.post("/api/v1/procurements").status)
    }

    @Test fun manualProcurementMutationRoutesAreUnavailable() = testApplication {
        application { module(configureDatabase = false) }
        assertEquals(HttpStatusCode.NotFound, client.patch("/api/v1/procurements/1").status)
        assertEquals(HttpStatusCode.NotFound, client.delete("/api/v1/procurements/1").status)
    }

    @Test fun guestBearerRestoresSessionWithoutCookiesAndCorsAllowsAuthorization() = testApplication {
        application { module(configureDatabase = false) }
        val guest = client.post("/api/v1/auth/guest")
        assertEquals(HttpStatusCode.OK, guest.status)
        assertEquals("private, no-store", guest.headers[HttpHeaders.CacheControl])
        val json = kotlinx.serialization.json.Json.parseToJsonElement(guest.bodyAsText()) as kotlinx.serialization.json.JsonObject
        val token = (json.getValue("accessToken") as kotlinx.serialization.json.JsonPrimitive).content
        val anonymousSession = client.get("/api/v1/auth/session")
        assertEquals(HttpStatusCode.Unauthorized, anonymousSession.status)
        assertEquals("private, no-store", anonymousSession.headers[HttpHeaders.CacheControl])
        val restored = client.get("/api/v1/auth/session") { bearerAuth(token) }
        assertEquals(HttpStatusCode.OK, restored.status)
        assertEquals("private, no-store", restored.headers[HttpHeaders.CacheControl])
        assertTrue(restored.bodyAsText().contains("\"guest\":true"))
        assertEquals(HttpStatusCode.Unauthorized, client.get("/api/v1/auth/session") { bearerAuth("invalid") }.status)
        val preflight = client.options("/api/v1/auth/session") {
            header(HttpHeaders.Origin, "https://karatanov.github.io")
            header(HttpHeaders.AccessControlRequestMethod, "GET")
            header(HttpHeaders.AccessControlRequestHeaders, "authorization")
        }
        assertEquals(HttpStatusCode.OK, preflight.status)
        assertTrue(preflight.headers[HttpHeaders.AccessControlAllowHeaders].orEmpty().contains("authorization", true))
    }

    @Test
    fun testRoot() = testApplication {
        application {
            module(configureDatabase = false)
        }
        val response = createClient { followRedirects = false }.get("/")
        assertEquals(HttpStatusCode.Found, response.status)
        assertEquals("https://ua-oms.com/", response.headers[HttpHeaders.Location])
    }
}
