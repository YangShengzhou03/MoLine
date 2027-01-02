pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "Moline"
include(":app")
include(":engine")
include(":modou")
include(":oda")
include(":cad-core")
include(":parser-dxf")
include(":parser")
