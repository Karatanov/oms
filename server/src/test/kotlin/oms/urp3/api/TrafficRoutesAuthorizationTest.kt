package oms.urp3.api

import io.ktor.client.request.*
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.serialization.kotlinx.json.*
import io.ktor.server.plugins.contentnegotiation.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import io.ktor.server.sessions.*
import io.ktor.server.testing.*
import oms.urp3.security.UserSession
import kotlin.test.Test
import kotlin.test.assertEquals

class TrafficRoutesAuthorizationTest {
    @Test fun anonymousAndGuestCannotReadIpStatistics() = testApplication {
        application {
            install(ContentNegotiation) { json() }
            install(Sessions) { cookie<UserSession>("test_session") }
            routing {
                get("/fixture/guest") { call.sessions.set(UserSession(0L, "GUEST")); call.respond(HttpStatusCode.NoContent) }
                trafficRoutes()
            }
        }
        assertEquals(HttpStatusCode.Unauthorized, client.get("/api/v1/admin/traffic").status)
        val cookie = client.get("/fixture/guest").headers[HttpHeaders.SetCookie]!!.substringBefore(';')
        assertEquals(HttpStatusCode.Forbidden, client.get("/api/v1/admin/traffic") { header(HttpHeaders.Cookie, cookie) }.status)
    }
}
