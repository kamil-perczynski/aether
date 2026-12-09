import org.gradle.api.tasks.testing.logging.TestExceptionFormat
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

plugins {
    alias(batterypackLibs.plugins.kotlin.jvm)
    alias(batterypackLibs.plugins.koin.compiler)
    alias(batterypackLibs.plugins.openapi.generator)
    alias(batterypackLibs.plugins.ktor.batterypack)
    application
}

group = "io.aether"
version = "0.0.1"

kotlin {
    jvmToolchain(25)
}

dependencies {
    ksp(batterypackLibs.ktor.batterypack.validation.ksp)

    implementation(batterypackLibs.ktor.batterypack.core)
    implementation(batterypackLibs.ktor.batterypack.annotations)
    implementation(batterypackLibs.ktor.batterypack.validation)
    implementation(batterypackLibs.ktor.batterypack.metrics)
    implementation(batterypackLibs.ktor.batterypack.database)
    implementation(batterypackLibs.ktor.batterypack.authz)

    implementation(batterypackLibs.jakarta.validation.api)
    implementation(batterypackLibs.jakarta.ws.rs.api)
    implementation(batterypackLibs.jakarta.annotation.api)

    implementation(batterypackLibs.dotenv.kotlin)
    implementation("com.github.ben-manes.caffeine:caffeine:3.2.0")
    implementation(batterypackLibs.postgresql)
    implementation(batterypackLibs.exposed.core)
    implementation(batterypackLibs.exposed.jdbc)
    implementation(batterypackLibs.exposed.java.time)
    implementation(batterypackLibs.exposed.json)
    implementation(batterypackLibs.flyway.core)
    implementation("org.flywaydb:flyway-database-postgresql:${batterypackLibs.versions.flyway.get()}")

    implementation(ktorLibs.server.auth.jwt)
    implementation(ktorLibs.server.auth.oidc)
    implementation(ktorLibs.server.cors)
    implementation(ktorLibs.server.forwardedHeader)
    implementation(ktorLibs.server.webjars)
    implementation(batterypackLibs.webjars.swagger.ui)

    testImplementation(platform(batterypackLibs.junit.bom))
    testImplementation(batterypackLibs.junit.jupiter)
    testImplementation(batterypackLibs.assertj.core)
    testImplementation(kotlin("test"))
    testImplementation(batterypackLibs.ktor.batterypack.database.testing)
    testImplementation(batterypackLibs.testcontainers)
    testImplementation(ktorLibs.server.testHost)
    testImplementation("io.getunleash:unleash-client-java:12.3.3")
}

openApiGenerate {
    generatorName.set("kotlin-server")
    library.set("jaxrs-spec")
    generateApiDocumentation.set(false)
    inputSpec.set("$projectDir/src/main/resources/static/schema/api.yaml")
    outputDir.set("$projectDir/build/generated/openapi")
    apiPackage.set("io.aether.api")
    modelPackage.set("io.aether.api.dto")
    modelNameSuffix.set("Dto")
    auth.set("false")
    cleanupOutput.set(true)

    typeMappings.set(
        mapOf("double" to "java.math.BigDecimal")
    )

    configOptions.set(
        mapOf(
            "interfaceOnly" to "true",
            "allowUnicodeIdentifiers" to "true",
            "delegatePattern" to "true",
            "useTags" to "true",
            "useJakartaEe" to "true",
            "serializationLibrary" to "jackson",
            "useJackson3" to "true",
            "omitGradleWrapper" to "true",
            "enumPropertyNaming" to "original",
            "useBeanValidation" to "true",
            "openApiNullable" to "false",
            "useCoroutines" to "true",
        )
    )
}

sourceSets {
    main {
        kotlin { srcDir("build/generated/openapi/src/main/kotlin") }
    }
}

tasks.compileKotlin {
    dependsOn(tasks.openApiGenerate)
}

tasks.whenTaskAdded {
    if (name == "kspKotlin") {
        dependsOn(tasks.openApiGenerate)
    }
}

ksp {
    arg("ktor.validation.strict", "true")
}

koinCompiler {
    // ConfigMap/Application come from the DSL module and battery beans from their own modules,
    // which the per-module compile-time check can't see.
    compileSafety = false
}

tasks.withType<KotlinCompile> {
    compilerOptions.freeCompilerArgs.add("-Xannotation-default-target=param-property")
    compilerOptions.freeCompilerArgs.add("-Xcontext-parameters")
}

tasks.test {
    useJUnitPlatform()
    jvmArgs("--enable-native-access=ALL-UNNAMED")
    testLogging {
        events("passed", "skipped", "failed")
        exceptionFormat = TestExceptionFormat.FULL
    }
}

application {
    mainClass = "io.aether.MainKt"
    applicationDefaultJvmArgs = listOf("--enable-native-access=ALL-UNNAMED")
}

ktorBatterypack {
    mainClass = "io.aether.MainKt"
    configMetadataClass = "io.aether.infra.ConfigMap"
}
