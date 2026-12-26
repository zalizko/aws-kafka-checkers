plugins {
    application
}

dependencies {
    implementation(libs.kafka.clients)
    implementation(libs.kafka.streams)
    runtimeOnly(libs.slf4j.simple)
}

application {
    mainClass = "checkers.tools.NtailCheck"
}

tasks.named<JavaExec>("run") {
    description = "Checks which Kafka features the cluster supports (--args=\"<properties> [--compaction-wait=<sec>]\")"
    workingDir = rootDir
}

tasks.register<JavaExec>("createTopics") {
    group = "application"
    description = "Creates the game topics if they do not exist (--args=<properties>)"
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass = "checkers.tools.CreateTopics"
    workingDir = rootDir
}
