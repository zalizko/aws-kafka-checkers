rootProject.name = "aws-kafka-checkers"

dependencyResolutionManagement {
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    repositories {
        mavenCentral()
    }
}

include(
    "rules",
    "messages",
    "monitoring",
    "game-service",
    "gateway",
    "frontend",
    "infra",
    "tools:ntail-check",
)
