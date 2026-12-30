package oms.urp3.plugins

import oms.urp3.config.Deployment
import io.ktor.server.application.*
import io.ktor.server.sessions.*
import oms.urp3.security.UserSession

fun Application.configureSessions() {
    install(Sessions) {
        cookie<UserSession>(if (Deployment.isolated) "__Host-oms_session" else "oms_session") {
            cookie.path = "/"
            cookie.httpOnly = true
            cookie.sameSite = if (Deployment.isolated) "lax" else "none"
            if (Deployment.isolated) {
                val secret = requireNotNull(System.getenv("OMS_JWT_SECRET"))
                require(secret.length >= 32)
                transform(SessionTransportTransformerMessageAuthentication(secret.toByteArray()))
            }
            cookie.secure = true
        }
    }
}
