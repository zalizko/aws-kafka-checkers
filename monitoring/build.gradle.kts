plugins {
    `java-library`
}

dependencies {
    api(libs.kafka.clients)
    implementation(libs.slf4j.api)
    implementation(platform(libs.aws.sdk.bom))
    implementation(libs.aws.sdk.cloudwatch)
    implementation(libs.aws.sdk.url.connection.client)

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
    testRuntimeOnly(libs.slf4j.simple)
}
