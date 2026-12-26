plugins {
    `java-library`
}

dependencies {
    api(platform(libs.jackson.bom))
    api(libs.jackson.databind)
    api(libs.kafka.clients)
    api(libs.glue.schema.registry.serde)

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.test {
    val registry = providers.gradleProperty("glue.registry")
    inputs.property("glue.registry", registry.orElse(""))
    jvmArgumentProviders.add(CommandLineArgumentProvider {
        listOfNotNull(registry.orNull?.let { "-Dglue.registry=$it" })
    })
}
