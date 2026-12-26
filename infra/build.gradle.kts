plugins {
    application
}

dependencies {
    implementation(libs.aws.cdk.lib)
    implementation(libs.constructs)

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

application {
    mainClass = "checkers.infra.InfraApp"
}
