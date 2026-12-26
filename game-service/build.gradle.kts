import org.springframework.boot.gradle.plugin.SpringBootPlugin

plugins {
    java
    alias(libs.plugins.spring.boot)
}

dependencies {
    implementation(platform(SpringBootPlugin.BOM_COORDINATES))
    implementation(project(":rules"))
    implementation(project(":messages"))
    implementation(project(":monitoring"))
    implementation(libs.spring.boot.starter)
    implementation(libs.kafka.streams)

    testImplementation(libs.spring.boot.starter.test)
    testImplementation(libs.kafka.streams.test.utils)
    testImplementation(libs.testcontainers.kafka)
    testImplementation(libs.testcontainers.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.test {
    val serviceJar = tasks.bootJar.flatMap { it.archiveFile }
    val guarantee = providers.gradleProperty("experiment.guarantee")
    inputs.file(serviceJar)
    inputs.property("experiment.guarantee", guarantee.orElse("exactly_once_v2"))
    jvmArgumentProviders.add(CommandLineArgumentProvider {
        listOfNotNull(
            "-Dgame-service.jar=${serviceJar.get().asFile.absolutePath}",
            guarantee.orNull?.let { "-Dexperiment.guarantee=$it" })
    })
}
