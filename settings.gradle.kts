// Gerido pelo Gestor/Tech Lead: os programadores NÃO editam este ficheiro. Ver docs/arquitetura.md.
pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories { google(); mavenCentral() }
}
rootProject.name = "escola-pais"

include(":core-model")
include(":connectors:siga")
include(":connectors:inovar")
include(":app")
