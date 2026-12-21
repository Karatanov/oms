import org.gradle.language.jvm.tasks.ProcessResources

plugins {
    alias(libs.plugins.kotlinJvm)
    alias(libs.plugins.ktor)
    alias(libs.plugins.kotlinSerialization)
    application
}

// TiDB is MySQL-compatible but does not support MySQL's column-position
// clauses ("AFTER column_name") in ALTER TABLE.  Generate a separate set of
// migrations for it, leaving the canonical MySQL files and their Flyway
// checksums untouched for local installations.
val copyTiDbMigrations by tasks.registering(Copy::class) {
    from(layout.projectDirectory.dir("src/main/resources/db/migration")) {
        exclude("V18__align_data_model_with_table_definitions.sql")
        exclude("V28__add_user_activation_tokens.sql")
        exclude("V30__replace_guest_role_with_anonymous_access.sql")
        exclude("V31__add_financial_payment_purpose.sql")
        exclude("V32__store_eur_equivalents_for_financial_records.sql")
        exclude("V33__extend_financial_payment_purposes.sql")
        // TiDB does not support CREATE TEMPORARY TABLE ... AS SELECT.
        exclude("V53__classify_lot_records_as_subproject_parts.sql")
        exclude("V56__inherit_missing_subproject_addresses_from_first_lot.sql")
        // TiDB cannot add a foreign key in the same ALTER TABLE statement
        // that adds its local column.
        exclude("V58__add_entity_archiving.sql")
        // V63 has a TiDB-specific replacement in tidb-overrides. Copying both
        // produces the same Flyway filename twice and blocks every build.
        exclude("V63__remove_designer_information.sql")
    }
    // A few TiDB limitations need a full SQL replacement, not a line rewrite.
    from(layout.projectDirectory.dir("src/main/resources/db/tidb-overrides"))
    into(layout.buildDirectory.dir("generated/tidb-migrations/db/migration-tidb"))
    filter { line: String ->
        line.replace(Regex("\\s+AFTER\\s+`?[A-Za-z0-9_]+`?", RegexOption.IGNORE_CASE), "")
    }
}

tasks.named<ProcessResources>("processResources") {
    dependsOn(copyTiDbMigrations)
    from(layout.buildDirectory.dir("generated/tidb-migrations"))
}

group = "ua.urp3.oms"
version = "1.0.0"
kotlin {
    jvmToolchain(21)
}
application {
    mainClass.set("oms.urp3.ApplicationKt")

    val isDevelopment: Boolean = project.ext.has("development")
    applicationDefaultJvmArgs = listOf("-Dio.ktor.development=$isDevelopment")
}

dependencies {
    implementation(projects.shared)
    implementation(libs.logback)
    implementation(libs.ktor.serverCore)
    implementation(libs.ktor.serverNetty)

    implementation("io.ktor:ktor-server-config-yaml")
    implementation("io.ktor:ktor-server-content-negotiation")
    implementation("io.ktor:ktor-serialization-kotlinx-json")
    implementation("io.ktor:ktor-server-status-pages")
    implementation("io.ktor:ktor-server-call-logging")
    implementation("io.ktor:ktor-server-cors")
    implementation("io.ktor:ktor-server-sessions")
    implementation("io.ktor:ktor-server-compression-jvm")
    implementation("com.mysql:mysql-connector-j:9.3.0")
    implementation("org.jetbrains.exposed:exposed-core:1.0.0")
    implementation("org.jetbrains.exposed:exposed-jdbc:1.0.0")
    implementation("org.jetbrains.exposed:exposed-java-time:1.0.0")
    implementation("org.flywaydb:flyway-mysql:11.12.0")
    implementation("com.zaxxer:HikariCP:6.3.0")
    implementation("org.mindrot:jbcrypt:0.4")
    implementation("org.apache.poi:poi-ooxml:5.4.1")
    implementation("com.google.auth:google-auth-library-oauth2-http:1.43.0")
    implementation("org.apache.pdfbox:pdfbox:2.0.30")
    implementation("com.maxmind.db:maxmind-db:4.2.0")

    testImplementation(libs.ktor.serverTestHost)
    testImplementation(libs.kotlin.testJunit)
}
